package dev.onehub.connectors.gmail;

import com.google.api.client.auth.oauth2.TokenResponse;
import dev.onehub.Hub;
import dev.onehub.HubProperties;
import dev.onehub.google.GoogleWeb;
import dev.onehub.users.Callers;
import dev.onehub.users.HubUsers;
import io.modelcontextprotocol.common.McpTransportContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Gives each hub user their own mailboxes and nothing else.
 *
 * <ul>
 *   <li>Every user has a web token store in {@code users/<email>/gmail-tokens/},
 *       filled by Google sign-in on the hub, and their tags in
 *       {@code users/<email>/gmail-mailboxes.json}.</li>
 *   <li>The owner also keeps the original {@code gmail-tokens/} store that
 *       {@code link-gmail} fills from a PC, so nothing already linked breaks.</li>
 * </ul>
 * Everything here is looked up by the user's hub account, which comes from the
 * caller's sign-in (see {@link Callers}), never from tool arguments.
 */
@Component
public class GmailUsers implements HubUsers.RemovalListener {

    private static final Logger log = LoggerFactory.getLogger(GmailUsers.class);

    private final Path home;
    private final String owner;
    private final boolean readOnly;
    private final String ownerDefault;
    private final Path webCredentials;
    private final Callers callers;
    private final GmailAuth desktop;
    private final Map<String, GmailService> services = new ConcurrentHashMap<>();
    /** One store object per user: Google's file store keeps its contents in memory, so a second copy would go stale. */
    private final Map<String, GmailAuth> web = new ConcurrentHashMap<>();

    @Autowired
    public GmailUsers(HubProperties props, Callers callers) {
        this(props.homePath(), props.owner(), props.gmail() != null && props.gmail().readOnly(),
                props.gmail() == null ? null : props.gmail().defaultAccount(), callers);
        moveLegacyOwnerFolder(props.legacyAdmin());
    }

    GmailUsers(Path home, String owner, boolean readOnly, String ownerDefault, Callers callers) {
        this.home = home;
        this.owner = owner;
        this.readOnly = readOnly;
        this.ownerDefault = ownerDefault;
        this.callers = callers;
        this.webCredentials = GoogleWeb.credentialsFile(home);
        this.desktop = GmailAuth.desktop(home, readOnly);
    }

    /** The password version kept the owner's web-linked mailboxes in users/<name>/: move them to the owner's email folder. */
    private void moveLegacyOwnerFolder(String legacyAdmin) {
        try {
            Path old = home.resolve("users").resolve(legacyAdmin);
            if (!legacyAdmin.contains("@") && Files.isDirectory(old) && Hub.isEmail(owner)
                    && !Files.exists(Hub.userHome(home, owner))) {
                Files.move(old, Hub.userHome(home, owner));
                log.info("Moved the owner's linked mailboxes from users/{} to their email folder", legacyAdmin);
            }
        } catch (Exception e) {
            log.warn("Could not move users/{}: {}", legacyAdmin, e.getMessage());
        }
    }

    /** The Gmail permission the hub asks Google for. */
    public String scope() {
        return readOnly ? com.google.api.services.gmail.GmailScopes.GMAIL_READONLY
                : com.google.api.services.gmail.GmailScopes.GMAIL_MODIFY;
    }

    public boolean readOnly() {
        return readOnly;
    }

    /** The calling user's Gmail. */
    public GmailService service(McpTransportContext ctx) {
        return service(callers.user(ctx));
    }

    public String user(McpTransportContext ctx) {
        return callers.user(ctx);
    }

    public GmailService service(String user) {
        return services.computeIfAbsent(user, u -> new GmailService(new GmailAccounts(stores(u), tags(u),
                owner.equals(u) ? ownerDefault : null)));
    }

    public GmailAccounts accounts(String user) {
        return service(user).accountsOfUser();
    }

    /** Null if the mailbox answers Gmail, else why not (e.g. an expired link). */
    public String problem(String user, GmailAccounts.Account a) {
        if (a.email() == null) return "token not working";
        try {
            accounts(user).gmail(a).users().getProfile("me").execute();
            return null;
        } catch (Exception e) {
            return GmailErrors.message(e);
        }
    }

    /** True once the "Web application" Google client is saved on the hub. */
    public boolean webLinkingReady() {
        return Files.exists(webCredentials);
    }

    private boolean hasUserFolder(String user) {
        return Hub.isEmail(user);
    }

    private GmailAuth webStore(String user) {
        return web.computeIfAbsent(user, u -> new GmailAuth(Hub.userHome(home, u).resolve("gmail-tokens"),
                webCredentials, readOnly));
    }

    private GmailTags tags(String user) {
        return new GmailTags(hasUserFolder(user) ? Hub.userHome(home, user).resolve("gmail-mailboxes.json")
                : home.resolve("gmail-mailboxes.json"));
    }

    private List<GmailAuth> stores(String user) {
        List<GmailAuth> out = new ArrayList<>();
        if (webLinkingReady() && hasUserFolder(user)) out.add(webStore(user));
        if (owner.equals(user)) out.add(desktop);
        return out;
    }

    /**
     * Saves a mailbox that the user just signed in to with Google. Tags are added
     * to any it has; the first mailbox becomes primary.
     */
    public void link(String user, String email, TokenResponse tokens, List<String> newTags) throws Exception {
        if (!webLinkingReady() || !hasUserFolder(user)) throw new IllegalStateException("Google sign-in isn't set up on this hub.");
        GmailAccounts accounts = accounts(user);
        webStore(user).store(email, tokens);
        GmailTags t = accounts.tags();
        if (newTags != null && !newTags.isEmpty()) {
            List<String> merged = new ArrayList<>(t.of(email));
            merged.addAll(newTags);
            t.set(email, merged);
        }
        t.primaryIfNone(email);
        accounts.refresh();
    }

    /** Replaces the tags of one mailbox (named by address or a tag only it has). Returns the new tags. */
    public List<String> setTags(String user, String account, List<String> newTags) {
        GmailAccounts accounts = accounts(user);
        GmailAccounts.Account a = GmailAccounts.single(accounts.all(), account);
        if (a.email() == null) throw new IllegalStateException("That mailbox isn't working, so its address is unknown. Link it again first.");
        return accounts.tags().set(a.email(), newTags);
    }

    /** Removes one mailbox (by address, or a tag only it has) from every store that has it. */
    public String unlink(String user, String account) throws Exception {
        GmailAccounts accounts = accounts(user);
        GmailAccounts.Account a = GmailAccounts.single(accounts.all(), account);
        for (GmailAuth s : stores(user)) {
            s.unlink(a.key());
            if (a.email() != null) s.unlink(a.email());
        }
        if (a.email() != null) accounts.tags().forget(a.email());
        accounts.refresh();
        return a.id();
    }

    @Override
    public void userRemoved(String user) {
        services.remove(user);
        web.remove(user);
    }
}
