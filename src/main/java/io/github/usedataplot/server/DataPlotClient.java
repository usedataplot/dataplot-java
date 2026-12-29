package io.github.usedataplot.server;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Sends events for many people at once, from any thread. No method throws: analytics must never
 * break or slow down the app that uses it.
 *
 * <p>Most apps need only one, behind {@link DataPlot}. Make your own for several projects, or for
 * tests.
 */
public final class DataPlotClient implements AutoCloseable {
    private final Sender sender = new Sender();
    private volatile Set<String> blocked = Set.of();
    private volatile Map<String, ?> context = Map.of();

    public DataPlotClient(DataPlotOptions options) {
        configure(options);
        if (!sender.isReady()) {
            sender.warn("initialize needs an API key and a host: nothing will be sent");
        }
    }

    /** Who the next events are about, by your own user ID. */
    public Person person(String userId) {
        return person(Who.user(userId));
    }

    /**
     * Who the next events are about, with everything you know from their request. Without any ID it is
     * somebody new.
     */
    public Person person(Who who) {
        return new Person(this, who);
    }

    /** Sends every waiting event now, and waits for it. */
    public void flush() {
        sender.flush();
    }

    /** Sends what is left and stops. <b>Call it before the process exits.</b> */
    @Override
    public void close() {
        sender.close();
    }

    /** Changes options later. What is not set, or makes no sense, stays as it was. */
    public void configure(DataPlotOptions options) {
        try {
            sender.configure(options);
            Collection<String> names = options.blocked;
            if (names != null) {
                blocked =
                        names.stream()
                                .map(name -> name.toLowerCase(Locale.ROOT))
                                .collect(Collectors.toUnmodifiableSet());
            }
            if (options.context != null) context = new LinkedHashMap<>(options.context);
        } catch (RuntimeException error) {
            sender.warn("ignored options that make no sense: " + error);
        }
    }

    /** Logs what the SDK does, or stops doing so. */
    public void debug(boolean on) {
        configure(new DataPlotOptions().debug(on));
    }

    void emit(String name, Who who, Map<String, ?> properties, Map<String, ?> details) {
        try {
            if (!Rules.isId(name) || name.isBlank()) {
                throw new Rules.CannotSend("an event needs a name of at most 200 characters");
            }
            // The ingestion service turns the address and the user agent into a country and a browser,
            // and then only keeps what the project's data policy allows.
            Map<String, Object> about = new LinkedHashMap<>();
            about.put("ip", who.ip);
            about.put("user_agent", who.userAgent);
            about.putAll(context);
            details.forEach((field, value) -> { if (value != null) about.put(field, value); });
            about.put("library", "dataplot-java");
            about.put("library_version", DataPlot.VERSION);
            about.put("platform", "server");
            about.values().removeIf(value -> value == null);

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("event_id", UUID.randomUUID().toString());
            event.put("event", name);
            event.put("user_id", who.userId);
            event.put("anonymous_id", who.anonymousId);
            event.put("timestamp", Json.time(Instant.now()));
            event.values().removeIf(value -> value == null);
            String start = Json.object(event, Set.of());
            String json =
                    start.substring(0, start.length() - 1)
                            + (properties == null
                                    ? ""
                                    : ",\"properties\":" + Json.object(properties, blocked))
                            + ",\"context\":"
                            + Json.object(about, Set.of())
                            + "}";
            sender.add(name, json);
        } catch (RuntimeException | StackOverflowError error) {
            sender.log("dropped " + name + ": " + error.getMessage());
        }
    }
}
