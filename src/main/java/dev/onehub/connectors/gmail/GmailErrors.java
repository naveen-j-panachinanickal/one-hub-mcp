package dev.onehub.connectors.gmail;

import com.google.api.client.googleapis.json.GoogleJsonResponseException;

final class GmailErrors {
    private GmailErrors() {}

    /** A short, readable reason for a failed Gmail call. */
    static String message(Exception e) {
        if (e instanceof GoogleJsonResponseException g && g.getDetails() != null) {
            return g.getDetails().getMessage();
        }
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** Thrown from tools; Spring AI turns it into an error result Claude can read. */
    static RuntimeException wrap(Exception e) {
        return new IllegalStateException("Gmail error: " + message(e));
    }
}
