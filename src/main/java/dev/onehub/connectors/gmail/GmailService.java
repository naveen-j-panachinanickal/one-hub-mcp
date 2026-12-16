package dev.onehub.connectors.gmail;

import com.google.api.client.http.ByteArrayContent;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Draft;
import com.google.api.services.gmail.model.Label;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.ModifyMessageRequest;
import com.google.api.services.gmail.model.Profile;
import com.google.api.services.gmail.model.Thread;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.connectors.gmail.GmailAccounts.Located;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.ai.mcp.annotation.McpToolParam;

/**
 * Everything the Gmail tools do, as plain Java. The {@code @McpTool} classes only
 * translate between Claude's parameters and this service, then format the answer.
 * Keeping the logic here means it can be tested and reused (e.g. by future
 * cross-app tools) without going through MCP. There is one per hub user, made
 * by {@link GmailUsers}.
 */
public class GmailService {

    static final List<String> SUMMARY_HEADERS = List.of("From", "To", "Subject", "Date");

    private final GmailAccounts accounts;

    public GmailService(GmailAccounts accounts) {
        this.accounts = accounts;
    }

    /** One page of search results from one account. */
    public record SearchPage(Account account, List<Message> messages, String nextPageToken) {}

    /** Outgoing email as Claude describes it, before an account is chosen. */
    public record Draftable(List<String> to, String subject, String body, String html, List<String> cc,
                            List<String> bcc, String replyToMessageId, String account,
                            List<EmailAttachment> attachFromEmails, List<NewFile> attachFiles) {}

    /** An attachment already in a linked mailbox, to attach again (from any linked account). */
    public record EmailAttachment(
            @McpToolParam(description = "Id of the message that has the file", required = true) String messageId,
            @McpToolParam(description = "The file's name (e.g. invoice.pdf) or part id, as gmail_read_message lists it", required = true)
            String attachment,
            @McpToolParam(description = "Account holding that message (name or email). Found automatically if left out", required = false)
            String account) {}

    /** A new file made by Claude: give text for text files, or base64 for anything else. */
    public record NewFile(
            @McpToolParam(description = "File name with extension, e.g. summary.csv", required = true) String filename,
            @McpToolParam(description = "Plain text content (for txt, csv, md, html, json...). Use this or base64", required = false)
            String text,
            @McpToolParam(description = "Base64-encoded content for binary files. Use this or text", required = false) String base64,
            @McpToolParam(description = "MIME type, e.g. text/csv. Guessed from the file name if left out", required = false)
            String mimeType) {}

    /** Gmail's limit for a whole email. */
    static final long MAX_EMAIL_BYTES = 25L * 1024 * 1024;
    /** Above this, the email goes through Gmail's upload endpoint instead of the JSON body. */
    static final int MAX_INLINE_BYTES = 4 * 1024 * 1024;

    public List<Account> accounts() {
        return accounts.all();
    }

    GmailAccounts accountsOfUser() {
        return accounts;
    }

    public List<Located<Profile>> profiles(String account) throws Exception {
        List<Located<Profile>> out = new ArrayList<>();
        for (Account a : accounts.many(account)) {
            out.add(new Located<>(a, accounts.gmail(a).users().getProfile("me").execute()));
        }
        return out;
    }

    /** Searches one account, or every account when none is named. */
    public List<SearchPage> search(String query, long maxPerAccount, String account, String pageToken) throws Exception {
        List<Account> targets = accounts.many(account);
        List<SearchPage> pages = new ArrayList<>();
        for (Account a : targets) {
            Gmail g = accounts.gmail(a);
            ListMessagesResponse list = g.users().messages().list("me")
                    .setQ(query).setMaxResults(maxPerAccount)
                    .setPageToken(targets.size() == 1 ? pageToken : null).execute();
            List<Message> found = new ArrayList<>();
            if (list.getMessages() != null) {
                for (Message ref : list.getMessages()) {
                    found.add(g.users().messages().get("me", ref.getId())
                            .setFormat("metadata").setMetadataHeaders(SUMMARY_HEADERS).execute());
                }
            }
            pages.add(new SearchPage(a, found, list.getNextPageToken()));
        }
        return pages;
    }

    public Located<Message> message(String messageId, String account) throws Exception {
        return accounts.locate(account, g -> g.users().messages().get("me", messageId).setFormat("full").execute());
    }

