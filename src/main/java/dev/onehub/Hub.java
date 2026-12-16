package dev.onehub;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/** Small shared helpers. */
public final class Hub {
    private Hub() {}

    private static final Pattern EMAIL = Pattern.compile("[a-z0-9._%+-]{1,64}@[a-z0-9.-]{1,190}\\.[a-z]{2,24}");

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

    /** Lowercase, trimmed email address, or an error if it doesn't look like one. */
    public static String normalizeEmail(String email) {
        String e = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(e).matches() || e.contains("..")) {
            throw new IllegalArgumentException("\"" + email + "\" is not an email address.");
        }
        return e;
    }

    public static boolean isEmail(String s) {
        return s != null && EMAIL.matcher(s.trim().toLowerCase(Locale.ROOT)).matches() && !s.contains("..");
    }

    /**
     * A hub user's own folder, {@code <home>/users/<email with @ as _at_>}. Every app
     * keeps that user's secrets (e.g. Gmail tokens) inside it, so removing a user
     * removes everything of theirs, and one user's files never mix with another's.
     */
    public static Path userHome(Path home, String user) {
        String folder = normalizeEmail(user).replace("@", "_at_").replace('%', '_').replace('+', '_');
        return home.resolve("users").resolve(folder);
    }
}
