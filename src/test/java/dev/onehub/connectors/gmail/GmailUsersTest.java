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

/** Each hub user must only ever see their own mailboxes. */
class GmailUsersTest {

    static final String RIO = "rio@gmail.com", RAVI = "ravi@gmail.com";

    @TempDir Path home;
    GmailUsers users;

    static final String CLIENT = "{\"%s\":{\"client_id\":\"id\",\"client_secret\":\"secret\","
            + "\"auth_uri\":\"https://accounts.google.com/o/oauth2/auth\",\"token_uri\":\"https://oauth2.googleapis.com/token\","
            + "\"redirect_uris\":[\"https://hub.example/hub/google/callback\"]}}";

    static void saveToken(Path dir, String key) throws Exception {
        StoredCredential.getDefaultDataStore(new FileDataStoreFactory(dir.toFile()))
                .set(key, new StoredCredential().setRefreshToken("refresh-" + key));
    }

    static McpTransportContext signedIn(String user) {
        return McpTransportContext.create(Map.of(Callers.KEY, user));
    }

    static List<String> ids(GmailUsers u, String user) {
        return u.accounts(user).all().stream().map(GmailAccounts.Account::id).toList();
    }

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(home.resolve("google-credentials.json"), CLIENT.formatted("installed"));
        Files.writeString(home.resolve("google-web-credentials.json"), CLIENT.formatted("web"));
        saveToken(home.resolve("gmail-tokens"), "job@gmail.com");                     // the owner's PC-linked mailbox
        saveToken(home.resolve("users/rio_at_gmail.com/gmail-tokens"), RIO);         // the owner, from the web
        saveToken(home.resolve("users/ravi_at_gmail.com/gmail-tokens"), RAVI);       // a friend
        users = new GmailUsers(home, RIO, false, null, new Callers(RIO, false));
    }

    @Test
    void everyoneSeesOnlyTheirOwnMailboxes() {
        assertEquals(List.of(RIO, "job@gmail.com"), ids(users, RIO));
        assertEquals(List.of(RAVI), ids(users, RAVI));
        assertThrows(IllegalStateException.class, () -> users.accounts("anu@gmail.com").all());
    }

    @Test
    void toolCallsUseTheSignedInUserNotArguments() {
        assertSame(users.service(RAVI), users.service(signedIn(RAVI)));
        assertThrows(IllegalStateException.class, () -> users.service(McpTransportContext.EMPTY),
                "over HTTP, a call without a user must fail, never fall back to the owner");
        var e = assertThrows(IllegalArgumentException.class, () -> users.accounts(RAVI).one(RIO));
        assertTrue(e.getMessage().contains(RAVI));
        assertFalse(e.getMessage().contains("job@gmail.com"));
    }

    @Test
    void tagsPickTheSenderAndStayPerUser() {
        users.setTags(RIO, "job@gmail.com", List.of("job", "work"));
        users.setTags(RIO, RIO, List.of("primary", "finance"));
        assertEquals("job@gmail.com", users.accounts(RIO).one("work").id());
        assertEquals(RIO, users.accounts(RIO).one(null).id(), "primary sends by default");
        assertThrows(IllegalArgumentException.class, () -> users.accounts(RAVI).one("work"));
        assertEquals(List.of("primary", "finance"), new GmailUsers(home, RIO, false, null, new Callers(RIO, false))
                .accounts(RIO).tags().of(RIO), "tags survive a restart");
    }

    @Test
    void unlinkingOnlyTouchesTheCallersMailboxes() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> users.unlink(RAVI, "job@gmail.com"));
        assertEquals(2, ids(users, RIO).size());
        users.unlink(RAVI, RAVI);
        assertThrows(IllegalStateException.class, () -> users.accounts(RAVI).all());
    }

    @Test
    void localModeIsTheOwner() {
        GmailUsers local = new GmailUsers(home, "owner@localhost", false, null, new Callers("owner@localhost", true));
        assertEquals(List.of("job@gmail.com"), ids(local, "owner@localhost"));
        assertSame(local.service("owner@localhost"), local.service(McpTransportContext.EMPTY));
    }
}
