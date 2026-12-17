package dev.onehub.web;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.onehub.HubProperties;
import org.junit.jupiter.api.Test;

class WebSessionsTest {

    private final WebSessions sessions = new WebSessions(
            new HubProperties(null, "rio@gmail.com", null, null, "https://hub.example", "https://web.example", null));

    @Test
    void ticketGivesASecureSessionCookieOnce() {
        String ticket = sessions.ticket("rio@gmail.com");
        String cookie = sessions.claim(ticket);
        assertNotNull(cookie);
        assertTrue(cookie.startsWith(WebSessions.COOKIE + "="));
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("Secure") && cookie.contains("SameSite=Lax"));
        assertNull(sessions.claim(ticket), "a ticket works only once");
    }

    @Test
    void unknownTicketGivesNothing() {
        assertNull(sessions.claim("made-up"));
        assertNull(sessions.claim(null));
    }

    @Test
    void removingSomeoneVoidsTheirTickets() {
        String ticket = sessions.ticket("friend@gmail.com");
        sessions.userRemoved("friend@gmail.com");
        assertNull(sessions.claim(ticket));
    }
}
