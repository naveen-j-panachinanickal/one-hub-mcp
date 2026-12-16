package dev.onehub.google;

import com.google.api.client.auth.oauth2.TokenResponse;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeRequestUrl;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import dev.onehub.Hub;
import dev.onehub.HubProperties;
import dev.onehub.web.Html;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every "go to Google and come back" the hub does on the web: signing in to the
 * hub, and linking a Gmail account.
 *
 * <ol>
 *   <li>{@link #start} remembers what to do afterwards (a {@link Handler}) under a
 *       random one-time "state", valid 15 minutes, and returns a short hub link.</li>
 *   <li>{@code /hub/google/start} sends the browser to Google's sign-in page.</li>
 *   <li>Google sends it back to {@code /hub/google/callback} with a code. We trade
 *       the code for tokens, read the Google-verified email address from the ID
 *       token, and run the handler.</li>
 * </ol>
 * The ID token comes straight from Google's token endpoint over HTTPS, so its
 * email can be trusted without checking a signature (OpenID Connect, section 3.1.3.7).
 *
 * <p>Uses the "Web application" OAuth client saved as
 * {@code ~/.one-hub/google-web-credentials.json}, with the redirect URI
 * {@code <ONEHUB_PUBLIC_URL>/hub/google/callback}.
 */
@RestController
@Profile("!stdio")
public class GoogleWeb {

    public static final List<String> IDENTITY_SCOPES = List.of("openid", "email");
    static final long STATE_TTL_MS = 15 * 60 * 1000;
    private static final JsonFactory JSON = GsonFactory.getDefaultInstance();
    private static final SecureRandom RANDOM = new SecureRandom();

    /** What Google gave back: who signed in, the tokens, and which scopes they actually allowed. */
    public record Grant(String email, TokenResponse tokens, Set<String> scopes) {
        public boolean allows(String scope) {
            return scopes.contains(scope);
        }
    }

    /** Runs when the person comes back from Google; returns the page or redirect to show. */
    @FunctionalInterface
    public interface Handler {
        ResponseEntity<String> done(Grant grant) throws Exception;
    }

    record Pending(List<String> scopes, String loginHint, Handler handler, long created) {}

    private final Path credentials;
    private final String base;
    private final NetHttpTransport transport = new NetHttpTransport();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    public GoogleWeb(HubProperties props) {
        this.credentials = credentialsFile(props.homePath());
        this.base = props.baseUrl();
    }

    public static Path credentialsFile(Path home) {
        String env = System.getenv("GOOGLE_WEB_CREDENTIALS_PATH");
        return env != null && !env.isBlank() ? Path.of(env) : home.resolve("google-web-credentials.json");
    }

    /** True once the "Web application" client is saved on the hub. */
    public boolean ready() {
        return Files.exists(credentials);
    }

    String callbackUrl() {
        return base + "/hub/google/callback";
    }

    /**
     * Step 1. Returns a one-time hub link that starts Google sign-in asking for
     * {@code scopes} (plus the person's email address), then runs {@code handler}.
     * {@code loginHint} pre-selects a Google account, or null to let them pick.
     */
    public String start(List<String> scopes, String loginHint, Handler handler) {
        if (!ready()) {
            throw new IllegalStateException("Google sign-in isn't set up on this hub yet: save a Google \"Web application\" "
                    + "OAuth client as " + credentials + " (see the README).");
        }
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> now - p.created() > STATE_TTL_MS);
        LinkedHashSet<String> all = new LinkedHashSet<>(IDENTITY_SCOPES);
        all.addAll(scopes);
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        pending.put(state, new Pending(List.copyOf(all), loginHint, handler, now));
        return base + "/hub/google/start?state=" + state;
    }

    private Pending pendingFor(String state) {
        Pending p = state == null ? null : pending.get(state);
        return p == null || System.currentTimeMillis() - p.created() > STATE_TTL_MS ? null : p;
    }

    private GoogleClientSecrets.Details client() throws Exception {
        try (Reader r = Files.newBufferedReader(credentials)) {
            GoogleClientSecrets s = GoogleClientSecrets.load(JSON, r);
            return s.getWeb() != null ? s.getWeb() : s.getInstalled();
        }
    }

    // ---- step 2 ----

    @GetMapping(path = "/hub/google/start", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> redirectToGoogle(@RequestParam(value = "state", required = false) String state) {
        Pending p = pendingFor(state);
        if (p == null) return page(HttpStatus.BAD_REQUEST, "This link has expired or was already used. Start again.");
        try {
            GoogleAuthorizationCodeRequestUrl url = new GoogleAuthorizationCodeRequestUrl(client().getClientId(),
                    callbackUrl(), p.scopes()).setState(state).setAccessType("offline");
            url.set("prompt", "select_account consent"); // pick the account, and always get a refresh token
            url.set("include_granted_scopes", "true");
            if (p.loginHint() != null) url.set("login_hint", p.loginHint());
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url.build())).build();
        } catch (Exception e) {
            return page(HttpStatus.INTERNAL_SERVER_ERROR, "Google sign-in isn't set up correctly: " + e.getMessage());
        }
    }

    // ---- step 3 ----

    @GetMapping(path = "/hub/google/callback", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> callback(@RequestParam(value = "state", required = false) String state,
                                           @RequestParam(value = "code", required = false) String code,
                                           @RequestParam(value = "error", required = false) String error) {
        Pending p = pendingFor(state);
        if (p == null) return page(HttpStatus.BAD_REQUEST, "This sign-in has expired or was already used. Start again.");
        pending.remove(state); // single use
        if (error != null || code == null) {
            return page(HttpStatus.BAD_REQUEST, "Google sign-in was cancelled (" + (error == null ? "no code" : error)
                    + "). Nothing was changed.");
        }
        Grant grant;
        try {
            grant = exchange(code);
        } catch (Exception e) {
            return page(HttpStatus.BAD_REQUEST, "Google sign-in failed: " + e.getMessage());
        }
        try {
            return p.handler().done(grant);
        } catch (Exception e) {
            return page(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private Grant exchange(String code) throws Exception {
        GoogleClientSecrets.Details c = client();
        GoogleTokenResponse tokens = new GoogleAuthorizationCodeTokenRequest(transport, JSON, c.getTokenUri(),
                c.getClientId(), c.getClientSecret(), code, callbackUrl()).execute();
        GoogleIdToken.Payload id = tokens.parseIdToken().getPayload();
        if (id.getEmail() == null || !Boolean.TRUE.equals(id.getEmailVerified())) {
            throw new IllegalStateException("Google didn't confirm an email address for this account.");
        }
        Set<String> scopes = tokens.getScope() == null ? Set.of() : Set.copyOf(Arrays.asList(tokens.getScope().split(" ")));
        return new Grant(Hub.normalizeEmail(id.getEmail()), tokens, scopes);
    }

    /** A simple One Hub page with a message and a link to the dashboard. */
    public static ResponseEntity<String> page(HttpStatus status, String text) {
        boolean ok = status.is2xxSuccessful();
        String body = "<h2>One Hub</h2><p class=\"" + (ok ? "ok" : "err") + "\">" + Html.esc(text) + "</p>"
                + "<p><a href=\"/dashboard\">Open your One Hub dashboard</a></p>";
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).body(Html.page("One Hub", body));
    }
}
