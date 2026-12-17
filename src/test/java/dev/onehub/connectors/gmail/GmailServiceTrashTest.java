package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import dev.onehub.connectors.gmail.GmailAccounts.Account;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GmailServiceTrashTest {

    private static final String MSG = """
            {"id":"m1","threadId":"t1","payload":{"headers":[
              {"name":"Subject","value":"Invoice"},{"name":"From","value":"shop@example.com"}]}}""";

    private final Account work = new Account("work", "work@example.com", List.of("work"));
    private final Account personal = new Account("personal", "me@example.com", List.of("personal"));
    private final FakeGmail workMail = new FakeGmail();
    private final FakeGmail personalMail = new FakeGmail()
            .on("GET", MSG)
            .on("POST", "{\"id\":\"m1\",\"threadId\":\"t1\"}");

    private GmailService service() {
        Map<Account, FakeGmail> fakes = new LinkedHashMap<>();
        fakes.put(work, workMail);
        fakes.put(personal, personalMail);
        return new GmailService(FakeGmail.accounts(fakes));
    }

    @Test
    void trashFindsTheOwningAccountAndNeverDeletes() throws Exception {
        var trashed = service().trashMessage("m1", null);

        assertEquals("personal", trashed.account().key());
        assertEquals("Invoice", MailText.header(trashed.value(), "Subject"));
        assertTrue(personalMail.calls.stream().anyMatch(c -> c.startsWith("POST") && c.contains("/messages/m1/trash")),
                personalMail.calls.toString());
        assertTrue(workMail.calls.stream().noneMatch(c -> c.startsWith("POST")), "nothing trashed in the other account");
        assertTrue(personalMail.calls.stream().noneMatch(c -> c.startsWith("DELETE")), "no permanent delete");
    }

    @Test
    void untrashUsesTheNamedAccount() throws Exception {
        var restored = service().untrashMessage("m1", "me@example.com");

        assertEquals("personal", restored.account().key());
        assertTrue(personalMail.calls.stream().anyMatch(c -> c.contains("/messages/m1/untrash")));
        assertTrue(workMail.calls.isEmpty());
    }
}
