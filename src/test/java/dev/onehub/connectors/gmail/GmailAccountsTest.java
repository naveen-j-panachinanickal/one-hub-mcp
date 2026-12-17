package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import dev.onehub.connectors.gmail.GmailAccounts.Account;
import java.util.List;
import org.junit.jupiter.api.Test;

class GmailAccountsTest {

    private final List<Account> all = List.of(
            new Account("work@example.com", "work@example.com", List.of("work", "job")),
            new Account("me@example.com", "me@example.com", List.of("primary", "finance")),
            new Account("bank@example.com", "bank@example.com", List.of("finance")));

    @Test
    void matchesByAddressOrTagIgnoringCase() {
        assertEquals("work@example.com", GmailAccounts.single(all, "Job").id());
        assertEquals("me@example.com", GmailAccounts.single(all, "ME@example.com").id());
        assertEquals(2, GmailAccounts.match(all, "finance").size(), "a shared tag picks every mailbox with it");
    }

    @Test
    void sharedTagCantPickTheSender() {
        var e = assertThrows(IllegalArgumentException.class, () -> GmailAccounts.single(all, "finance"));
        assertTrue(e.getMessage().contains("bank@example.com"), e.getMessage());
    }

    @Test
    void unknownAccountListsTheLinkedOnes() {
        var e = assertThrows(IllegalArgumentException.class, () -> GmailAccounts.match(all, "school"));
        assertTrue(e.getMessage().contains("work@example.com [work, job]"), e.getMessage());
    }

    @Test
    void tagsAreShortWordsAndPrimaryMoves() {
        GmailTags t = new GmailTags(null);
        assertEquals(List.of("work", "job"), t.set("a@x.com", List.of("Work, job", "work")));
        assertThrows(IllegalArgumentException.class, () -> t.set("a@x.com", List.of("../x")));
        t.set("a@x.com", List.of("primary"));
        t.set("b@x.com", List.of("primary", "finance"));
        assertEquals("b@x.com", t.primary());
        assertEquals(List.of(), t.of("a@x.com"));
        t.primaryIfNone("a@x.com");
        assertEquals("b@x.com", t.primary(), "primaryIfNone never steals it");
    }
}
