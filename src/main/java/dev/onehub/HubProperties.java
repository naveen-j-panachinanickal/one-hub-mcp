package dev.onehub;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings from application.properties or environment variables
 * (ONEHUB_HOME, ONEHUB_PASSWORD, ONEHUB_ADMIN_USER, ONEHUB_PUBLIC_URL, ONEHUB_GMAIL_READ_ONLY).
 */
@ConfigurationProperties(prefix = "onehub")
public record HubProperties(String home, String password, String adminUser, String publicUrl, Gmail gmail) {

    /** Name of the hub's owner when none is configured. */
    public static final String DEFAULT_ADMIN = "admin";

    public record Gmail(boolean readOnly, String defaultAccount) {}

    public Path homePath() {
        return Hub.home(home);
    }

    /** The owner's user name: they sign in with ONEHUB_PASSWORD and can invite others. */
    public String admin() {
        return adminUser == null || adminUser.isBlank() ? DEFAULT_ADMIN : adminUser.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public String baseUrl() {
        return publicUrl == null ? "" : publicUrl.replaceAll("/+$", "");
    }
}