    /** Downloads one attachment, chosen by file name or part id. */
    public Located<AttachmentReader.File> attachment(String messageId, String which, String account) throws Exception {
        Located<Message> m = message(messageId, account);
        MessagePart part = Attachments.find(m.value().getPayload(), which);
        byte[] data = part.getBody().getData() != null ? part.getBody().decodeData()
                : accounts.gmail(m.account()).users().messages().attachments()
                        .get("me", messageId, part.getBody().getAttachmentId()).execute().decodeData();
        return new Located<>(m.account(), new AttachmentReader.File(part.getFilename(),
                Attachments.mimeType(part.getMimeType(), part.getFilename()), data));
    }

    public Located<Thread> thread(String threadId, String account) throws Exception {
        return accounts.locate(account, g -> g.users().threads().get("me", threadId).setFormat("full").execute());
    }

    public List<Located<List<Label>>> labels(String account) throws Exception {
        List<Located<List<Label>>> out = new ArrayList<>();
        for (Account a : accounts.many(account)) {
            List<Label> labels = accounts.gmail(a).users().labels().list("me").execute().getLabels();
            out.add(new Located<>(a, labels == null ? List.of() : labels));
        }
        return out;
    }

    public Located<Message> modifyLabels(String messageId, List<String> add, List<String> remove, String account)
            throws Exception {
        ModifyMessageRequest req = new ModifyMessageRequest()
                .setAddLabelIds(add == null ? List.of() : add)
                .setRemoveLabelIds(remove == null ? List.of() : remove);
        return accounts.locate(account, g -> g.users().messages().modify("me", messageId, req).execute());
    }

    /**
     * Moves a message to Trash. Gmail empties Trash after 30 days; until then
     * {@link #untrashMessage} brings it back. Returns the message's headers so the
     * answer can say what was trashed. There is deliberately no permanent delete.
     */
    public Located<Message> trashMessage(String messageId, String account) throws Exception {
        Located<Message> m = metadata(messageId, account);
        accounts.gmail(m.account()).users().messages().trash("me", messageId).execute();
        return m;
    }

    public Located<Message> untrashMessage(String messageId, String account) throws Exception {
        Located<Message> m = metadata(messageId, account);
        accounts.gmail(m.account()).users().messages().untrash("me", messageId).execute();
        return m;
    }

    /** Trashes every message in a thread. Returns the thread's first message, for its subject. */
    public Located<Message> trashThread(String threadId, String account) throws Exception {
        Located<Message> first = firstOfThread(threadId, account);
        accounts.gmail(first.account()).users().threads().trash("me", threadId).execute();
        return first;
    }

    public Located<Message> untrashThread(String threadId, String account) throws Exception {
        Located<Message> first = firstOfThread(threadId, account);
        accounts.gmail(first.account()).users().threads().untrash("me", threadId).execute();
        return first;
    }

    private Located<Message> metadata(String messageId, String account) throws Exception {
        return accounts.locate(account, g -> g.users().messages().get("me", messageId)
                .setFormat("metadata").setMetadataHeaders(SUMMARY_HEADERS).execute());
    }

    private Located<Message> firstOfThread(String threadId, String account) throws Exception {
        Located<Thread> t = accounts.locate(account, g -> g.users().threads().get("me", threadId)
                .setFormat("metadata").setMetadataHeaders(SUMMARY_HEADERS).execute());
        List<Message> msgs = t.value().getMessages();
        if (msgs == null || msgs.isEmpty()) throw new IllegalArgumentException("Thread " + threadId + " has no messages.");
        return new Located<>(t.account(), msgs.get(0));
    }

    public Located<Draft> createDraft(Draftable email) throws Exception {
        Composed c = compose(email);
        Gmail.Users.Drafts drafts = accounts.gmail(c.from()).users().drafts();
        Draft d = c.small()
                ? drafts.create("me", new Draft().setMessage(c.rawMessage())).execute()
                : directUpload(drafts.create("me", new Draft().setMessage(c.uploadMetadata()), c.upload())).execute();
        return new Located<>(c.from(), d);
    }

    public Located<Message> send(Draftable email) throws Exception {
        Composed c = compose(email);
        Gmail.Users.Messages messages = accounts.gmail(c.from()).users().messages();
        Message sent = c.small()
                ? messages.send("me", c.rawMessage()).execute()
                : directUpload(messages.send("me", c.uploadMetadata(), c.upload())).execute();
        return new Located<>(c.from(), sent);
    }

