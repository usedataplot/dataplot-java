package io.github.usedataplot.server;

import java.util.Locale;

/** What an event may hold: the same numbers as the ingestion service. */
final class Rules {
    static final int EVENT_BYTES = 32 * 1024;
    static final int BODY_BYTES = 1024 * 1024;
    static final int BATCH = 500;
    static final int NAME_LENGTH = 200;
    static final int DEPTH = 5;
    static final int DESCRIPTION_LENGTH = 500;
    /** Room for {@code sent_at} and the comma between events, when estimating a request's size. */
    static final int OVERHEAD = 64;

    private Rules() {}

    static boolean isId(String id) {
        return id != null && !id.isEmpty() && id.codePointCount(0, id.length()) <= NAME_LENGTH;
    }

    /** {@code Checkout completed!} becomes {@code checkout_completed}, in any language. */
    static String toId(String name) {
        return name.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "_")
                .replaceAll("^_|_$", "");
    }

    static String text(String text, int length) {
        if (text == null || text.isBlank()) return null;
        String trimmed = text.strip();
        int count = Math.min(length, trimmed.codePointCount(0, trimmed.length()));
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, count));
    }

    /** Something that would only be refused by the server. */
    static final class CannotSend extends RuntimeException {
        private static final long serialVersionUID = 1L;

        CannotSend(String message) {
            super(message);
        }
    }
}
