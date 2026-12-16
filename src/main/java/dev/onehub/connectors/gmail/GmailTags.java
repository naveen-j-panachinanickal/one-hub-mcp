package dev.onehub.connectors.gmail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/**
 * One hub user's tags for their mailboxes, e.g. {@code work}, {@code finance}.
 *
 * <p>Tags let you say "send from work" instead of typing an address. A mailbox
 * can have several tags and several mailboxes can share one (searching "finance"
 * covers all of them). The tag {@code primary} is special: exactly one mailbox
 * has it, and mail is sent from it when you don't say otherwise.
 * Saved in {@code users/<email>/gmail-mailboxes.json}, keyed by email address.
 */
public class GmailTags {

    public static final String PRIMARY = "primary";
    /** Offered on the dashboard; any other short word works too. */
    public static final List<String> SUGGESTED = List.of("primary", "work", "job", "finance", "personal", "college", "shopping");
    private static final Pattern TAG = Pattern.compile("[a-z0-9][a-z0-9-]{0,19}");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    record Saved(Map<String, List<String>> tags) {}

    private final Path file;
    private final Map<String, List<String>> tags = new LinkedHashMap<>();

    /** {@code file} may be null for tags kept only in memory (tests). */
    public GmailTags(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            Saved s = JSON.readValue(file.toFile(), Saved.class);
            if (s.tags() != null) tags.putAll(s.tags());
        }
    }

    public synchronized List<String> of(String email) {
        return email == null ? List.of() : List.copyOf(tags.getOrDefault(email.toLowerCase(Locale.ROOT), List.of()));
    }

    /** The primary mailbox's address, or null if none is marked. */
    public synchronized String primary() {
        for (var e : tags.entrySet()) if (e.getValue().contains(PRIMARY)) return e.getKey();
        return null;
    }

    /** Replaces a mailbox's tags. Giving it {@code primary} takes that tag from any other mailbox. */
    public synchronized List<String> set(String email, List<String> raw) {
        String key = email.toLowerCase(Locale.ROOT);
        List<String> clean = normalize(raw);
        if (clean.contains(PRIMARY)) {
            for (var e : tags.entrySet()) {
                if (!e.getKey().equals(key)) e.setValue(e.getValue().stream().filter(t -> !PRIMARY.equals(t)).toList());
            }
        }
        tags.put(key, clean);
        save();
        return clean;
    }

    /** Adds {@code primary} to this mailbox only if no mailbox has it yet. */
    public synchronized void primaryIfNone(String email) {
        if (primary() != null) return;
        List<String> now = new ArrayList<>(of(email));
        now.add(0, PRIMARY);
        set(email, now);
    }

    public synchronized void forget(String email) {
        if (tags.remove(email.toLowerCase(Locale.ROOT)) != null) save();
    }

    static List<String> normalize(List<String> raw) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String r : raw == null ? List.<String>of() : raw) {
            for (String part : r.split("[,\\s]+")) {
                String t = part.trim().toLowerCase(Locale.ROOT);
                if (t.isEmpty()) continue;
                if (!TAG.matcher(t).matches()) {
                    throw new IllegalArgumentException("Tag \"" + part + "\" is not allowed. Use one short word: letters, digits or -.");
                }
                out.add(t);
            }
        }
        return List.copyOf(out);
    }

    private void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            JSON.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), new Saved(tags));
        } catch (Exception e) {
            throw new IllegalStateException("Could not save " + file, e);
        }
    }
}
