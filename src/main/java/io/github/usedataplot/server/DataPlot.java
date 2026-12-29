package io.github.usedataplot.server;

/**
 * Records what happens in your backend, for the person it happened to.
 *
 * <pre>{@code
 * DataPlot.initialize("dp_…", "https://…");
 * DataPlot.person("user_123").track("invoice_paid", Map.of("amount", 49));
 * }</pre>
 */
public final class DataPlot {
    /** Sent with every event. */
    public static final String VERSION = "0.1.1";

    private static volatile DataPlotClient shared;

    private DataPlot() {}

    /** Starts the shared client that {@code person} and the rest use. Do it once, at the start. */
    public static DataPlotClient initialize(String apiKey, String host) {
        return initialize(new DataPlotOptions(apiKey, host));
    }

    /** The same, with more options. */
    public static synchronized DataPlotClient initialize(DataPlotOptions options) {
        if (shared == null) {
            shared = new DataPlotClient(options);
        } else {
            shared.configure(options);
        }
        return shared;
    }

    /** Who the next events are about, by your own user ID. */
    public static Person person(String userId) {
        return client("person").person(userId);
    }

    /** Who the next events are about, with everything you know from their request. */
    public static Person person(Who who) {
        return client("person").person(who);
    }

    /** Sends every waiting event now, and waits for it. */
    public static void flush() {
        client("flush").flush();
    }

    /** Sends what is left and stops. <b>Call it before the process exits.</b> */
    public static void shutdown() {
        client("shutdown").close();
    }

    /** Changes options after {@code initialize}. What is not set stays as it was. */
    public static void configure(DataPlotOptions options) {
        client("configure").configure(options);
    }

    /** Logs what the SDK does, or stops doing so. */
    public static void debug(boolean on) {
        client("debug").debug(on);
    }

    private static DataPlotClient client(String method) {
        DataPlotClient client = shared;
        if (client != null) return client;
        Sender.LOGGER.log(System.Logger.Level.WARNING, "call DataPlot.initialize before " + method);
        return Nowhere.CLIENT;
    }

    /** Before {@code initialize} there is nowhere to send to. Then this one drops everything. */
    private static final class Nowhere {
        static final DataPlotClient CLIENT = new DataPlotClient(new DataPlotOptions("none", "none"));

        static {
            CLIENT.close();
        }
    }
}
