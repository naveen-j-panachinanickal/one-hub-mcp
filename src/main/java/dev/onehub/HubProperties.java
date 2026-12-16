package dev.onehub;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings from application.properties or environment variables
 * (ONEHUB_HOME, ONEHUB_PASSWORD, ONEHUB_PUBLIC_URL, ONEHUB_GMAIL_READ_ONLY).
 */
@ConfigurationProperties(prefix = "onehub")
public record HubProperties(String home, String password, String publicUrl, Gmail gmail) {

    public record Gmail(boolean readOnly, String defaultAccount) {}

    public Path homePath() {
        return Hub.home(home);
    }
}
