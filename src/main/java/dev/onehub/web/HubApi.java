package dev.onehub.web;

import dev.onehub.HubProperties;
import dev.onehub.connectors.Connector;
import dev.onehub.security.HubOAuthService;
import dev.onehub.security.HubOAuthService.AuthRequest;
import dev.onehub.users.HubUsers;
import dev.onehub.web.WebSessions.Session;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The JSON API that the web app (dashboard and connect page, see {@code web/})
 * calls. The web app forwards {@code /api/hub/*} to {@code /api/*} here, so to the
 * browser it's all one site and the session cookie stays on the web app's domain.
 *
 * <p>Sign-in itself stays on the hub: Google sends people back here, the hub
 * keeps every token, and the web app only ever holds the session cookie.
 * Calls that change something must send the session's CSRF token in the
 * {@value WebSessions#CSRF_HEADER} header.
 */
@RestController
@Profile("!stdio")
@RequestMapping("/api")
public class HubApi {

    public record App(String id, String name, List<String> permissions) {}

    public record Me(String email, boolean owner, String csrf, String mcpUrl, String version, List<App> apps) {}

    public record Person(String email, boolean owner, long added) {}

    public record Ticket(String ticket) {}

    public record NewPerson(String email) {}

    /** A hub password: typed to join (sign-in), or set by the owner (blank turns it off). */
    public record Password(String password) {}

    public record People(List<Person> people, boolean joinPasswordSet) {}

    public record ConnectInfo(String client, String returnsTo, String approveUrl, boolean joinPasswordSet, List<App> apps) {}

    private final HubUsers users;
    private final HubSignIn signIn;
    private final WebSessions sessions;
    private final HubOAuthService oauth;
    private final List<Connector> connectors;
    private final HubProperties props;
    private final String version;

    public HubApi(HubUsers users, HubSignIn signIn, WebSessions sessions, HubOAuthService oauth,
                  List<Connector> connectors, HubProperties props,
                  @Value("${spring.ai.mcp.server.version:}") String version) {
        this.users = users;
        this.signIn = signIn;
        this.sessions = sessions;
        this.oauth = oauth;
        this.connectors = connectors;
        this.props = props;
        this.version = version;
    }

    // ---- who am I ----

    @GetMapping("/me")
    public ResponseEntity<?> me(HttpServletRequest req) {
        Session s = sessions.current(req);
        if (s == null) return Api.error(HttpStatus.UNAUTHORIZED, "Not signed in.");
        return Api.ok(new Me(s.user(), users.isOwner(s.user()), s.csrf(), props.baseUrl() + "/mcp", version, apps()));
    }

    // ---- sign in and out ----

    /**
     * Where to send the browser to sign in with Google. Afterwards Google comes back to the hub, which hands the
     * web app a ticket. Someone new sends the shared hub password; a wrong one is refused here, before Google.
     */
    @PostMapping("/session/google")
    public ResponseEntity<?> google(@RequestBody(required = false) Password body) {
        try {
            String url = signIn.start(body == null ? null : body.password(), user -> {
                if (!props.hasWebApp()) {
                    return ResponseEntity.status(HttpStatus.SEE_OTHER).header("Set-Cookie", sessions.start(user))
                            .location(URI.create("/dashboard")).build();
                }
                return ResponseEntity.status(HttpStatus.SEE_OTHER)
                        .location(URI.create(props.webBaseUrl() + "/auth/done?ticket=" + sessions.ticket(user))).build();
            });
            return Api.ok(Map.of("url", url));
        } catch (IllegalArgumentException e) {
            return Api.error(HttpStatus.UNAUTHORIZED, e.getMessage());
        } catch (Exception e) {
            return Api.error(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }

    /** Trades a one-time ticket for the session cookie. */
    @PostMapping("/session/claim")
    public ResponseEntity<?> claim(@RequestBody Ticket body) {
        String cookie = sessions.claim(body == null ? null : body.ticket());
        if (cookie == null) return Api.error(HttpStatus.UNAUTHORIZED, "That sign-in has expired. Please sign in again.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Set-Cookie", cookie).body(Map.of("ok", true));
    }

    @PostMapping("/session/logout")
    public ResponseEntity<?> logout(HttpServletRequest req, HttpServletResponse res) {
        sessions.end(req, res);
        return Api.ok(Map.of("ok", true));
    }

    // ---- owner: who can use the hub ----

    @GetMapping("/users")
    public ResponseEntity<?> people(HttpServletRequest req) {
        Session s = sessions.forApi(req);
        if (s == null || !users.isOwner(s.user())) return Api.forbidden(s);
        return Api.ok(new People(users.list().stream().map(u -> new Person(u.email(), u.owner(), u.added())).toList(),
                users.joinOpen()));
    }

    /** Owner: set the shared hub password friends type to join, or turn it off with a blank one. */
    @PostMapping("/users/password")
    public ResponseEntity<?> joinPassword(HttpServletRequest req, @RequestBody(required = false) Password body) {
        Session s = sessions.forApi(req);
        if (s == null || !users.isOwner(s.user())) return Api.forbidden(s);
        try {
            users.setJoinPassword(body == null ? null : body.password());
            return Api.ok(Map.of("joinPasswordSet", users.joinOpen()));
        } catch (Exception e) {
            return Api.error(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PostMapping("/users")
    public ResponseEntity<?> add(HttpServletRequest req, @RequestBody NewPerson body) {
        Session s = sessions.forApi(req);
        if (s == null || !users.isOwner(s.user())) return Api.forbidden(s);
        try {
            return Api.ok(Map.of("email", users.add(body == null ? null : body.email())));
        } catch (Exception e) {
            return Api.error(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @DeleteMapping("/users/{email}")
    public ResponseEntity<?> remove(HttpServletRequest req, @PathVariable("email") String email) {
        Session s = sessions.forApi(req);
        if (s == null || !users.isOwner(s.user())) return Api.forbidden(s);
        try {
            return Api.ok(Map.of("removed", users.remove(email)));
        } catch (Exception e) {
            return Api.error(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    // ---- the page where someone connects Claude ----

    /** What the connect page shows for a pending sign-in from Claude. Its buttons post straight to {@code approveUrl}. */
    @GetMapping("/connect/{requestId}")
    public ResponseEntity<?> connect(@PathVariable("requestId") String requestId) {
        AuthRequest r = oauth.pending(requestId);
        if (r == null) return Api.error(HttpStatus.NOT_FOUND, "This sign-in request expired. Start again from Claude.");
        String client = r.client().clientName() == null ? "An app" : r.client().clientName();
        return Api.ok(new ConnectInfo(client, URI.create(r.redirectUri()).getHost(),
                props.baseUrl() + "/hub/approve", users.joinOpen(), apps()));
    }

    private List<App> apps() {
        return connectors.stream().map(c -> new App(c.id(), c.name(), c.permissions())).toList();
    }
}