    /** One request carrying both metadata and the email, instead of a multi-step resumable upload. */
    private static <T extends com.google.api.client.googleapis.services.AbstractGoogleClientRequest<?>> T directUpload(T req) {
        req.getMediaHttpUploader().setDirectUploadEnabled(true);
        return req;
    }

    /** A ready-to-send email: who sends it, which thread it joins, and its MIME bytes. */
    private record Composed(Account from, String threadId, byte[] mime) {
        boolean small() {
            return mime.length <= MAX_INLINE_BYTES;
        }

        Message rawMessage() {
            return new Message().setThreadId(threadId)
                    .setRaw(Base64.getUrlEncoder().withoutPadding().encodeToString(mime));
        }

        Message uploadMetadata() {
            return new Message().setThreadId(threadId);
        }

        ByteArrayContent upload() {
            return new ByteArrayContent("message/rfc822", mime);
        }
    }

    /** Picks the sending account (the replied-to message's account for replies) and builds the MIME message. */
    private Composed compose(Draftable e) throws Exception {
        if (e.to() == null || e.to().isEmpty()) throw new IllegalArgumentException("At least one recipient is required.");
        if (isBlank(e.body()) && isBlank(e.html())) throw new IllegalArgumentException("Give a body, an html body, or both.");
        Account from;
        String threadId = null, inReplyTo = null, references = null;
        if (e.replyToMessageId() != null && !e.replyToMessageId().isBlank()) {
            Located<Message> orig = accounts.locate(e.account(), g -> g.users().messages().get("me", e.replyToMessageId())
                    .setFormat("metadata").setMetadataHeaders(List.of("Message-ID", "References")).execute());
            from = orig.account();
            threadId = orig.value().getThreadId();
            inReplyTo = MailText.header(orig.value(), "Message-ID");
            references = Stream.of(MailText.header(orig.value(), "References"), inReplyTo)
                    .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(" "));
        } else {
            from = accounts.one(e.account());
        }
        byte[] mime = MailText.buildMime(new MailText.Outgoing(
                e.to(), e.cc(), e.bcc(), e.subject(), e.body(), e.html(), inReplyTo, references, files(e)));
        if (mime.length > MAX_EMAIL_BYTES) {
            throw new IllegalArgumentException("The email would be " + Attachments.humanSize(mime.length)
                    + ", over Gmail's 25 MB limit. Attach fewer or smaller files.");
        }
        return new Composed(from, threadId, mime);
    }

    /** Collects the files to attach: from linked mailboxes (any account) and new files from Claude. */
    private List<MailText.OutgoingFile> files(Draftable e) throws Exception {
        List<MailText.OutgoingFile> out = new ArrayList<>();
        if (e.attachFromEmails() != null) {
            for (EmailAttachment ref : e.attachFromEmails()) {
                AttachmentReader.File f = attachment(ref.messageId(), ref.attachment(), ref.account()).value();
                out.add(new MailText.OutgoingFile(f.filename(), f.mimeType(), f.data()));
            }
        }
        if (e.attachFiles() != null) {
            for (NewFile f : e.attachFiles()) out.add(newFile(f));
        }
        return out;
    }

    /** Accepts standard or URL-safe base64, with or without line breaks; rejects anything else. */
    private static byte[] decodeBase64(String s) {
        String clean = s.replaceAll("\\s+", "").replace('-', '+').replace('_', '/');
        return Base64.getDecoder().decode(clean);
    }

    static MailText.OutgoingFile newFile(NewFile f) {
        if (isBlank(f.filename())) throw new IllegalArgumentException("Every new file needs a filename.");
        boolean hasText = f.text() != null, hasBase64 = !isBlank(f.base64());
        if (hasText == hasBase64) {
            throw new IllegalArgumentException("File " + f.filename() + ": give either text or base64, not both or neither.");
        }
        byte[] data;
        try {
            data = hasText ? f.text().getBytes(StandardCharsets.UTF_8) : decodeBase64(f.base64());
        } catch (IllegalArgumentException bad) {
            throw new IllegalArgumentException("File " + f.filename() + ": base64 content is not valid base64.");
        }
        String mime = isBlank(f.mimeType()) ? Attachments.mimeType(null, f.filename()) : f.mimeType().trim();
        if (hasText && mime.startsWith("text/") && !mime.contains("charset")) mime += "; charset=UTF-8";
        return new MailText.OutgoingFile(f.filename(), mime, data);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
