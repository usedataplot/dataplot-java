package io.github.usedataplot.server;

import java.util.Map;

/**
 * An event with a name and a description for your team.
 *
 * <pre>{@code
 * Event.named("Invoice paid").description("The bank confirmed it").properties(Map.of("amount", 49))
 * }</pre>
 */
public final class Event {
    final String name;
    String id;
    String description;
    Map<String, ?> properties;

    private Event(String name) {
        this.name = name;
    }

    /** What people read in DataPlot. */
    public static Event named(String name) {
        return new Event(name);
    }

    /**
     * What reports use, so keep it when you change the name. Without one it is made from the name:
     * {@code Invoice paid} becomes {@code invoice_paid}.
     */
    public Event id(String id) {
        this.id = id;
        return this;
    }

    /** What it means and when it is sent. */
    public Event description(String description) {
        this.description = description;
        return this;
    }

    public Event properties(Map<String, ?> properties) {
        this.properties = properties;
        return this;
    }
}
