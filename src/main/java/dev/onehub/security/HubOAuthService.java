package dev.onehub.security;

import dev.onehub.HubProperties;
import dev.onehub.users.HubUsers;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * A minimal OAuth 2.1 authorization server for the hub's users.
 *
 * <p>When you add the hub as a custom connector, Claude registers itself here
 * (Dynamic Client Registration), sends you to /authorize, and gets a code back
 * once you type your hub name and password. Codes need PKCE (S256). Access tokens
 * last an hour; refresh tokens last 30 days and work once each (rotation). Every
 * token remembers which hub user it belongs to, which is how tool calls know
 * whose mailboxes to use. Only hashes of tokens are stored, in
 * ~/.one-hub/oauth-store.json.
 */
@Service
@Profile("!stdio")
public class HubOAuthService implements HubUsers.RemovalListener {

    static final long ACCESS_TTL_S = 3600;
    static final long REFRESH_TTL_S = 30L * 24 * 3600;
    static final long CODE_TTL_S = 300;
    static final long PENDING_TTL_S = 600;

    public record Client(String clientId, String clientName, List<String> redirectUris, long issuedAt) {}
    /** {@code user} is null in tokens saved before multi-user support: those belong to the owner. */
    public record StoredToken(String clientId, String scope, long expiresAt, String user) {}
    public record Store(Map<String, Client> clients, Map<String, StoredToken> access, Map<String, StoredToken> refresh) {}
    public record AuthRequest(Client client, String redirectUri, String state, String codeChallenge, String scope,
                              long created, String user) {}
    public record Tokens(String accessToken, String refreshToken, long expiresIn, String scope) {}

