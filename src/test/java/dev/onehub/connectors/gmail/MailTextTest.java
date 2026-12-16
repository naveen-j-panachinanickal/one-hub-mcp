package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class MailTextTest {

    private static String decode(String raw) {
        return new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
    }

    @Test
    void subjectCannotInjectExtraHeaders() throws Exception {
        String mime = decode(MailText.buildRaw(new MailText.Outgoing(
                List.of("a@example.com"), null, null, "Hi\r\nBcc: evil@example.com", "body", null, null)));
        assertFalse(mime.lines().anyMatch(l -> l.startsWith("Bcc:")), mime);
        assertTrue(mime.contains("To: a@example.com"));
    }

    @Test
    void unicodeSubjectAndBodySurvive() throws Exception {
        String mime = decode(MailText.buildRaw(new MailText.Outgoing(
                List.of("a@example.com"), List.of("c@example.com"), null, "Namaste 🙏", "नमस्ते", "<x@y>", "<x@y>")));
        assertTrue(mime.contains("Subject: =?UTF-8?"), mime);
        assertTrue(mime.contains("In-Reply-To: <x@y>"));
        assertTrue(mime.contains("Cc: c@example.com"));
    }

    @Test
    void rejectsMalformedAddress() {
        assertThrows(Exception.class, () -> MailText.buildRaw(new MailText.Outgoing(
                List.of("not an email"), null, null, "s", "b", null, null)));
    }

    @Test
    void htmlBecomesText() {
        assertEquals("Hi Rio", MailText.htmlToText("<p>Hi&nbsp;<b>Rio</b></p><style>p{}</style>"));
    }
}
