package dev.onehub.connectors.gmail;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.connectors.gmail.GmailService.Draftable;
import dev.onehub.connectors.gmail.GmailService.EmailAttachment;
import dev.onehub.connectors.gmail.GmailService.NewFile;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GmailServiceSendTest {

    private final Account work = new Account("work", "work@example.com", List.of("work"));
    private final Account personal = new Account("personal", "me@example.com", List.of("personal"));

    @Test
    void forwardsAFileFromAnotherAccountAndAddsANewOne() throws Exception {
        FakeGmail workMail = new FakeGmail().on("POST", "{\"id\":\"s1\",\"threadId\":\"t9\"}");
        FakeGmail personalMail = new FakeGmail()
                .on("/attachments/", "{\"data\":\"" + b64url("PDFDATA") + "\"}")
                .on("/messages/p1", """
                        {"id":"p1","threadId":"t1","payload":{"partId":"","mimeType":"multipart/mixed","filename":"",
                         "parts":[{"partId":"1","filename":"bill.pdf","mimeType":"application/pdf",
                                   "body":{"size":7,"attachmentId":"X"}}]}}""");
        Map<Account, FakeGmail> fakes = new LinkedHashMap<>();
        fakes.put(work, workMail);
        fakes.put(personal, personalMail);
        GmailService service = new GmailService(FakeGmail.accounts(fakes));

        var sent = service.send(new Draftable(List.of("boss@example.com"), "Bill", "Attached", null, null, null,
                null, "work",
                List.of(new EmailAttachment("p1", "bill.pdf", null)),
                List.of(new NewFile("notes.txt", "hello", null, null))));

        assertEquals("work", sent.account().key());
        assertTrue(personalMail.calls.stream().noneMatch(c -> c.startsWith("POST")), "nothing sent from personal");
        String mime = sentMime(workMail);
        assertTrue(mime.contains("filename=bill.pdf"), mime);
        assertTrue(mime.contains("PDFDATA"), mime);
        assertTrue(mime.contains("filename=notes.txt") && mime.contains("hello"), mime);
    }

    @Test
    void largeEmailsGoThroughTheUploadEndpointInOneRequest() throws Exception {
        FakeGmail workMail = new FakeGmail().on("POST", "{\"id\":\"d1\",\"message\":{\"id\":\"m1\"}}");
        GmailService service = new GmailService(FakeGmail.accounts(Map.of(work, workMail)));
        byte[] big = new byte[GmailService.MAX_INLINE_BYTES];
        new java.util.Random(1).nextBytes(big);

        var draft = service.createDraft(new Draftable(List.of("a@example.com"), "Big", "see file", null, null, null,
                null, null, null, List.of(new NewFile("big.bin", null, Base64.getEncoder().encodeToString(big), null))));

        assertEquals("d1", draft.value().getId());
        assertEquals(1, workMail.calls.size(), workMail.calls.toString());
        assertTrue(workMail.calls.get(0).contains("/upload/") && workMail.calls.get(0).contains("uploadType=multipart"),
                workMail.calls.toString());
    }

    @Test
    void newFilesNeedExactlyOneKindOfContent() {
        assertThrows(IllegalArgumentException.class, () -> GmailService.newFile(new NewFile("a.txt", null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> GmailService.newFile(new NewFile("a.txt", "x", "eA==", null)));
        assertThrows(IllegalArgumentException.class, () -> GmailService.newFile(new NewFile("a.bin", null, "@@@", null)));
        assertThrows(IllegalArgumentException.class, () -> GmailService.newFile(new NewFile(" ", "x", null, null)));
        var csv = GmailService.newFile(new NewFile("t.csv", "a,b", null, null));
        assertEquals("text/csv; charset=UTF-8", csv.mimeType());
        assertArrayEquals(new byte[] {1, 2}, GmailService.newFile(new NewFile("x.bin", null, "AQI=", null)).data());
    }

    @Test
    void refusesBodilessEmail() {
        GmailService service = new GmailService(FakeGmail.accounts(Map.of(work, new FakeGmail())));
        assertThrows(IllegalArgumentException.class, () -> service.createDraft(new Draftable(
                List.of("a@example.com"), "s", " ", null, null, null, null, null, null, null)));
    }

    private static String b64url(String s) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String sentMime(FakeGmail mail) {
        for (int i = 0; i < mail.calls.size(); i++) {
            if (mail.calls.get(i).contains("/messages/send")) {
                String raw = JsonParser.parseString(mail.bodies.get(i)).getAsJsonObject().get("raw").getAsString();
                return new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("no send call: " + mail.calls);
    }
}