    public static class OAuthException extends RuntimeException {
        final String error;
        OAuthException(String error, String description) {
            super(description);
            this.error = error;
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final HubUsers users;
    private final Path file;
    private final JsonMapper json;
    private final Store store;
    private final Map<String, AuthRequest> pending = new ConcurrentHashMap<>();
    private final Map<String, AuthRequest> codes = new ConcurrentHashMap<>();
    private int failedLogins;
    private long lockedUntil;

    public HubOAuthService(HubProperties props, HubUsers users, JsonMapper json) throws Exception {
        this.users = users;
        this.json = json;
        this.file = props.homePath().resolve("oauth-store.json");
        this.store = Files.exists(file)
                ? json.readValue(file.toFile(), Store.class)
                : new Store(new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
    }

    // ---- client registration ----

    public synchronized Client register(String name, List<String> redirectUris) {
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new OAuthException("invalid_redirect_uri", "redirect_uris is required");
        }
        for (String uri : redirectUris) {
            URI u = URI.create(uri);
            boolean ok = "https".equals(u.getScheme()) || ("http".equals(u.getScheme()) && isLoopback(u));
            if (!ok) throw new OAuthException("invalid_redirect_uri", "Redirect URIs must be https or loopback: " + uri);
        }
        Client c = new Client(UUID.randomUUID().toString(), name, List.copyOf(redirectUris), Instant.now().getEpochSecond());
        store.clients().put(c.clientId(), c);
        save();
        return c;
    }

    public Client client(String clientId) {
        return clientId == null ? null : store.clients().get(clientId);
    }

    /** Exact match, or a loopback URI with any port (Claude Code uses a random local port). */
    public static boolean redirectAllowed(Client c, String requested) {
        for (String registered : c.redirectUris()) {
            if (registered.equals(requested)) return true;
            URI r = URI.create(registered), q = URI.create(requested);
            if (isLoopback(r) && isLoopback(q) && "http".equals(q.getScheme())
                    && r.getHost().equals(q.getHost()) && r.getPath().equals(q.getPath())) return true;
        }
        return false;
    }

    static boolean isLoopback(URI u) {
        return "localhost".equals(u.getHost()) || "127.0.0.1".equals(u.getHost()) || "[::1]".equals(u.getHost());
    }

    // ---- authorization ----

    public String startAuthorization(AuthRequest req) {
        String id = randomToken();
        pending.put(id, req);
        return id;
    }

    public AuthRequest pending(String requestId) {
        AuthRequest r = requestId == null ? null : pending.get(requestId);
        if (r == null || Instant.now().getEpochSecond() - r.created() > PENDING_TTL_S) return null;
        return r;
    }

    public void deny(String requestId) {
        pending.remove(requestId);
    }

    /** Checks the user's name and password. Returns a code, or throws with a message for the consent page. */
    public synchronized String approve(String requestId, String username, String password) {
        AuthRequest r = pending(requestId);
        if (r == null) throw new OAuthException("expired", "This sign-in request expired. Start again from Claude.");
        if (System.currentTimeMillis() < lockedUntil) {
            throw new OAuthException("locked", "Too many wrong passwords. Wait a minute and try again.");
        }
        String user = users.authenticate(username, password);
        if (user == null) {
            if (++failedLogins >= 5) {
                lockedUntil = System.currentTimeMillis() + 60_000;
                failedLogins = 0;
            }
            throw new OAuthException("wrong_password", "Wrong name or password.");
        }
        failedLogins = 0;
        pending.remove(requestId);
        String code = randomToken();
        codes.put(code, new AuthRequest(r.client(), r.redirectUri(), r.state(), r.codeChallenge(), r.scope(),
                Instant.now().getEpochSecond(), user));
        return code;
    }

    // ---- token endpoint ----

    public synchronized Tokens exchangeCode(String clientId, String code, String verifier, String redirectUri) {
        AuthRequest r = code == null ? null : codes.remove(code); // single use
        if (r == null || !r.client().clientId().equals(clientId)
                || Instant.now().getEpochSecond() - r.created() > CODE_TTL_S) {
            throw new OAuthException("invalid_grant", "Invalid or expired authorization code");
        }
        if (redirectUri != null && !redirectUri.equals(r.redirectUri())) {
            throw new OAuthException("invalid_grant", "redirect_uri mismatch");
        }
        if (verifier == null || !pkceChallenge(verifier).equals(r.codeChallenge())) {
            throw new OAuthException("invalid_grant", "PKCE verification failed");
        }
        return issue(clientId, r.scope(), r.user());
    }

    public synchronized Tokens refresh(String clientId, String refreshToken) {
        String h = hashHex(refreshToken);
        StoredToken t = store.refresh().get(h);
        if (t == null || !t.clientId().equals(clientId) || t.expiresAt() < Instant.now().getEpochSecond()
                || !users.exists(ownerOf(t))) {
            throw new OAuthException("invalid_grant", "Invalid or expired refresh token");
        }
        store.refresh().remove(h); // rotation: each refresh token works once
        return issue(clientId, t.scope(), ownerOf(t));
    }

    public synchronized void revoke(String token) {
        String h = hashHex(token);
        store.access().remove(h);
        store.refresh().remove(h);
        save();
    }

    /**
     * Used by the /mcp filter: the hub user an access token belongs to, or null if
     * the token is unknown, expired, or its user has been removed.
     */
    public String userFor(String accessToken) {
        StoredToken t = accessToken == null ? null : store.access().get(hashHex(accessToken));
        if (t == null || t.expiresAt() < Instant.now().getEpochSecond()) return null;
        String user = ownerOf(t);
        return users.exists(user) ? user : null;
    }

    /** Forgets every token of a removed user. */
    public synchronized void revokeUser(String user) {
        store.access().values().removeIf(t -> user.equals(ownerOf(t)));
        store.refresh().values().removeIf(t -> user.equals(ownerOf(t)));
        save();
    }

    @Override
    public void userRemoved(String user) {
        revokeUser(user);
    }

    private String ownerOf(StoredToken t) {
        return t.user() == null ? users.admin() : t.user();
    }

    private Tokens issue(String clientId, String scope, String user) {
        long now = Instant.now().getEpochSecond();
        String access = randomToken(), refresh = randomToken();
        store.access().put(hashHex(access), new StoredToken(clientId, scope, now + ACCESS_TTL_S, user));
        store.refresh().put(hashHex(refresh), new StoredToken(clientId, scope, now + REFRESH_TTL_S, user));
        save();
        return new Tokens(access, refresh, ACCESS_TTL_S, scope);
    }

    private void save() {
        long now = Instant.now().getEpochSecond();
        store.access().values().removeIf(t -> t.expiresAt() < now);
        store.refresh().values().removeIf(t -> t.expiresAt() < now);
        try {
            json.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), store);
            file.toFile().setReadable(false, false);
            file.toFile().setReadable(true, true);
        } catch (Exception e) {
            throw new IllegalStateException("Could not save " + file, e);
        }
    }

    // ---- crypto helpers ----

    static String pkceChallenge(String verifier) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(verifier));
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
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
