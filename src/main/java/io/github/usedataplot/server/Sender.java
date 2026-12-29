package io.github.usedataplot.server;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/** Holds events and gets them to the ingestion service: batches, retries and pauses. */
final class Sender {
    static final System.Logger LOGGER = System.getLogger("dataplot");

    /** The first retry comes after about a second. Each one after it waits twice as long. */
    private static final long FIRST_DELAY_MS = 1000;

    private static final long LONGEST_DELAY_MS = 60_000;

    /** The longest {@code Retry-After} we honour, so a bad header cannot stop sending for good. */
    private static final long LONGEST_RETRY_AFTER_MS = 600_000;

    /** How long to wait after a {@code 402}, unless the server says. */
    private static final long PAUSE_MS = 300_000;

    /** An event that has not been sent. */
    private static final class Waiting {
        final String name;
        final String json;
        final int bytes;

        Waiting(String name, String json) {
            this.name = name;
            this.json = json;
            this.bytes = json.getBytes(StandardCharsets.UTF_8).length;
        }
    }

    // Made when there is something to send. It follows no redirects: the key goes to the host it was
    // meant for, and nowhere else.
    private HttpClient http;

    /** One thread, that does not keep the process alive. */
    private final ScheduledThreadPoolExecutor timer =
            new ScheduledThreadPoolExecutor(
                    1,
                    work -> {
                        Thread thread = new Thread(work, "dataplot");
                        thread.setDaemon(true);
                        return thread;
                    });

    /** Sends run one after another, so a batch is never sent twice at once. */
    private final ReentrantLock sending = new ReentrantLock();

    // The rest is guarded by `this`.
    private String apiKey = "";
    private String host = "";
    private int flushAt = 20;
    private Duration flushInterval = Duration.ofSeconds(5);
    private int maxQueueSize = 1000;
    private Duration timeout = Duration.ofSeconds(10);
    private boolean isDebug;
    private List<Waiting> queue = new ArrayList<>();
    private ScheduledFuture<?> next;
    private boolean isRetrying;
    private int failures;
    private boolean isRefused;
    private long pausedUntil = System.nanoTime();
    private boolean isClosed;

