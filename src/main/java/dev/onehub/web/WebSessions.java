package dev.onehub.web;

import dev.onehub.HubProperties;
import dev.onehub.users.HubUsers;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Sign-in sessions for the hub's web pages (the dashboard).
 *
 * <p>After you sign in, your browser gets a random session cookie (HttpOnly, so
 * page scripts can't read it; Secure on https; SameSite=Lax, so other sites
 * can't post forms with it). Sessions live in memory for 12 hours: a restart
 * just signs you out. Every form also carries a per-session CSRF token.
 *
 * <p>When the dashboard is a separate web app, Google sends the person back to the
 * hub, not to that app, so the hub can't set the cookie there directly. Instead it
 * hands out a one-time {@linkplain #ticket ticket} (valid 2 minutes) that the web
 * app trades for the cookie through its proxy to the hub ({@link #claim}).
 */
@Service
@Profile("!stdio")
public class WebSessions implements HubUsers.RemovalListener {

    public static final String COOKIE = "onehub_session";
    static final long TTL_MS = 12L * 3600 * 1000;
    static final long TICKET_TTL_MS = 2L * 60 * 1000;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** A signed-in browser: who it is and the token its forms must send back. */
    public record Session(String user, String csrf, long expiresAt) {}

    private record Ticket(String user, long expiresAt) {}

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> notices = new ConcurrentHashMap<>();
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final boolean secure;

    public WebSessions(HubProperties props) {
        this.secure = props.baseUrl().startsWith("https://");
    }

    /** Starts a session for {@code user}; returns the Set-Cookie header value to send. */
    public String start(String user) {
        dropExpired();
        String id = random();
        sessions.put(id, new Session(user, random(), System.currentTimeMillis() + TTL_MS));
        return cookie(id, TTL_MS / 1000);
    }

    /** A one-time ticket that {@link #claim} turns into a session for {@code user}. */
    public String ticket(String user) {
        long now = System.currentTimeMillis();
        tickets.values().removeIf(t -> t.expiresAt() < now);
        String id = random();
        tickets.put(id, new Ticket(user, now + TICKET_TTL_MS));
        return id;
    }

    /** Uses up a ticket: the Set-Cookie header value for its new session, or null if it's unknown or expired. */
    public String claim(String ticket) {
        Ticket t = ticket == null ? null : tickets.remove(ticket);
        if (t == null || t.expiresAt() < System.currentTimeMillis()) return null;
        return start(t.user());
    }

    /** The signed-in session for this browser, or null. */
    public Session current(HttpServletRequest req) {
        String id = cookieValue(req);
        Session s = id == null ? null : sessions.get(id);
        if (s == null || s.expiresAt() < System.currentTimeMillis()) return null;
        return s;
    }

    /** The session, if the form's CSRF token matches it; otherwise null. */
    public Session forPost(HttpServletRequest req, String csrf) {
        Session s = current(req);
        if (s == null || csrf == null) return null;
        return MessageDigest.isEqual(s.csrf().getBytes(StandardCharsets.UTF_8), csrf.getBytes(StandardCharsets.UTF_8)) ? s : null;
    }

    /** Header the web app sends its CSRF token in, on every API call that changes something. */
    public static final String CSRF_HEADER = "X-CSRF-Token";

    /** The session for a JSON API call; changes (anything but GET) must also carry the CSRF header. */
    public Session forApi(HttpServletRequest req) {
        return "GET".equals(req.getMethod()) ? current(req) : forPost(req, req.getHeader(CSRF_HEADER));
    }

    /** A one-line message to show on the next dashboard page this browser loads. */
    public void notice(HttpServletRequest req, String text) {
        String id = cookieValue(req);
        if (id != null && sessions.containsKey(id)) notices.put(id, text);
    }

    /** The pending message, removed once read, or null. */
    public String takeNotice(HttpServletRequest req) {
        String id = cookieValue(req);
        return id == null ? null : notices.remove(id);
    }

    public void end(HttpServletRequest req, HttpServletResponse res) {
        String id = cookieValue(req);
        if (id != null) {
            sessions.remove(id);
            notices.remove(id);
        }
        res.addHeader("Set-Cookie", cookie("", 0));
    }

    /** Signs out every browser of a user (e.g. when they are removed). */
    public void endAll(String user) {
        sessions.values().removeIf(s -> s.user().equals(user));
        tickets.values().removeIf(t -> t.user().equals(user));
    }

    @Override
    public void userRemoved(String user) {
        endAll(user);
    }

    // ---- helpers ----

    private String cookie(String value, long maxAgeSeconds) {
        return COOKIE + "=" + value + "; Path=/; Max-Age=" + maxAgeSeconds + "; HttpOnly; SameSite=Lax"
                + (secure ? "; Secure" : "");
    }

    private static String cookieValue(HttpServletRequest req) {
        if (req.getCookies() == null) return null;
        for (Cookie c : req.getCookies()) if (COOKIE.equals(c.getName())) return c.getValue();
        return null;
    }

    private void dropExpired() {
        long now = System.currentTimeMillis();
        sessions.values().removeIf(s -> s.expiresAt() < now);
        notices.keySet().retainAll(sessions.keySet());
    }

    private static String random() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
