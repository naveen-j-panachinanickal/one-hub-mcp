package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartBody;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AttachmentsTest {

    private static MessagePart file(String partId, String name, String mime, int size) {
        return new MessagePart().setPartId(partId).setFilename(name).setMimeType(mime)
                .setBody(new MessagePartBody().setSize(size).setAttachmentId("att-" + partId));
    }

    private final MessagePart payload = new MessagePart().setPartId("").setMimeType("multipart/mixed").setFilename("")
            .setParts(List.of(
                    MailTextTest.textPart("text/plain", "see attached"),
                    file("1", "Invoice.PDF", "application/octet-stream", 2048),
                    file("2", "photo.jpg", "image/jpeg", 10)));

    @Test
    void listsAttachmentsWithPartIdsAndGuessedTypes() {
        List<Attachments.Info> all = Attachments.list(payload);
        assertEquals(2, all.size());
        assertEquals("Invoice.PDF (part 1, application/pdf, 2 KB)", all.get(0).describe());
    }

    @Test
    void findsByPartIdOrNameIgnoringCase() {
        assertEquals("2", Attachments.find(payload, "2").getPartId());
        assertEquals("1", Attachments.find(payload, "invoice.pdf").getPartId());
        var e = assertThrows(IllegalArgumentException.class, () -> Attachments.find(payload, "x.doc"));
        assertTrue(e.getMessage().contains("photo.jpg"), e.getMessage());
    }

    @Test
    void readerShowsTextAndImagesAndExplainsTheRest() {
        assertInstanceOf(AttachmentReader.Text.class, AttachmentReader.read(
                new AttachmentReader.File("a.csv", "text/csv", "x,y".getBytes(StandardCharsets.UTF_8))));
        assertInstanceOf(AttachmentReader.Image.class, AttachmentReader.read(
                new AttachmentReader.File("p.png", "image/png", new byte[10])));
        assertInstanceOf(AttachmentReader.Unreadable.class, AttachmentReader.read(
                new AttachmentReader.File("big.png", "image/png", new byte[AttachmentReader.MAX_IMAGE_BYTES + 1])));
        assertInstanceOf(AttachmentReader.Unreadable.class, AttachmentReader.read(
                new AttachmentReader.File("a.zip", "application/zip", new byte[3])));
    }

    @Test
    void serviceDownloadsAttachmentFromTheRightAccount() throws Exception {
        String msg = """
                {"id":"m1","threadId":"t1","payload":{"partId":"","mimeType":"multipart/mixed","filename":"","parts":[
                  {"partId":"1","filename":"notes.txt","mimeType":"text/plain","body":{"size":5,"attachmentId":"A1"}}]}}""";
        FakeGmail mail = new FakeGmail()
                .on("/attachments/A1", "{\"size\":5,\"data\":\"aGVsbG8\"}")
                .on("/messages/m1", msg);
        GmailService service = new GmailService(FakeGmail.accounts(Map.of(new Account("work", "w@example.com", List.of("work")), mail)));

        var f = service.attachment("m1", "notes.txt", null);

        assertEquals("hello", new String(f.value().data(), StandardCharsets.UTF_8));
        assertEquals("text/plain", f.value().mimeType());
    }

    @Test
    void readsTextOutOfPdfs() throws Exception {
        byte[] pdf;
        try (var doc = new org.apache.pdfbox.pdmodel.PDDocument(); var out = new java.io.ByteArrayOutputStream()) {
            var page = new org.apache.pdfbox.pdmodel.PDPage();
            doc.addPage(page);
            try (var cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                        org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("Total due: 42 INR");
                cs.endText();
            }
            doc.save(out);
            pdf = out.toByteArray();
        }
        var content = AttachmentReader.read(new AttachmentReader.File("bill.pdf", "application/pdf", pdf));
        var text = assertInstanceOf(AttachmentReader.Text.class, content);
        assertTrue(text.text().contains("Total due: 42 INR"), text.text());
        assertTrue(text.text().startsWith("[PDF, 1 page(s)]"));
        assertInstanceOf(AttachmentReader.Unreadable.class, AttachmentReader.read(
                new AttachmentReader.File("bad.pdf", "application/pdf", "not a pdf".getBytes(StandardCharsets.UTF_8))));
    }
}
