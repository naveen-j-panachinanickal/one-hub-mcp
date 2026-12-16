package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import dev.onehub.connectors.gmail.GmailAccounts.Account;
import java.util.List;
import org.junit.jupiter.api.Test;

class GmailAccountsTest {

    private final List<Account> all = List.of(
            new Account("owner", "work@example.com"), new Account("personal", "me@example.com"));

    @Test
    void matchesByNameOrEmailIgnoringCase() {
        assertEquals("personal", GmailAccounts.match(all, "Personal").name());
        assertEquals("owner", GmailAccounts.match(all, "WORK@example.com").name());
    }

    @Test
    void unknownAccountListsTheLinkedOnes() {
        var e = assertThrows(IllegalArgumentException.class, () -> GmailAccounts.match(all, "school"));
        assertTrue(e.getMessage().contains("owner <work@example.com>"), e.getMessage());
    }

    @Test
    void accountNamesAreSafe() {
        assertEquals("work", GmailAuth.normalizeName(" Work "));
        assertThrows(IllegalArgumentException.class, () -> GmailAuth.normalizeName("../x"));
        assertThrows(IllegalArgumentException.class, () -> GmailAuth.normalizeName(""));
    }
}