    Sender() {
        timer.setRemoveOnCancelPolicy(true);
        timer.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    synchronized void configure(DataPlotOptions options) {
        String key = options.apiKey == null ? "" : options.apiKey.strip();
        if (!key.isEmpty() && !key.equals(apiKey)) {
            apiKey = key;
            isRefused = false;
        }
        if (options.host != null && !options.host.isBlank()) {
            host = options.host.strip().replaceAll("/+$", "");
        }
        if (options.flushAt != null) flushAt = Math.min(Math.max(options.flushAt, 1), Rules.BATCH);
        if (options.maxQueueSize != null) maxQueueSize = Math.max(options.maxQueueSize, 1);
        if (options.flushInterval != null && !options.flushInterval.isNegative()) {
            flushInterval = options.flushInterval;
        }
        if (options.timeout != null && !options.timeout.isNegative() && !options.timeout.isZero()) {
            timeout = options.timeout;
        }
        if (options.debug != null) isDebug = options.debug;
        if (!queue.isEmpty()) wakeIn(flushInterval.toMillis());
    }

    synchronized boolean isReady() {
        return !apiKey.isEmpty() && !host.isEmpty();
    }

    synchronized void log(String message) {
        if (isDebug) LOGGER.log(System.Logger.Level.INFO, message);
    }

    void warn(String message) {
        LOGGER.log(System.Logger.Level.WARNING, message);
    }

    // The queue

    void add(String name, String json) {
        Waiting event = new Waiting(name, json);
        if (event.bytes + Rules.OVERHEAD > Rules.EVENT_BYTES) {
            throw new Rules.CannotSend("it is larger than " + Rules.EVENT_BYTES + " bytes");
        }
        synchronized (this) {
            if (isClosed) {
                log("dropped " + name + ": the client was shut down");
                return;
            }
            queue.add(event);
            log("queued " + name);
            int overflow = queue.size() - maxQueueSize;
            if (overflow > 0) {
                queue.subList(0, overflow).clear();
                log("dropped the " + overflow + " oldest unsent events: the queue is full");
            }
            if (queue.size() >= flushAt && !isRetrying) wakeIn(0);
            else if (next == null) wakeIn(flushInterval.toMillis());
        }
    }

    private synchronized void wakeIn(long delayMs) {
        cancel();
        if (!isClosed) next = timer.schedule(this::flush, delayMs, TimeUnit.MILLISECONDS);
    }

    private synchronized void cancel() {
        if (next != null) next.cancel(false);
        next = null;
    }

    /** The oldest events that fit in one request, or none if nothing may be sent now. */
    private synchronized List<Waiting> nextBatch() {
        List<Waiting> batch = new ArrayList<>();
        if (!canSend()) return batch;
        long size = Rules.OVERHEAD;
        for (Waiting event : queue) {
            size += event.bytes + Rules.OVERHEAD;
            if (batch.size() == Rules.BATCH || (!batch.isEmpty() && size > Rules.BODY_BYTES)) break;
            batch.add(event);
        }
        return batch;
    }

    private synchronized void remove(List<Waiting> batch) {
        // In order, but the oldest may be gone already if the queue was full.
        List<Waiting> left = new ArrayList<>(queue.size());
        int index = 0;
        for (Waiting event : queue) {
            int found = index;
            while (found < batch.size() && batch.get(found) != event) found++;
            if (found < batch.size()) index = found + 1;
            else left.add(event);
        }
        queue = left;
    }

    // Sending

    /** Sends every waiting event now. Never throws. */
    void flush() {
        sending.lock();
        try {
            sendQueue();
        } catch (RuntimeException error) {
            log("could not send: " + error);
        } finally {
            sending.unlock();
        }
    }

    void close() {
        synchronized (this) {
            isClosed = true;
            cancel();
        }
        flush();
        timer.shutdown();
    }

    private synchronized boolean canSend() {
        return isReady() && !isRefused && System.nanoTime() - pausedUntil >= 0;
    }

    private void sendQueue() {
        synchronized (this) {
            cancel();
            isRetrying = false;
        }
        for (List<Waiting> batch = nextBatch(); !batch.isEmpty(); batch = nextBatch()) {
            Optional<Long> delay = deliver(batch);
            synchronized (this) {
                if (delay.isPresent()) {
                    isRetrying = true;
                    wakeIn(delay.get());
                    log("next attempt in " + delay.get() + " ms");
                    return;
                }
                failures = 0;
            }
        }
        synchronized (this) {
            // Flushing early does not end a pause: wake up when it does.
            long left = pausedUntil - System.nanoTime();
            if (left > 0 && !queue.isEmpty()) {
                isRetrying = true;
                wakeIn(TimeUnit.NANOSECONDS.toMillis(left) + 1);
            }
        }
    }

    /**
     * Sends one batch, and removes from the queue whatever must not be sent again. Answers how long to
     * wait before the next attempt, in milliseconds, or nothing to go on.
     */
    private Optional<Long> deliver(List<Waiting> batch) {
        HttpResponse<String> response;
        try {
            response = post(batch);
        } catch (IOException | IllegalArgumentException error) {
            log("could not reach the server, will retry: " + error);
            return Optional.of(backoff());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return Optional.of(backoff());
        }
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            remove(batch);
            // The server may accept a batch and still reject some of its events. It says why.
            log("sent " + batch.size() + " events: " + response.body());
        } else if (status == 401) {
            synchronized (this) {
                isRefused = true;
            }
            warn("the API key was refused (401): stopped sending");
        } else if (status == 402) {
            remove(batch);
            long pause = retryAfter(response).orElse(PAUSE_MS);
            synchronized (this) {
                pausedUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(pause);
            }
            log("dropped " + batch.size() + " events: the allowance is used up (402), pausing");
        } else if (status == 413 && batch.size() > 1) {
            log("batch too large (413): splitting " + batch.size() + " events in two");
            int middle = (batch.size() + 1) / 2;
            Optional<Long> delay = deliver(batch.subList(0, middle));
            if (delay.isPresent() || !canSend()) return delay;
            return deliver(batch.subList(middle, batch.size()));
        } else if (status == 408 || status == 429 || status >= 500) {
            log("the server answered " + status + ", will retry");
            Optional<Long> asked = status == 429 ? retryAfter(response) : Optional.empty();
            return Optional.of(asked.orElseGet(this::backoff));
        } else {
            // Sending the same request again cannot help.
            remove(batch);
            log("dropped " + batch.size() + " events: " + status + " " + response.body());
        }
        return Optional.empty();
    }

    private synchronized long backoff() {
        long ceiling = Math.min(LONGEST_DELAY_MS, FIRST_DELAY_MS << Math.min(failures, 10));
        failures++;
        // Half of it is random, so many servers do not retry at the same moment.
        return ceiling / 2 + ThreadLocalRandom.current().nextLong(ceiling / 2);
    }

    private HttpResponse<String> post(List<Waiting> batch) throws IOException, InterruptedException {
        // So the server can correct the clock of this machine.
        String sentAt = ",\"sent_at\":\"" + Json.time(Instant.now()) + "\"}";
        StringBuilder body = new StringBuilder("{\"events\":[");
        for (Waiting event : batch) {
            if (event != batch.get(0)) body.append(',');
            body.append(event.json, 0, event.json.length() - 1).append(sentAt);
        }
        HttpRequest request;
        synchronized (this) {
            if (http == null) http = HttpClient.newHttpClient();
            request =
                    HttpRequest.newBuilder(URI.create(host + "/v1/events"))
                            .timeout(timeout)
                            .header("Authorization", "Bearer " + apiKey)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body.append("]}").toString()))
                            .build();
        }
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** What a {@code Retry-After} header asks for, in milliseconds. It holds seconds or a date. */
    private static Optional<Long> retryAfter(HttpResponse<?> response) {
        String header = response.headers().firstValue("Retry-After").orElse("");
        long delay;
        try {
            delay =
                    header.matches("\\d{1,9}")
                            ? Long.parseLong(header) * 1000
                            : Duration.between(
                                            Instant.now(),
                                            ZonedDateTime.parse(
                                                    header, DateTimeFormatter.RFC_1123_DATE_TIME))
                                    .toMillis();
        } catch (DateTimeParseException error) {
            return Optional.empty();
        }
        return Optional.of(Math.min(Math.max(delay, 0), LONGEST_RETRY_AFTER_MS));
    }
}
