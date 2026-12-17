package dev.onehub;

import java.nio.file.Path;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings from application.properties or environment variables
 * (ONEHUB_HOME, ONEHUB_OWNER_EMAIL, ONEHUB_PUBLIC_URL, ONEHUB_WEB_URL, ONEHUB_GMAIL_READ_ONLY).
 *
 * <p>{@code password} and {@code adminUser} are from the earlier password sign-in and
 * are only read to keep old data working.
 */
@ConfigurationProperties(prefix = "onehub")
public record HubProperties(String home, String ownerEmail, String password, String adminUser, String publicUrl,
                            String webUrl, Gmail gmail) {

    /** Hub account of the owner when no ONEHUB_OWNER_EMAIL is set (local mode). */
    public static final String LOCAL_OWNER = "owner@localhost";

    public record Gmail(boolean readOnly, String defaultAccount) {}

    public Path homePath() {
        return Hub.home(home);
    }

    /** The owner's main Gmail address: their hub account. Only they can add other people. */
    public String owner() {
        return ownerEmail == null || ownerEmail.isBlank() ? LOCAL_OWNER : Hub.normalizeEmail(ownerEmail);
    }

    /** User name of the owner under the earlier password sign-in, if one was set. */
    public String legacyAdmin() {
        return adminUser == null || adminUser.isBlank() ? "admin" : adminUser.trim().toLowerCase(Locale.ROOT);
    }

    public String baseUrl() {
        return publicUrl == null ? "" : publicUrl.replaceAll("/+$", "");
    }

    /**
     * The separate web app (dashboard and connect page, e.g. on Vercel), or empty
     * when the hub serves its own simple pages.
     */
    public String webBaseUrl() {
        return webUrl == null ? "" : webUrl.replaceAll("/+$", "");
    }

    public boolean hasWebApp() {
        return !webBaseUrl().isEmpty();
    }
}
