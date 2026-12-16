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
 * The hub's web dashboard at {@code /dashboard}: sign in with your hub name and
 * password to see your linked accounts (each app draws its own card), the steps
 * to connect Claude, and, for the owner, who can use the hub, with invites.
 * Also the invite page at {@code /invite}, where a friend picks their password.
 */
@RestController
@Profile("!stdio")
public class DashboardController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneOffset.UTC);

    private final HubUsers users;
    private final WebSessions sessions;
    private final List<Connector> connectors;
    private final String base;
    private final String version;

    public DashboardController(HubUsers users, WebSessions sessions, List<Connector> connectors, HubProperties props,
                               @Value("${spring.ai.mcp.server.version:}") String version) {
        this.users = users;
        this.sessions = sessions;
        this.connectors = connectors;
        this.base = props.baseUrl();
        this.version = version;
    }

    // ---- sign in / out ----

    @GetMapping(path = "/dashboard", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> dashboard(HttpServletRequest req) {
        Session s = sessions.current(req);
        if (s == null) return html(HttpStatus.OK, loginPage(null));
        return html(HttpStatus.OK, dashboardPage(s, sessions.takeNotice(req), null));
    }

    @PostMapping(path = "/dashboard/login", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> login(HttpServletResponse res,
                                        @RequestParam(value = "username", required = false) String username,
                                        @RequestParam(value = "password", required = false) String password) {
        if (sessions.locked()) return html(HttpStatus.TOO_MANY_REQUESTS, loginPage("Too many wrong tries. Wait a minute."));
        String user = users.authenticate(username, password);
        if (user == null) {
            sessions.failed();
            return html(HttpStatus.UNAUTHORIZED, loginPage("Wrong name or password."));
        }
        sessions.succeeded();
        sessions.start(user, res);
        return redirect("/dashboard");
    }

    @PostMapping(path = "/dashboard/logout")
    public ResponseEntity<String> logout(HttpServletRequest req, HttpServletResponse res) {
        sessions.end(req, res);
        return redirect("/dashboard");
    }

    // ---- owner: invite and remove people ----

    @PostMapping(path = "/dashboard/invite", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> invite(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                         @RequestParam("name") String name) {
        Session s = sessions.forPost(req, csrf);
        if (s == null || !users.isAdmin(s.user())) return redirect("/dashboard");
        try {
            String link = inviteLink(users.invite(name));
            // Shown once, on this page only: the link itself is never stored.
            return html(HttpStatus.OK, dashboardPage(s, null, new Invite(HubUsers.normalizeName(name), link)));
        } catch (Exception e) {
            sessions.notice(req, e.getMessage());
            return redirect("/dashboard");
        }
    }

    @PostMapping(path = "/dashboard/users/remove")
    public ResponseEntity<String> remove(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                         @RequestParam("name") String name) {
        Session s = sessions.forPost(req, csrf);
        if (s == null || !users.isAdmin(s.user())) return redirect("/dashboard");
        try {
            sessions.notice(req, users.remove(name) ? "Removed " + name + " and everything the hub kept for them."
                    : "No user called " + name + ".");
        } catch (Exception e) {
            sessions.notice(req, e.getMessage());
        }
        return redirect("/dashboard");
    }

    public String inviteLink(String token) {
        return base + "/invite?token=" + token;
    }

    // ---- invite page (for the friend) ----

    @GetMapping(path = "/invite", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> invitePage(@RequestParam(value = "token", required = false) String token) {
        String name = users.invitedName(token);
        if (name == null) return html(HttpStatus.BAD_REQUEST, Html.message("Invite",
                "This invite link is wrong, used or expired. Ask the hub owner for a new one.", true));
        return html(HttpStatus.OK, invitePage(token, name, null));
    }

    @PostMapping(path = "/invite", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> acceptInvite(HttpServletResponse res, @RequestParam("token") String token,
                                               @RequestParam("password") String password,
                                               @RequestParam("password2") String password2) {
        String name = users.invitedName(token);
        if (name == null) return invitePage(token);
        if (!password.equals(password2)) return html(HttpStatus.BAD_REQUEST, invitePage(token, name, "The two passwords differ."));
        try {
            users.acceptInvite(token, password);
        } catch (IllegalArgumentException e) {
            return html(HttpStatus.BAD_REQUEST, invitePage(token, name, e.getMessage()));
        }
        sessions.start(name, res);
        return redirect("/dashboard");
    }

    // ---- pages ----

    record Invite(String name, String link) {}

    private String loginPage(String error) {
        return Html.page("One Hub", "<h2>One Hub</h2><p>Sign in to manage your connected accounts.</p>"
                + (error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>")
                + "<form class=\"stack\" method=\"post\" action=\"/dashboard/login\">"
                + "<label>Your name on this hub<input name=\"username\" autocomplete=\"username\" autofocus "
                + "placeholder=\"leave empty if you are the owner\"></label>"
                + "<label>Password<input type=\"password\" name=\"password\" autocomplete=\"current-password\" required></label>"
                + "<button class=\"primary\">Sign in</button></form>");
    }

    private String invitePage(String token, String name, String error) {
        return Html.page("Join One Hub", "<h2>Welcome, " + esc(name) + "</h2>"
                + "<p>You've been invited to One Hub, a connector that lets Claude use your Gmail (and more apps later). "
                + "Choose a password for your hub account. Your hub name is <b>" + esc(name) + "</b>.</p>"
                + (error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>")
                + "<form class=\"stack\" method=\"post\" action=\"/invite\">"
                + "<input type=\"hidden\" name=\"token\" value=\"" + esc(token) + "\">"
                + "<input type=\"hidden\" name=\"username\" value=\"" + esc(name) + "\" autocomplete=\"username\">"
                + "<label>Password (10+ characters)<input type=\"password\" name=\"password\" minlength=\"10\" "
                + "autocomplete=\"new-password\" required autofocus></label>"
                + "<label>Same password again<input type=\"password\" name=\"password2\" minlength=\"10\" "
                + "autocomplete=\"new-password\" required></label>"
                + "<button class=\"primary\">Create my account</button></form>"
                + "<p class=\"muted\">The hub's owner runs this server. Your Google sign-in is stored on it so Claude "
                + "can reach your mail for you.</p>");
    }

    private String dashboardPage(Session s, String notice, Invite invite) {
        StringBuilder b = new StringBuilder()
                .append("<nav><h2>One Hub</h2><form method=\"post\" action=\"/dashboard/logout\">")
                .append("<span class=\"muted\">Signed in as <b>").append(esc(s.user())).append("</b></span> ")
                .append("<button>Sign out</button></form></nav>");
        if (notice != null) b.append("<p class=\"ok\">").append(esc(notice)).append("</p>");
        if (invite != null) {
            b.append("<div class=\"card\"><h3>Invite link for ").append(esc(invite.name())).append("</h3>")
                    .append("<p>Send this to them. It works once, for 48 hours, and is shown only now:</p>")
                    .append("<p class=\"copy\">").append(esc(invite.link())).append("</p>")
                    .append("<p class=\"muted\">Also add their Gmail address as a test user in Google Cloud ")
                    .append("(Google Auth Platform, Audience), or Google will refuse their sign-in.</p></div>");
        }
        for (Connector c : connectors) b.append(c.dashboardHtml(s.user(), s.csrf()));
        b.append(connectCard(s.user()));
        if (users.isAdmin(s.user())) b.append(adminCard(s));
        b.append("<p class=\"muted\">One Hub ").append(esc(version)).append("</p>");
        return Html.page("One Hub dashboard", b.toString());
    }

    private String connectCard(String user) {
        return "<div class=\"card\"><h3>Connect Claude</h3><ol>"
                + "<li>In Claude, open <b>Settings, Connectors</b> and choose <b>Add custom connector</b>.</li>"
                + "<li>Name it <b>One For Many</b> and paste this URL: <span class=\"copy\">" + esc(base) + "/mcp</span></li>"
                + "<li>Click <b>Connect</b> and sign in with your hub name <b>" + esc(user) + "</b> and password.</li>"
                + "<li>Ask Claude, e.g. \"link my Gmail as personal\" or \"what's new in my inbox?\".</li>"
                + "</ol></div>";
    }

    private String adminCard(Session s) {
        StringBuilder b = new StringBuilder("<div class=\"card\"><h3>People (owner only)</h3>");
        for (HubUsers.User u : users.list()) {
            b.append("<div class=\"row\"><b>").append(esc(u.name())).append("</b>");
            if (u.admin()) {
                b.append(" <span class=\"muted\">owner</span>");
            } else {
                b.append(" <span class=\"muted\">joined ").append(DAY.format(Instant.ofEpochSecond(u.created())))
                        .append("</span><form method=\"post\" action=\"/dashboard/users/remove\">")
                        .append(csrf(s)).append("<input type=\"hidden\" name=\"name\" value=\"").append(esc(u.name()))
                        .append("\"><button class=\"danger\">Remove</button></form>");
            }
            b.append("</div>");
        }
        List<String> pending = users.pendingInvites();
        if (!pending.isEmpty()) {
            b.append("<p class=\"muted\">Invited, not joined yet: ").append(esc(String.join(", ", pending))).append("</p>");
        }
        return b.append("<form class=\"row\" method=\"post\" action=\"/dashboard/invite\">").append(csrf(s))
                .append("<input name=\"name\" placeholder=\"friend's name, e.g. ravi\" required>")
                .append("<button class=\"primary\">Create invite link</button></form>")
                .append("<p class=\"muted\">Removing someone deletes their linked accounts from the hub and signs them out.</p>")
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
