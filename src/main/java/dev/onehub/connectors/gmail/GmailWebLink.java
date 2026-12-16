package dev.onehub.connectors.gmail;

import dev.onehub.HubProperties;
import dev.onehub.web.Html;
import dev.onehub.web.WebSessions;
import dev.onehub.web.WebSessions.Session;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Linking a Gmail account through the hub's own web pages, so nobody has to run
 * {@code link-gmail} on a PC.
 *
 * <ol>
 *   <li>A signed-in user asks to link an account under a name, from Claude
 *       ({@code gmail_link_account}) or the dashboard. We remember
 *       (user, name) under a random one-time "state" for 15 minutes.</li>
 *   <li>{@code /hub/gmail/start} sends the browser to Google's sign-in page.</li>
 *   <li>Google sends the browser back to {@code /hub/gmail/callback} with a code
 *       and the same state. The state tells us whose account it is, so the
 *       token lands in that user's own folder.</li>
 * </ol>
 * This needs a "Web application" OAuth client in Google Cloud whose redirect URI
 * is {@code <ONEHUB_PUBLIC_URL>/hub/gmail/callback}.
 */
@RestController
@Profile("!stdio")
public class GmailWebLink {

    static final long STATE_TTL_MS = 15 * 60 * 1000;
    private static final SecureRandom RANDOM = new SecureRandom();

    record Pending(String user, String name, long created) {}

    private final GmailUsers users;
    private final WebSessions sessions;
    private final String base;
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    public GmailWebLink(GmailUsers users, WebSessions sessions, HubProperties props) {
        this.users = users;
        this.sessions = sessions;
        this.base = props.baseUrl();
    }

    String callbackUrl() {
        return base + "/hub/gmail/callback";
    }

    /** Step 1: a one-time link that starts Google sign-in for this user's account name. */
    public String start(String user, String rawName) {
        String name = GmailAuth.normalizeName(rawName);
        users.webStore(user); // fails early with a clear message if web linking isn't set up
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> now - p.created() > STATE_TTL_MS);
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        pending.put(state, new Pending(user, name, now));
        return base + "/hub/gmail/start?state=" + state;
    }

    private Pending pendingFor(String state) {
        Pending p = state == null ? null : pending.get(state);
        return p == null || System.currentTimeMillis() - p.created() > STATE_TTL_MS ? null : p;
    }

    // ---- step 2 and 3 ----

    @GetMapping(path = "/hub/gmail/start", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> redirectToGoogle(@RequestParam(value = "state", required = false) String state) {
        Pending p = pendingFor(state);
        if (p == null) return page(HttpStatus.BAD_REQUEST, "This link has expired or was already used. Ask for a new one.", true);
        try {
            String url = users.webStore(p.user()).authorizationUrl(callbackUrl(), state);
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
        } catch (Exception e) {
            return page(HttpStatus.INTERNAL_SERVER_ERROR, GmailErrors.message(e), true);
        }
    }

    @GetMapping(path = "/hub/gmail/callback", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> callback(@RequestParam(value = "state", required = false) String state,
                                           @RequestParam(value = "code", required = false) String code,
                                           @RequestParam(value = "error", required = false) String error) {
        Pending p = state == null ? null : pending.remove(state); // single use
        if (p == null || System.currentTimeMillis() - p.created() > STATE_TTL_MS) {
            return page(HttpStatus.BAD_REQUEST, "This sign-in has expired or was already used. Start again.", true);
        }
        if (error != null || code == null) {
            return page(HttpStatus.BAD_REQUEST, "Google didn't link the account (" + (error == null ? "no code" : error)
                    + "). Nothing was changed.", true);
        }
        try {
            String email = users.webStore(p.user()).linkWithCode(p.name(), code, callbackUrl());
            users.linked(p.user());
            return page(HttpStatus.OK, "Linked " + email + " as \"" + p.name() + "\". You can close this tab and go "
                    + "back to Claude, or open your dashboard.", false);
        } catch (Exception e) {
            return page(HttpStatus.BAD_REQUEST, "Linking failed: " + GmailErrors.message(e), true);
        }
    }

    // ---- dashboard buttons ----

    @PostMapping(path = "/dashboard/gmail/link", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> linkFromDashboard(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                                    @RequestParam("name") String name) {
        Session s = sessions.forPost(req, csrf);
        if (s == null) return back(req, "Please sign in again.");
        try {
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(start(s.user(), name))).build();
        } catch (Exception e) {
            return back(req, GmailErrors.message(e));
        }
    }

    @PostMapping(path = "/dashboard/gmail/unlink", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> unlink(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                         @RequestParam("name") String name) {
        Session s = sessions.forPost(req, csrf);
        if (s == null) return back(req, "Please sign in again.");
        try {
            return back(req, users.unlink(s.user(), name) ? "Unlinked \"" + name + "\"." : "No account named \"" + name + "\".");
        } catch (Exception e) {
            return back(req, GmailErrors.message(e));
        }
    }

    @PostMapping(path = "/dashboard/gmail/rename", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> rename(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                         @RequestParam("name") String name, @RequestParam("to") String to) {
        Session s = sessions.forPost(req, csrf);
        if (s == null) return back(req, "Please sign in again.");
        try {
            users.rename(s.user(), name, to);
            return back(req, "Renamed \"" + name + "\" to \"" + GmailAuth.normalizeName(to) + "\".");
        } catch (Exception e) {
            return back(req, GmailErrors.message(e));
        }
    }

    private ResponseEntity<String> back(HttpServletRequest req, String notice) {
        sessions.notice(req, notice);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create("/dashboard")).build();
    }

    private static ResponseEntity<String> page(HttpStatus status, String text, boolean error) {
        String body = "<h2>Link Gmail</h2><p class=\"" + (error ? "err" : "ok") + "\">" + Html.esc(text) + "</p>"
                + "<p><a href=\"/dashboard\">Open your One Hub dashboard</a></p>";
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).body(Html.page("Link Gmail", body));
    }
}
