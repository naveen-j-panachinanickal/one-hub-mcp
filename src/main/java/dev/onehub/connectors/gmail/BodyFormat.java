package dev.onehub.connectors.gmail;

import java.util.Locale;

/** How to show an email body to Claude. */
enum BodyFormat {
    TEXT, HTML;

    /** Blank means TEXT; anything other than text/html is an error Claude can fix. */
    static BodyFormat parse(String raw) {
        if (raw == null || raw.isBlank()) return TEXT;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "text", "plain" -> TEXT;
            case "html" -> HTML;
            default -> throw new IllegalArgumentException("format must be text or html, not \"" + raw + "\".");
        };
    }
}
