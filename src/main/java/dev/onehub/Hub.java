package dev.onehub;

import java.nio.file.Files;
import java.nio.file.Path;

/** Small shared helpers. */
public final class Hub {
    private Hub() {}

    /** Folder for local secrets (Google client, Gmail token, OAuth store). Default: ~/.one-hub */
    public static Path home(String configured) {
        String env = System.getenv("ONEHUB_HOME");
        String dir = configured != null && !configured.isBlank() ? configured
                : env != null && !env.isBlank() ? env
                : Path.of(System.getProperty("user.home"), ".one-hub").toString();
        Path p = Path.of(dir);
        try {
            Files.createDirectories(p);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot create " + p, e);
        }
        return p;
    }
}
