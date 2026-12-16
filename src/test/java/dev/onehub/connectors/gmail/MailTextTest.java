package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartBody;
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
                List.of("a@example.com"), null, null, "Hi\r\nBcc: evil@example.com", "body", null, null, null)));
        assertFalse(mime.lines().anyMatch(l -> l.startsWith("Bcc:")), mime);
        assertTrue(mime.contains("To: a@example.com"));
    }

    @Test
    void unicodeSubjectAndBodySurvive() throws Exception {
        String mime = decode(MailText.buildRaw(new MailText.Outgoing(
                List.of("a@example.com"), List.of("c@example.com"), null, "Namaste 🙏", "नमस्ते", null, "<x@y>", "<x@y>")));
        assertTrue(mime.contains("Subject: =?UTF-8?"), mime);
        assertTrue(mime.contains("In-Reply-To: <x@y>"));
        assertTrue(mime.contains("Cc: c@example.com"));
    }

    @Test
    void rejectsMalformedAddress() {
        assertThrows(Exception.class, () -> MailText.buildRaw(new MailText.Outgoing(
                List.of("not an email"), null, null, "s", "b", null, null, null)));
    }

    @Test
    void htmlBecomesText() {
        assertEquals("Hi Rio", MailText.htmlToText("<p>Hi&nbsp;<b>Rio</b></p><style>p{}</style>"));
    }

    @Test
    void htmlEmailCarriesBothHtmlAndTextVersions() throws Exception {
        String mime = decode(MailText.buildRaw(new MailText.Outgoing(
                List.of("a@example.com"), null, null, "Report", "", "<p>Total: <b>42</b></p>", null, null)));
        assertTrue(mime.contains("multipart/alternative"), mime);
        assertTrue(mime.contains("text/html"), mime);
        assertTrue(mime.contains("<b>42</b>"), mime);
        assertTrue(mime.contains("Total: 42"), "plain-text fallback made from the HTML: " + mime);
    }

    @Test
    void plainEmailStaysSinglePart() throws Exception {
        String mime = decode(MailText.buildRaw(new MailText.Outgoing(
                List.of("a@example.com"), null, null, "s", "just text", null, null, null)));
        assertFalse(mime.contains("multipart"), mime);
    }

    @Test
    void readsTheHtmlPartOfAnAlternativeEmail() {
        MessagePart payload = new MessagePart().setMimeType("multipart/alternative").setParts(List.of(
                textPart("text/plain", "Hi"), textPart("text/html", "<p>Hi</p>")));
        assertEquals("<p>Hi</p>", MailText.htmlBody(payload));
        assertEquals("Hi", MailText.body(payload).strip());
        assertEquals("", MailText.htmlBody(textPart("text/plain", "only text")));
    }

    @Test
    void bodyFormatParsing() {
        assertEquals(BodyFormat.TEXT, BodyFormat.parse(null));
        assertEquals(BodyFormat.HTML, BodyFormat.parse(" HTML "));
        assertThrows(IllegalArgumentException.class, () -> BodyFormat.parse("pdf"));
    }

    static MessagePart textPart(String mime, String text) {
        return new MessagePart().setMimeType(mime).setFilename("")
                .setBody(new MessagePartBody().encodeData(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void attachmentsGoInAMixedMessageAfterTheBody() throws Exception {
        var file = new MailText.OutgoingFile("../report.csv", "text/csv", "a,b\n1,2".getBytes(StandardCharsets.UTF_8));
        String mime = decode(MailText.buildRaw(new MailText.Outgoing(List.of("a@example.com"), null, null,
                "Report", "See attached", "<p>See attached</p>", null, null, List.of(file))));
        assertTrue(mime.contains("multipart/mixed"), mime);
        assertTrue(mime.contains("multipart/alternative"), "HTML body kept inside the mixed message");
        assertTrue(mime.contains("filename=_report.csv"), mime);
        assertTrue(mime.contains("Content-Disposition: attachment"), mime);
        assertTrue(mime.indexOf("See attached") < mime.indexOf("a,b"), "body first, then the file");
    }

    @Test
    void fileNamesCannotCarryPathsOrHeaders() {
        assertEquals("_.._etc_passwd", MailText.safeFileName("../../etc/passwd"));
        assertEquals("a b.txt", MailText.safeFileName("a\r\nb.txt"));
        assertEquals("attachment", MailText.safeFileName(".."));
    }
}
