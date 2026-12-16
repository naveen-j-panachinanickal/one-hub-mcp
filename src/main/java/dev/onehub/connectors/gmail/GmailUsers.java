package dev.onehub.connectors.gmail;

import dev.onehub.Hub;
import dev.onehub.HubProperties;
import dev.onehub.users.Callers;
import dev.onehub.users.HubUsers;
import io.modelcontextprotocol.common.McpTransportContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Gives each hub user their own Gmail accounts and nothing else.
 *
 * <ul>
 *   <li>Every user has a web token store in {@code users/<name>/gmail-tokens/},
 *       filled by "Link Gmail" on the hub's web pages.</li>
 *   <li>The owner also keeps the original {@code gmail-tokens/} store that
 *       {@code link-gmail} fills from a PC, so nothing already linked breaks.</li>
 * </ul>
 * Everything here is looked up by user name, which comes from the caller's
 * sign-in (see {@link Callers}), never from tool arguments.
 */
@Component
public class GmailUsers implements HubUsers.RemovalListener {

    private final Path home;
    private final String admin;
    private final boolean readOnly;
    private final String adminDefault;
    private final Path webCredentials;
    private final Callers callers;
    private final GmailAuth desktop;
    private final Map<String, GmailAuth> web = new ConcurrentHashMap<>();
    private final Map<String, GmailService> services = new ConcurrentHashMap<>();

    @Autowired
    public GmailUsers(HubProperties props, Callers callers) {
        this(props.homePath(), props.admin(), props.gmail() != null && props.gmail().readOnly(),
                props.gmail() == null ? null : props.gmail().defaultAccount(), callers);
    }

    GmailUsers(Path home, String admin, boolean readOnly, String adminDefault, Callers callers) {
        this.home = home;
        this.admin = admin;
        this.readOnly = readOnly;
        this.adminDefault = adminDefault;
        this.callers = callers;
        String env = System.getenv("GOOGLE_WEB_CREDENTIALS_PATH");
        this.webCredentials = env != null && !env.isBlank() ? Path.of(env) : home.resolve("google-web-credentials.json");
        this.desktop = GmailAuth.desktop(home, readOnly);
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
        return services.computeIfAbsent(user, u -> new GmailService(new GmailAccounts(stores(u),
                admin.equals(u) ? adminDefault : null)));
    }

    public GmailAccounts accounts(String user) {
        return service(user).accountsOfUser();
    }

    /** True once the owner has saved the "Web application" Google client on the hub. */
    public boolean webLinkingReady() {
        return Files.exists(webCredentials);
    }

    /** Where Gmail linked from the web is saved for this user. */
    public GmailAuth webStore(String user) {
        if (!webLinkingReady()) {
            throw new IllegalStateException("Linking Gmail from the web isn't set up on this hub yet: the owner needs to "
                    + "save a Google \"Web application\" OAuth client as " + webCredentials + ". See the README.");
        }
        return web.computeIfAbsent(user, u -> new GmailAuth(Hub.userHome(home, u).resolve("gmail-tokens"),
                webCredentials, readOnly));
    }

    private List<GmailAuth> stores(String user) {
        List<GmailAuth> out = new ArrayList<>();
        if (webLinkingReady()) out.add(webStore(user));
        if (admin.equals(user)) out.add(desktop);
        return out;
    }

    /** Removes a linked account of this user from every store that has it. */
    public boolean unlink(String user, String name) throws Exception {
        boolean removed = false;
        for (GmailAuth s : stores(user)) removed |= s.unlink(name);
        accounts(user).refresh();
        return removed;
    }

    public void rename(String user, String from, String to) throws Exception {
        GmailAccounts accounts = accounts(user);
        String target = GmailAuth.normalizeName(to);
        if (accounts.names().contains(target)) {
            throw new IllegalArgumentException("There is already an account named \"" + target + "\".");
        }
        accounts.storeOf(GmailAuth.normalizeName(from)).rename(from, target);
        accounts.refresh();
    }

    /** Called after a successful web link so cached addresses are looked up again. */
    void linked(String user) {
        accounts(user).refresh();
    }

    @Override
    public void userRemoved(String user) {
        web.remove(user);
        services.remove(user);
    }
}
