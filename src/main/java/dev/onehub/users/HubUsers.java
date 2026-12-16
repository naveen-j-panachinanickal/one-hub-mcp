package dev.onehub.users;

import dev.onehub.Hub;
import dev.onehub.HubProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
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
 * <p>The owner is ONEHUB_OWNER_EMAIL. The owner adds other people by their main
 * Gmail address; the list is kept in {@code ~/.one-hub/users.json}.
 */
@Service
@Profile("!stdio")
public class HubUsers {

    public record User(String email, boolean owner, long added) {}

    record Member(long added) {}
    record Store(Map<String, Member> members) {}

    /** Told when a user is removed, so each app can forget what it cached for them. */
    public interface RemovalListener {
        void userRemoved(String user);
    }

    private final Path home;
    private final Path file;
    private final String owner;
    private final JsonMapper json;
    private final Store store;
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
        this.store = new Store(new ConcurrentHashMap<>(loaded == null || loaded.members() == null ? Map.of() : loaded.members()));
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
