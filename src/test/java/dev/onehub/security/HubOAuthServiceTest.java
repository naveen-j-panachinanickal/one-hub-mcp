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
        HubProperties props = new HubProperties(home.toString(), "rio@gmail.com", null, null, "https://hub.example", null, null);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        HubUsers users = new HubUsers(props, JsonMapper.builder().build(), beans.getBeanProvider(HubUsers.RemovalListener.class));
        HubOAuthService oauth = new HubOAuthService(props, users, JsonMapper.builder().build());
        beans.registerSingleton("oauth", oauth);
        return new Hub(users, oauth);
    }

    /** Runs the whole sign-in as Claude would and returns the access token. */
    static String signIn(HubOAuthService oauth, String email) {
        Client c = oauth.register("Claude", List.of("https://claude.ai/api/mcp/auth_callback"));
        String verifier = "v".repeat(50);
        String id = oauth.startAuthorization(new AuthRequest(c, c.redirectUris().get(0), "s",
                HubOAuthService.pkceChallenge(verifier), "hub", Instant.now().getEpochSecond(), null));
        String code = oauth.approveFor(id, email);
        return oauth.exchangeCode(c.clientId(), code, verifier, null).accessToken();
    }

    @Test
    void tokensRememberWhoSignedIn() throws Exception {
        Hub h = hub();
        h.users().add("ravi@gmail.com");
        assertEquals("rio@gmail.com", h.oauth().userFor(signIn(h.oauth(), "rio@gmail.com")));
        assertEquals("ravi@gmail.com", h.oauth().userFor(signIn(h.oauth(), "ravi@gmail.com")));
        assertNull(h.oauth().userFor("made-up"));
    }

    @Test
    void tokensSavedBeforeMultiUserBelongToTheOwner() throws Exception {
        // oauth-store.json as the single-owner version wrote it: no "user" field.
        java.nio.file.Files.writeString(home.resolve("oauth-store.json"), """
                {"clients":{},"access":{"%s":{"clientId":"c","scope":"hub","expiresAt":%d}},"refresh":{}}
                """.formatted(HubOAuthService.hashHex("old-token"), Instant.now().getEpochSecond() + 600));
        assertEquals("rio@gmail.com", hub().oauth().userFor("old-token"));
    }

    @Test
    void tokensFromThePasswordSignInBelongToTheOwner() throws Exception {
        java.nio.file.Files.writeString(home.resolve("oauth-store.json"), """
                {"clients":{},"access":{"%s":{"clientId":"c","scope":"hub","expiresAt":%d,"user":"rio"}},"refresh":{}}
                """.formatted(HubOAuthService.hashHex("pw-era-token"), Instant.now().getEpochSecond() + 600));
        assertEquals("rio@gmail.com", hub().oauth().userFor("pw-era-token"));
    }

    @Test
    void peopleNotOnTheHubAreRefused() throws Exception {
        Hub h = hub();
        assertThrows(OAuthException.class, () -> signIn(h.oauth(), "stranger@gmail.com"));
    }

    @Test
    void removedUsersTokensStopWorking() throws Exception {
        Hub h = hub();
        h.users().add("ravi@gmail.com");
        String token = signIn(h.oauth(), "ravi@gmail.com");
        h.users().remove("ravi@gmail.com");
        assertNull(h.oauth().userFor(token));
    }
}
