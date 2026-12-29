package io.github.usedataplot.server;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Options of a client. Only the key and the host are required.
 *
 * <pre>{@code
 * new DataPlotOptions("dp_…", "https://…").blocked("email").flushAt(50)
 * }</pre>
 */
public final class DataPlotOptions {
    final String apiKey;
    final String host;
    Collection<String> blocked;
    Map<String, ?> context;
    Integer flushAt;
    Duration flushInterval;
    Integer maxQueueSize;
    Duration timeout;
    Boolean debug;

    /** For {@code configure}: changes neither the key nor the host. */
    public DataPlotOptions() {
        this(null, null);
    }

    /**
     * @param apiKey a project's write key, which can only send events
     * @param host the address events are sent to; the setup page in DataPlot shows yours
     */
    public DataPlotOptions(String apiKey, String host) {
        this.apiKey = apiKey;
        this.host = host;
    }

    /** Properties with these names never leave your server, at any depth. */
    public DataPlotOptions blocked(String... names) {
        this.blocked = List.of(names);
        return this;
    }

    /** Sent with every event, such as {@code Map.of("app_version", "1.2.0")}. */
    public DataPlotOptions context(Map<String, ?> context) {
        this.context = context;
        return this;
    }

    /** Send as soon as this many events are waiting. 20 unless you change it, and at most 500. */
    public DataPlotOptions flushAt(int events) {
        this.flushAt = events;
        return this;
    }

    /** Send waiting events after this long. 5 seconds unless you change it. */
    public DataPlotOptions flushInterval(Duration interval) {
        this.flushInterval = interval;
        return this;
    }

    /** Most events kept while they cannot be sent. 1000. The oldest are dropped first. */
    public DataPlotOptions maxQueueSize(int events) {
        this.maxQueueSize = events;
        return this;
    }

    /** Give up on a request after this long, and retry it. 10 seconds unless you change it. */
    public DataPlotOptions timeout(Duration timeout) {
        this.timeout = timeout;
        return this;
    }

    /** Log what the SDK does, to the logger {@code dataplot}. */
    public DataPlotOptions debug(boolean on) {
        this.debug = on;
        return this;
    }
}
