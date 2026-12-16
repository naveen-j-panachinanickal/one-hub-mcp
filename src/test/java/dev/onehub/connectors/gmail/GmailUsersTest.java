package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import com.google.api.client.auth.oauth2.StoredCredential;
import com.google.api.client.util.store.FileDataStoreFactory;
import dev.onehub.users.Callers;
import io.modelcontextprotocol.common.McpTransportContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Each hub user must only ever see their own Gmail accounts. */
class GmailUsersTest {

    @TempDir Path home;
    GmailUsers users;

    static final String CLIENT = "{\"%s\":{\"client_id\":\"id\",\"client_secret\":\"secret\","
            + "\"auth_uri\":\"https://accounts.google.com/o/oauth2/auth\",\"token_uri\":\"https://oauth2.googleapis.com/token\","
            + "\"redirect_uris\":[\"https://hub.example/hub/gmail/callback\"]}}";

    static void saveToken(Path dir, String name) throws Exception {
        StoredCredential.getDefaultDataStore(new FileDataStoreFactory(dir.toFile()))
                .set(name, new StoredCredential().setRefreshToken("refresh-" + name));
    }

    static McpTransportContext signedIn(String user) {
        return McpTransportContext.create(Map.of(Callers.KEY, user));
    }

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(home.resolve("google-credentials.json"), CLIENT.formatted("installed"));
        Files.writeString(home.resolve("google-web-credentials.json"), CLIENT.formatted("web"));
        saveToken(home.resolve("gmail-tokens"), "owner");               // the owner's PC-linked account
        saveToken(home.resolve("users/rio/gmail-tokens"), "personal");  // the owner, linked on the web
        saveToken(home.resolve("users/ravi/gmail-tokens"), "college");  // a friend
        users = new GmailUsers(home, "rio", false, null, new Callers("rio", false));
    }

    @Test
    void everyoneSeesOnlyTheirOwnAccounts() {
        assertEquals(List.of("owner", "personal"), users.accounts("rio").names());
        assertEquals(List.of("college"), users.accounts("ravi").names());
        assertEquals(List.of(), users.accounts("anu").names());
    }

    @Test
    void toolCallsUseTheSignedInUserNotArguments() {
        assertSame(users.service("ravi"), users.service(signedIn("ravi")));
        assertThrows(IllegalStateException.class, () -> users.service(McpTransportContext.EMPTY),
                "over HTTP, a call without a user must fail, never fall back to the owner");
        var e = assertThrows(IllegalArgumentException.class, () -> users.accounts("ravi").one("owner"));
        assertTrue(e.getMessage().contains("college"));
        assertFalse(e.getMessage().contains("personal"));
    }

    @Test
    void unlinkingOnlyTouchesTheCallersAccounts() throws Exception {
        assertFalse(users.unlink("ravi", "personal"));
        assertEquals(List.of("owner", "personal"), users.accounts("rio").names());
        assertTrue(users.unlink("ravi", "college"));
        assertEquals(List.of(), users.accounts("ravi").names());
    }

    @Test
    void renameKeepsTheToken() throws Exception {
        users.rename("ravi", "college", "studies");
        assertEquals(List.of("studies"), users.accounts("ravi").names());
        assertThrows(IllegalArgumentException.class, () -> users.rename("rio", "personal", "owner"));
    }

    @Test
    void localModeIsTheOwner() {
        GmailUsers local = new GmailUsers(home, "rio", false, null, new Callers("rio", true));
        assertEquals(List.of("owner", "personal"), local.service(McpTransportContext.EMPTY).accountsOfUser().names());
    }
}
