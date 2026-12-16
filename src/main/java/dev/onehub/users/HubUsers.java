package dev.onehub.users;

import dev.onehub.Hub;
import dev.onehub.HubProperties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * The people who may use this hub.
 *
 * <p>The owner (admin) signs in with ONEHUB_PASSWORD, as before. The owner can
 * invite a friend by name: that makes a one-time link, valid for 48 hours, where
 * the friend picks their own password. Only a salted, slow hash (PBKDF2) of each
 * password is kept, and only a hash of each invite link, in
 * {@code ~/.one-hub/users.json}.
 */
@Service
@Profile("!stdio")
public class HubUsers {

    static final long INVITE_TTL_S = 48 * 3600;
    static final int MIN_PASSWORD = 10;
    private static final int ITERATIONS = 120_000;
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    private static final SecureRandom RANDOM = new SecureRandom();

    public record User(String name, boolean admin, long created) {}

    record StoredUser(String salt, String hash, long created) {}
    record Invite(String name, long expiresAt) {}
    record Store(Map<String, StoredUser> users, Map<String, Invite> invites) {}

    /** Told when a user is removed, so each app can forget what it cached for them. */
    public interface RemovalListener {
        void userRemoved(String user);
    }

    private final Path home;
    private final Path file;
    private final String admin;
    private final byte[] adminPasswordHash;
    private final JsonMapper json;
    private final Store store;
    private final ObjectProvider<RemovalListener> listeners;

    @Autowired
    public HubUsers(HubProperties props, JsonMapper json, ObjectProvider<RemovalListener> listeners) throws Exception {
        this(props.homePath(), props.admin(), props.password(), json, listeners);
    }

    HubUsers(Path home, String admin, String adminPassword, JsonMapper json, ObjectProvider<RemovalListener> listeners)
            throws Exception {
        String pw = adminPassword == null ? "" : adminPassword;
        if (pw.length() < 12) {
            throw new IllegalStateException(
                    "Set ONEHUB_PASSWORD to a password of at least 12 characters before starting HTTP mode.");
        }
        this.home = home;
        this.admin = normalizeName(admin);
        this.adminPasswordHash = sha256(pw);
        this.json = json;
        this.listeners = listeners;
        this.file = home.resolve("users.json");
        this.store = Files.exists(file)
                ? json.readValue(file.toFile(), Store.class)
                : new Store(new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
    }

    public String admin() {
        return admin;
    }

    public boolean isAdmin(String user) {
        return admin.equals(user);
    }

    public boolean exists(String user) {
        return user != null && (isAdmin(user) || store.users().containsKey(user));
    }

    /** Everyone, owner first. */
    public List<User> list() {
        List<User> out = new ArrayList<>();
        out.add(new User(admin, true, 0));
        store.users().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> out.add(new User(e.getKey(), false, e.getValue().created())));
        return out;
    }

    /** Names with an invite that hasn't been used or expired yet. */
    public synchronized List<String> pendingInvites() {
        dropExpiredInvites();
        return store.invites().values().stream().map(Invite::name).sorted().toList();
    }

    // ---- invites ----

    /** Makes a one-time invite token for a new user. Returns the token (put it in a link). */
    public synchronized String invite(String rawName) {
        String name = normalizeName(rawName);
        if (exists(name)) throw new IllegalArgumentException("There is already a user called \"" + name + "\".");
        dropExpiredInvites();
        store.invites().values().removeIf(i -> i.name().equals(name)); // a new invite replaces an old one
        String token = randomToken();
        store.invites().put(hashHex(token), new Invite(name, now() + INVITE_TTL_S));
        save();
        return token;
    }

    /** The name an invite is for, or null if the link is wrong, used or expired. */
    public synchronized String invitedName(String token) {
        Invite i = token == null ? null : store.invites().get(hashHex(token));
        return i == null || i.expiresAt() < now() || exists(i.name()) ? null : i.name();
    }

    /** Uses an invite: creates the user with the password they chose. Returns their name. */
    public synchronized String acceptInvite(String token, String password) {
        String name = invitedName(token);
        if (name == null) throw new IllegalArgumentException("This invite link is wrong, used or expired. Ask for a new one.");
        checkPassword(password);
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        store.users().put(name, new StoredUser(b64(salt), b64(pbkdf2(password, salt)), now()));
        store.invites().remove(hashHex(token));
        save();
        return name;
    }

    static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new IllegalArgumentException("Use a password of at least " + MIN_PASSWORD + " characters.");
        }
    }

    // ---- sign-in ----

    /**
     * Checks a name and password. A blank name means the owner, so the owner's
     * old habit (password only) keeps working. Returns the user's name, or null.
     */
    public String authenticate(String rawName, String password) {
        String pw = password == null ? "" : password;
        String name = rawName == null || rawName.isBlank() ? admin : rawName.trim().toLowerCase(Locale.ROOT);
        if (isAdmin(name)) return MessageDigest.isEqual(sha256(pw), adminPasswordHash) ? admin : null;
        StoredUser u = store.users().get(name);
        if (u == null) {
            pbkdf2(pw, new byte[16]); // same work either way, so timing doesn't reveal who exists
            return null;
        }
        byte[] expected = Base64.getUrlDecoder().decode(u.hash());
        return MessageDigest.isEqual(pbkdf2(pw, Base64.getUrlDecoder().decode(u.salt())), expected) ? name : null;
    }

    // ---- removal ----

    /**
     * Removes a user and everything the hub keeps for them (their linked Gmail
     * tokens and other app data in their folder). Their Claude sessions stop working.
     */
    public synchronized boolean remove(String rawName) throws Exception {
        String name = normalizeName(rawName);
        if (isAdmin(name)) throw new IllegalArgumentException("The owner can't be removed.");
        boolean had = store.users().remove(name) != null;
        boolean hadInvite = store.invites().values().removeIf(i -> i.name().equals(name));
        if (!had && !hadInvite) return false;
        save();
        listeners.orderedStream().forEach(l -> l.userRemoved(name));
        deleteTree(Hub.userHome(home, name));
        return true;
    }

    private static void deleteTree(Path dir) throws Exception {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    // ---- helpers ----

    /** User names: 1-32 lowercase letters, digits, - or _. */
    public static String normalizeName(String name) {
        String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(n).matches()) {
            throw new IllegalArgumentException("User name \"" + name
                    + "\" is not allowed. Use 1-32 lowercase letters, digits, - or _, e.g. ravi.");
        }
        return n;
    }

    private void dropExpiredInvites() {
        long now = now();
        store.invites().values().removeIf(i -> i.expiresAt() < now);
    }

    private void save() {
        try {
            json.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), store);
            file.toFile().setReadable(false, false);
            file.toFile().setReadable(true, true);
        } catch (Exception e) {
            throw new IllegalStateException("Could not save " + file, e);
        }
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    static byte[] pbkdf2(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String hashHex(String s) {
        return HexFormat.of().formatHex(sha256(s));
    }

    static String randomToken() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return b64(b);
    }

    private static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
