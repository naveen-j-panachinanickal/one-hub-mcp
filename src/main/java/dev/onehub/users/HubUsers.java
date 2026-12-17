package dev.onehub.users;

import dev.onehub.Hub;
import dev.onehub.HubProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Who may use this hub. A hub account is a person's main Gmail address: they
 * prove it by signing in with Google, so the hub keeps no passwords.
 *
 * <p>The owner is ONEHUB_OWNER_EMAIL. Others get in two ways: the owner adds
 * their address, or they type the shared hub password the owner set, once, when
 * they first sign in; their Google address is then added for them. The list and
 * a hash of the hub password are kept in {@code ~/.one-hub/users.json}.
 */
@Service
@Profile("!stdio")
public class HubUsers {

    public record User(String email, boolean owner, long added) {}

    record Member(long added) {}
    /** The shared hub password, as a salted slow hash. */
    record JoinPassword(String salt, String hash) {}
    record Store(Map<String, Member> members, JoinPassword join) {}

    static final int MIN_PASSWORD = 10;
    private static final int ITERATIONS = 120_000;
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** Told when a user is removed, so each app can forget what it cached for them. */
    public interface RemovalListener {
        void userRemoved(String user);
    }

    private final Path home;
    private final Path file;
    private final String owner;
    private final JsonMapper json;
    private Store store;
    private int failures;
    private long lockedUntil;
    private final ObjectProvider<RemovalListener> listeners;

    @Autowired
    public HubUsers(HubProperties props, JsonMapper json, ObjectProvider<RemovalListener> listeners) throws Exception {
        this(props.homePath(), props.owner(), json, listeners);
    }

    HubUsers(Path home, String owner, JsonMapper json, ObjectProvider<RemovalListener> listeners) throws Exception {
        if (HubProperties.LOCAL_OWNER.equals(owner)) {
            throw new IllegalStateException("Set ONEHUB_OWNER_EMAIL to your main Gmail address before starting HTTP mode.");
        }
        this.home = home;
        this.owner = Hub.normalizeEmail(owner);
        this.json = json;
        this.listeners = listeners;
        this.file = home.resolve("users.json");
        Store loaded = Files.exists(file) ? json.readValue(file.toFile(), Store.class) : null;
        // users.json from the password version has no "members": start a fresh list.
        this.store = new Store(new ConcurrentHashMap<>(loaded == null || loaded.members() == null ? Map.of() : loaded.members()),
                loaded == null ? null : loaded.join());
    }

    public String owner() {
        return owner;
    }

    public boolean isOwner(String user) {
        return owner.equals(user);
    }

    /** True if this (Google-verified) address may use the hub. */
    public boolean exists(String email) {
        return email != null && (isOwner(email) || store.members().containsKey(email));
    }

    /** Everyone, owner first. */
    public List<User> list() {
        List<User> out = new ArrayList<>();
        out.add(new User(owner, true, 0));
        store.members().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> out.add(new User(e.getKey(), false, e.getValue().added())));
        return out;
    }

    /** Lets someone in by their main Gmail address. Returns the normalized address. */
    public synchronized String add(String rawEmail) {
        String email = Hub.normalizeEmail(rawEmail);
        if (exists(email)) throw new IllegalArgumentException(email + " can already use the hub.");
        store.members().put(email, new Member(Instant.now().getEpochSecond()));
        save();
        return email;
    }

    /**
     * Removes someone and everything the hub keeps for them (their linked Gmail
     * tokens and other app data in their folder). Their Claude sessions stop working.
     */
    public synchronized boolean remove(String rawEmail) throws Exception {
        String email = Hub.normalizeEmail(rawEmail);
        if (isOwner(email)) throw new IllegalArgumentException("The owner can't be removed.");
        if (store.members().remove(email) == null) return false;
        save();
        listeners.orderedStream().forEach(l -> l.userRemoved(email));
        deleteTree(Hub.userHome(home, email));
        return true;
    }

    // ---- the shared hub password ----

    /** True once the owner has set a hub password that lets new people join. */
    public boolean joinOpen() {
        return store.join() != null;
    }

    /** Sets (or, with null/blank, turns off) the password friends type to join. */
    public synchronized void setJoinPassword(String password) {
        if (password == null || password.isBlank()) {
            store = new Store(store.members(), null);
        } else {
            if (password.length() < MIN_PASSWORD) {
                throw new IllegalArgumentException("Use a hub password of at least " + MIN_PASSWORD + " characters.");
            }
            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);
            store = new Store(store.members(), new JoinPassword(b64(salt), b64(pbkdf2(password, salt))));
        }
        save();
    }

    /**
     * Checks the shared hub password. Five wrong tries lock it for a minute, so it
     * can't be guessed quickly.
     */
    public synchronized boolean checkJoinPassword(String password) {
        if (System.currentTimeMillis() < lockedUntil) {
            throw new IllegalStateException("Too many wrong passwords. Wait a minute and try again.");
        }
        JoinPassword j = store.join();
        boolean ok = j != null && password != null && java.security.MessageDigest.isEqual(
                pbkdf2(password, Base64.getUrlDecoder().decode(j.salt())), Base64.getUrlDecoder().decode(j.hash()));
        if (ok) {
            failures = 0;
        } else if (++failures >= 5) {
            lockedUntil = System.currentTimeMillis() + 60_000;
            failures = 0;
        }
        return ok;
    }

    static byte[] pbkdf2(String password, byte[] salt) {
        try {
            var spec = new javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
            return javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static void deleteTree(Path dir) throws Exception {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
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
}
