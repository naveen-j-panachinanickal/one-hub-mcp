package dev.onehub.security;

import dev.onehub.HubProperties;
import dev.onehub.web.HubSignIn;
import dev.onehub.security.HubOAuthService.AuthRequest;
import dev.onehub.security.HubOAuthService.Client;
import dev.onehub.security.HubOAuthService.OAuthException;
import dev.onehub.security.HubOAuthService.Tokens;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The OAuth endpoints Claude talks to when you add the hub as a custom connector:
 * discovery (/.well-known/*), /register, /authorize, /hub/approve, /token and /revoke.
 */
@RestController
@Profile("!stdio")
public class OAuthController {

    private final HubOAuthService oauth;
    private final HubSignIn signIn;
    private final String base; // e.g. https://abc.trycloudflare.com
    private final String webApp; // the separate web app, or empty

    public OAuthController(HubOAuthService oauth, HubSignIn signIn, HubProperties props) {
        this.oauth = oauth;
        this.signIn = signIn;
        this.base = props.publicUrl().replaceAll("/+$", "");
        this.webApp = props.webBaseUrl();
    }

    String mcpUrl() {
        return base + "/mcp";
    }

    /** The bare address opens the dashboard. */
    @GetMapping("/")
    public ResponseEntity<Void> home() {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/dashboard")).build();
    }

    // ---- discovery ----

    @GetMapping({"/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp"})
    public Map<String, Object> protectedResource() {
        return Map.of("resource", mcpUrl(), "authorization_servers", List.of(base),
                "scopes_supported", List.of("hub"), "resource_name", "One Hub");
    }

    @GetMapping({"/.well-known/oauth-authorization-server", "/.well-known/oauth-authorization-server/mcp"})
    public Map<String, Object> authorizationServer() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("issuer", base);
        m.put("authorization_endpoint", base + "/authorize");
        m.put("token_endpoint", base + "/token");
        m.put("registration_endpoint", base + "/register");
        m.put("revocation_endpoint", base + "/revoke");
        m.put("response_types_supported", List.of("code"));
        m.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
        m.put("code_challenge_methods_supported", List.of("S256"));
        m.put("token_endpoint_auth_methods_supported", List.of("none"));
        m.put("scopes_supported", List.of("hub"));
        return m;
    }

    // ---- dynamic client registration (RFC 7591) ----

    @PostMapping(path = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> register(@RequestBody Map<String, Object> body) {
        try {
            @SuppressWarnings("unchecked")
            List<String> uris = body.get("redirect_uris") instanceof List<?> l ? (List<String>) l : null;
            Client c = oauth.register((String) body.getOrDefault("client_name", "MCP client"), uris);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("client_id", c.clientId());
            out.put("client_id_issued_at", c.issuedAt());
            out.put("client_name", c.clientName());
            out.put("redirect_uris", c.redirectUris());
            out.put("token_endpoint_auth_method", "none"); // public client, protected by PKCE
            out.put("grant_types", List.of("authorization_code", "refresh_token"));
            out.put("response_types", List.of("code"));
            return ResponseEntity.status(HttpStatus.CREATED).body(out);
        } catch (OAuthException e) {
            return error(e);
        }
    }

    // ---- authorization ----

    @GetMapping(path = "/authorize", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> authorize(@RequestParam Map<String, String> p) {
        Client client = oauth.client(p.get("client_id"));
        if (client == null) return page(HttpStatus.BAD_REQUEST, "Unknown client. Remove and re-add the connector in Claude.");
        String redirect = p.get("redirect_uri");
        if (redirect == null && client.redirectUris().size() == 1) redirect = client.redirectUris().get(0);
        if (redirect == null || !HubOAuthService.redirectAllowed(client, redirect)) {
            return page(HttpStatus.BAD_REQUEST, "This redirect address is not registered for the client.");
        }
        // From here on, errors go back to the client as a redirect.
        String state = p.get("state");
        if (!"code".equals(p.get("response_type"))) return back(redirect, state, "unsupported_response_type");
        if (p.get("code_challenge") == null || !"S256".equals(p.get("code_challenge_method"))) {
            return back(redirect, state, "invalid_request");
        }
        String id = oauth.startAuthorization(new AuthRequest(client, redirect, state, p.get("code_challenge"),
                p.getOrDefault("scope", "hub"), Instant.now().getEpochSecond(), null));
        if (!webApp.isEmpty()) {
            // The web app draws the consent page; its buttons post back to /hub/approve here.
            URI page = UriComponentsBuilder.fromUriString(webApp + "/connect").queryParam("request", id).build().toUri();
            return ResponseEntity.status(HttpStatus.FOUND).location(page).build();
        }
        return ResponseEntity.ok(ConsentPage.render(id, client.clientName(), URI.create(redirect).getHost(), null));
    }

    /** The consent page's buttons: Deny goes back to Claude; Continue goes to Google sign-in first. */
    @PostMapping(path = "/hub/approve", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> approve(@RequestParam("request_id") String requestId,
                                          @RequestParam(value = "password", required = false) String password,
                                          @RequestParam("action") String action) {
        AuthRequest r = oauth.pending(requestId);
        if (r == null) return page(HttpStatus.BAD_REQUEST, "This sign-in request expired. Start again from Claude.");
        if (!"approve".equals(action)) {
            oauth.deny(requestId);
            return back(r.redirectUri(), r.state(), "access_denied");
        }
        try {
            String google = signIn.start(password, user -> {
                String code = oauth.approveFor(requestId, user);
                URI to = UriComponentsBuilder.fromUriString(r.redirectUri()).queryParam("code", code)
                        .queryParamIfPresent("state", java.util.Optional.ofNullable(r.state())).encode().build().toUri();
                return ResponseEntity.status(HttpStatus.FOUND).location(to).build();
            });
            return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(google)).build();
        } catch (IllegalArgumentException | IllegalStateException e) {
            if (!webApp.isEmpty()) {
                // Back to the web app's connect page, which shows the error and lets them try again.
                URI again = UriComponentsBuilder.fromUriString(webApp + "/connect").queryParam("request", requestId)
                        .queryParam("error", e.getMessage()).encode().build().toUri();
                return ResponseEntity.status(HttpStatus.SEE_OTHER).location(again).build();
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.TEXT_HTML).body(
                    ConsentPage.render(requestId, r.client().clientName(), URI.create(r.redirectUri()).getHost(), e.getMessage()));
        }
    }

    // ---- token endpoint (form-encoded, RFC 6749) ----

    @PostMapping(path = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Map<String, Object>> token(@RequestParam Map<String, String> p) {
        try {
            if (oauth.client(p.get("client_id")) == null) throw new OAuthException("invalid_client", "Unknown client");
            Tokens t = switch (p.getOrDefault("grant_type", "")) {
                case "authorization_code" -> oauth.exchangeCode(p.get("client_id"), p.get("code"),
                        p.get("code_verifier"), p.get("redirect_uri"));
                case "refresh_token" -> oauth.refresh(p.get("client_id"), p.get("refresh_token"));
                default -> throw new OAuthException("unsupported_grant_type", "Use authorization_code or refresh_token");
            };
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("access_token", t.accessToken());
            out.put("token_type", "Bearer");
            out.put("expires_in", t.expiresIn());
            out.put("refresh_token", t.refreshToken());
            out.put("scope", t.scope());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
        } catch (OAuthException e) {
            return error(e);
        }
    }

    @PostMapping(path = "/revoke", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Void> revoke(@RequestParam("token") String token) {
        oauth.revoke(token);
        return ResponseEntity.ok().build();
    }

    // ---- helpers ----

    private static ResponseEntity<Map<String, Object>> error(OAuthException e) {
        HttpStatus status = "invalid_client".equals(e.error) ? HttpStatus.UNAUTHORIZED : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Map.of("error", e.error, "error_description", e.getMessage()));
    }

    private static ResponseEntity<String> back(String redirect, String state, String error) {
        URI to = UriComponentsBuilder.fromUriString(redirect).queryParam("error", error)
                .queryParamIfPresent("state", java.util.Optional.ofNullable(state)).encode().build().toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(to).build();
    }

    private static ResponseEntity<String> page(HttpStatus status, String message) {
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).body(ConsentPage.message(message));
    }
}
