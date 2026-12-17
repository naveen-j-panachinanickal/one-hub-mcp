package dev.onehub.web;

import static dev.onehub.web.Html.esc;

import dev.onehub.HubProperties;
import dev.onehub.connectors.Connector;
import dev.onehub.users.HubUsers;
import dev.onehub.web.WebSessions.Session;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The hub's web dashboard at {@code /dashboard}: sign in with Google to see your
 * linked accounts (each app draws its own card), the steps to connect Claude,
 * and, for the owner, who can use the hub.
 *
 * <p>When a separate web app is set (ONEHUB_WEB_URL), {@code /dashboard} just
 * sends people there.
 */
@RestController
@Profile("!stdio")
public class DashboardController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneOffset.UTC);

    private final HubUsers users;
    private final HubSignIn signIn;
    private final WebSessions sessions;
    private final List<Connector> connectors;
    private final String base;
    private final String version;
    private final String webApp;

    public DashboardController(HubUsers users, HubSignIn signIn, WebSessions sessions, List<Connector> connectors,
                               HubProperties props, @Value("${spring.ai.mcp.server.version:}") String version) {
        this.users = users;
        this.signIn = signIn;
        this.sessions = sessions;
        this.connectors = connectors;
        this.base = props.baseUrl();
        this.version = version;
        this.webApp = props.webBaseUrl();
    }

    // ---- sign in / out ----

    @GetMapping(path = "/dashboard", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> dashboard(HttpServletRequest req) {
        if (!webApp.isEmpty()) return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(webApp + "/dashboard")).build();
        Session s = sessions.current(req);
        if (s == null) return html(HttpStatus.OK, loginPage(null));
        return html(HttpStatus.OK, dashboardPage(s, sessions.takeNotice(req)));
    }

    @PostMapping(path = "/dashboard/login", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> login(@RequestParam(value = "password", required = false) String password) {
        try {
            String google = signIn.start(password, user -> ResponseEntity.status(HttpStatus.SEE_OTHER)
                    .header("Set-Cookie", sessions.start(user)).location(URI.create("/dashboard")).build());
            return redirect(google);
        } catch (Exception e) {
            return html(HttpStatus.UNAUTHORIZED, loginPage(e.getMessage()));
        }
    }

    @PostMapping(path = "/dashboard/logout")
    public ResponseEntity<String> logout(HttpServletRequest req, HttpServletResponse res) {
        sessions.end(req, res);
        return redirect("/dashboard");
    }

    // ---- owner: add and remove people ----

    @PostMapping(path = "/dashboard/users/add")
    public ResponseEntity<String> add(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                      @RequestParam("email") String email) {
        Session s = sessions.forPost(req, csrf);
        if (s == null || !users.isOwner(s.user())) return redirect("/dashboard");
        try {
            sessions.notice(req, "Added " + users.add(email) + ". They can now sign in with Google at " + base
                    + "/dashboard. Also add the address as a test user in Google Cloud (Google Auth Platform, Audience).");
        } catch (Exception e) {
            sessions.notice(req, e.getMessage());
        }
        return redirect("/dashboard");
    }

    @PostMapping(path = "/dashboard/join-password")
    public ResponseEntity<String> joinPassword(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                               @RequestParam(value = "password", required = false) String password) {
        Session s = sessions.forPost(req, csrf);
        if (s == null || !users.isOwner(s.user())) return redirect("/dashboard");
        try {
            users.setJoinPassword(password);
            sessions.notice(req, password == null || password.isBlank()
                    ? "Hub password turned off: only people already on the hub can sign in."
                    : "Hub password set. Share it with the connector URL; anyone with both can join.");
        } catch (Exception e) {
            sessions.notice(req, e.getMessage());
        }
        return redirect("/dashboard");
    }

    @PostMapping(path = "/dashboard/users/remove")
    public ResponseEntity<String> remove(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                         @RequestParam("email") String email) {
        Session s = sessions.forPost(req, csrf);
        if (s == null || !users.isOwner(s.user())) return redirect("/dashboard");
        try {
            sessions.notice(req, users.remove(email) ? "Removed " + email + " and everything the hub kept for them."
                    : email + " wasn't on the hub.");
        } catch (Exception e) {
            sessions.notice(req, e.getMessage());
        }
        return redirect("/dashboard");
    }

    // ---- pages ----

    private String loginPage(String error) {
        return Html.page("One Hub", "<h2>One Hub</h2><p>Sign in with your main Gmail to manage your connected accounts.</p>"
                + (error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>")
                + "<form class=\"stack\" method=\"post\" action=\"/dashboard/login\">"
                + "<label>Hub password <span class=\"muted\">(first time only)</span>"
                + "<input type=\"password\" name=\"password\" autocomplete=\"off\"></label>"
                + "<button class=\"primary\">Sign in with Google</button></form>"
                + "<p class=\"muted\">Google also asks to let the hub use that Gmail, so it's linked in the same step.</p>");
    }

    private String dashboardPage(Session s, String notice) {
        StringBuilder b = new StringBuilder()
                .append("<nav><h2>One Hub</h2><form method=\"post\" action=\"/dashboard/logout\">")
                .append("<span class=\"muted\">").append(esc(s.user())).append("</span> ")
                .append("<button>Sign out</button></form></nav>");
        if (notice != null) b.append("<p class=\"ok\">").append(esc(notice)).append("</p>");
        for (Connector c : connectors) b.append(c.dashboardHtml(s.user(), s.csrf()));
        b.append(connectCard(s.user()));
        if (users.isOwner(s.user())) b.append(ownerCard(s));
        b.append("<p class=\"muted\">One Hub ").append(esc(version)).append("</p>");
        return Html.page("One Hub dashboard", b.toString());
    }

    private String connectCard(String user) {
        return "<div class=\"card\"><h3>Connect Claude</h3><ol>"
                + "<li>In Claude, open <b>Settings, Connectors</b> and choose <b>Add custom connector</b>.</li>"
                + "<li>Name it <b>One For Many</b> and paste this URL: <span class=\"copy\">" + esc(base) + "/mcp</span></li>"
                + "<li>Click <b>Connect</b>, then <b>Continue with Google</b>, and pick <b>" + esc(user) + "</b>.</li>"
                + "<li>Ask Claude, e.g. \"what's new in my inbox?\" or \"send this from work\".</li>"
                + "</ol></div>";
    }

    private String ownerCard(Session s) {
        StringBuilder b = new StringBuilder("<div class=\"card\"><h3>People (owner only)</h3>");
        for (HubUsers.User u : users.list()) {
            b.append("<div class=\"row\"><b>").append(esc(u.email())).append("</b>");
            if (u.owner()) {
                b.append(" <span class=\"muted\">owner</span>");
            } else {
                b.append(" <span class=\"muted\">added ").append(DAY.format(Instant.ofEpochSecond(u.added())))
                        .append("</span><form method=\"post\" action=\"/dashboard/users/remove\">")
                        .append(csrf(s)).append("<input type=\"hidden\" name=\"email\" value=\"").append(esc(u.email()))
                        .append("\"><button class=\"danger\">Remove</button></form>");
            }
            b.append("</div>");
        }
        b.append("<p><b>Hub password:</b> ").append(users.joinOpen() ? "set. Anyone with it and the connector URL can join."
                        : "not set, so only the people above can sign in.").append("</p>")
                .append("<form class=\"row\" method=\"post\" action=\"/dashboard/join-password\">").append(csrf(s))
                .append("<input type=\"password\" name=\"password\" autocomplete=\"new-password\" minlength=\"10\" ")
                .append("placeholder=\"new hub password (10+)\"><button>Set</button></form>");
        if (users.joinOpen()) {
            b.append("<form class=\"row\" method=\"post\" action=\"/dashboard/join-password\">").append(csrf(s))
                    .append("<button class=\"danger\">Turn off hub password</button></form>");
        }
        return b.append("<form class=\"row\" method=\"post\" action=\"/dashboard/users/add\">").append(csrf(s))
                .append("<input type=\"email\" name=\"email\" placeholder=\"friend's main Gmail\" required size=\"28\">")
                .append("<button class=\"primary\">Add person</button></form>")
                .append("<p class=\"muted\">Share the connector URL and the hub password; a friend types the password once ")
                .append("and signs in with Google. Or add their address here and they need no password. ")
                .append("Removing someone deletes their linked mailboxes from the hub and signs them out.</p>")
                .append("</div>").toString();
    }

    private static String csrf(Session s) {
        return "<input type=\"hidden\" name=\"csrf\" value=\"" + esc(s.csrf()) + "\">";
    }

    private static ResponseEntity<String> html(HttpStatus status, String body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .header("X-Frame-Options", "DENY").contentType(MediaType.TEXT_HTML).body(body);
    }

    private static ResponseEntity<String> redirect(String to) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(to)).build();
    }
}
