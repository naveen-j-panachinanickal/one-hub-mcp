package dev.onehub.web;

import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Small helpers for the JSON API: never cached, errors as {@code {"error": "..."}}. */
public final class Api {
    private Api() {}

    public static ResponseEntity<Object> ok(Object body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public static ResponseEntity<Object> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Map.of("error", message == null ? "Something went wrong." : message));
    }

    /** Not signed in (or a missing CSRF token), or signed in but not allowed. */
    public static ResponseEntity<Object> forbidden(Object session) {
        return session == null ? error(HttpStatus.UNAUTHORIZED, "Please sign in again.")
                : error(HttpStatus.FORBIDDEN, "Only the hub's owner can do that.");
    }
}
