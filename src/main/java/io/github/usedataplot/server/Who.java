package io.github.usedataplot.server;

/** Who an event is about. Each method answers a new one. */
public final class Who {
    final String userId;
    final String anonymousId;
    final String ip;
    final String userAgent;

    private Who(String userId, String anonymousId, String ip, String userAgent) {
        this.userId = userId;
        this.anonymousId = anonymousId;
        this.ip = ip;
        this.userAgent = userAgent;
    }

    /** Somebody with your own ID for them. Null if nobody is signed in. */
    public static Who user(String userId) {
        return new Who(userId, null, null, null);
    }

    /** Somebody who is not signed in: any ID you can repeat, such as one from your session. */
    public static Who anonymous(String anonymousId) {
        return new Who(null, anonymousId, null, null);
    }

    /** The anonymous ID they had before they signed in. */
    public Who anonymousId(String anonymousId) {
        return new Who(userId, anonymousId, ip, userAgent);
    }

    /**
     * Their address, not your server's, to look up their country. DataPlot keeps the address itself
     * only if the project's data policy says so.
     */
    public Who ip(String ip) {
        return new Who(userId, anonymousId, ip, userAgent);
    }

    /** The {@code User-Agent} of their request, to know their browser and system. */
    public Who userAgent(String userAgent) {
        return new Who(userId, anonymousId, ip, userAgent);
    }
}
