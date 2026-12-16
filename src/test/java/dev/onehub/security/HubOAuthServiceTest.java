package dev.onehub.security;

import static org.junit.jupiter.api.Assertions.*;

import dev.onehub.HubProperties;
import dev.onehub.security.HubOAuthService.AuthRequest;
import dev.onehub.security.HubOAuthService.Client;
import dev.onehub.security.HubOAuthService.OAuthException;
import dev.onehub.users.HubUsers;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;

class HubOAuthServiceTest {

    @TempDir Path home;

    record Hub(HubUsers users, HubOAuthService oauth) {}

    Hub hub() throws Exception {
        HubProperties props = new HubProperties(home.toString(), "owner-password-123", "rio", "https://hub.example", null);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        HubUsers users = new HubUsers(props, JsonMapper.builder().build(), beans.getBeanProvider(HubUsers.RemovalListener.class));
        HubOAuthService oauth = new HubOAuthService(props, users, JsonMapper.builder().build());
        beans.registerSingleton("oauth", oauth);
        return new Hub(users, oauth);
    }

    /** Runs the whole sign-in as Claude would and returns the access token. */
    static String signIn(HubOAuthService oauth, String name, String password) {
        Client c = oauth.register("Claude", List.of("https://claude.ai/api/mcp/auth_callback"));
        String verifier = "v".repeat(50);
        String id = oauth.startAuthorization(new AuthRequest(c, c.redirectUris().get(0), "s",
                HubOAuthService.pkceChallenge(verifier), "hub", Instant.now().getEpochSecond(), null));
        String code = oauth.approve(id, name, password);
        return oauth.exchangeCode(c.clientId(), code, verifier, null).accessToken();
    }

    @Test
    void tokensRememberWhoSignedIn() throws Exception {
        Hub h = hub();
        h.users().acceptInvite(h.users().invite("ravi"), "friend-pass-1");
        assertEquals("rio", h.oauth().userFor(signIn(h.oauth(), "", "owner-password-123")));
        assertEquals("ravi", h.oauth().userFor(signIn(h.oauth(), "ravi", "friend-pass-1")));
        assertNull(h.oauth().userFor("made-up"));
    }

    @Test
    void tokensSavedBeforeMultiUserBelongToTheOwner() throws Exception {
        // oauth-store.json as the single-owner version wrote it: no "user" field.
        java.nio.file.Files.writeString(home.resolve("oauth-store.json"), """
                {"clients":{},"access":{"%s":{"clientId":"c","scope":"hub","expiresAt":%d}},"refresh":{}}
                """.formatted(HubOAuthService.hashHex("old-token"), Instant.now().getEpochSecond() + 600));
        assertEquals("rio", hub().oauth().userFor("old-token"));
    }

    @Test
    void wrongPasswordIsRefused() throws Exception {
        Hub h = hub();
        h.users().acceptInvite(h.users().invite("ravi"), "friend-pass-1");
        assertThrows(OAuthException.class, () -> signIn(h.oauth(), "ravi", "owner-password-123"));
    }

    @Test
    void removedUsersTokensStopWorking() throws Exception {
        Hub h = hub();
        h.users().acceptInvite(h.users().invite("ravi"), "friend-pass-1");
        String token = signIn(h.oauth(), "ravi", "friend-pass-1");
        h.users().remove("ravi");
        assertNull(h.oauth().userFor(token));
    }
}
