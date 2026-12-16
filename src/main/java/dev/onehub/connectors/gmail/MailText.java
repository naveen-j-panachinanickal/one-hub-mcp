package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import jakarta.activation.DataHandler;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;

/** Turns Gmail API messages into readable text, and builds outgoing emails. */
public final class MailText {
    private MailText() {}

    static final int MAX_BODY_CHARS = 20_000;

    public static String header(Message m, String name) {
        if (m.getPayload() == null || m.getPayload().getHeaders() == null) return "";
        for (MessagePartHeader h : m.getPayload().getHeaders()) {
            if (h.getName() != null && h.getName().equalsIgnoreCase(name)) return h.getValue();
        }
        return "";
    }

    /** Best readable body: text/plain first, otherwise text/html converted to plain text. */
    public static String body(MessagePart payload) {
        if (payload == null) return "";
        StringBuilder plain = new StringBuilder();
        StringBuilder html = new StringBuilder();
        collect(payload, plain, html);
        return truncate(!plain.isEmpty() ? plain.toString() : htmlToText(html.toString()));
    }

    /** The HTML body as sent, or empty when the email has no HTML part. */
    public static String htmlBody(MessagePart payload) {
        if (payload == null) return "";
        StringBuilder plain = new StringBuilder();
        StringBuilder html = new StringBuilder();
        collect(payload, plain, html);
        return truncate(html.toString().strip());
    }

    private static String truncate(String text) {
        return text.length() > MAX_BODY_CHARS ? text.substring(0, MAX_BODY_CHARS) + "\n\n[... body truncated ...]" : text;
    }

    private static void collect(MessagePart p, StringBuilder plain, StringBuilder html) {
        if (p.getFilename() != null && !p.getFilename().isEmpty()) return; // attachment
        if (p.getBody() != null && p.getBody().getData() != null) {
            String data = new String(p.getBody().decodeData(), StandardCharsets.UTF_8);
            if ("text/plain".equals(p.getMimeType())) plain.append(data).append('\n');
            else if ("text/html".equals(p.getMimeType())) html.append(data).append('\n');
        }
        if (p.getParts() != null) p.getParts().forEach(c -> collect(c, plain, html));
    }

    static String htmlToText(String html) {
        return html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", "")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|tr|li|h\\d)>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
                .replaceAll("[ \\t]+\n", "\n")
                .replaceAll("\n{3,}", "\n\n")
                .strip();
    }

    /**
     * Outgoing email. {@code html} is optional: when given, the email is sent as
     * multipart/alternative so HTML-capable apps show it and others show {@code body}
     * (or a text version of the HTML when {@code body} is blank).
     * inReplyTo/references keep a reply in the same conversation.
     */
    public record Outgoing(List<String> to, List<String> cc, List<String> bcc, String subject, String body,
                           String html, String inReplyTo, String references, List<OutgoingFile> files) {
        public Outgoing(List<String> to, List<String> cc, List<String> bcc, String subject, String body,
                        String html, String inReplyTo, String references) {
            this(to, cc, bcc, subject, body, html, inReplyTo, references, List.of());
        }
    }

    /** A file to attach to an outgoing email. */
    public record OutgoingFile(String filename, String mimeType, byte[] data) {}

    /** Builds the base64url RFC 822 message the Gmail API expects in {@code raw}. */
    public static String buildRaw(Outgoing e) throws Exception {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buildMime(e));
    }

    /** Builds the RFC 822 message as bytes (for Gmail's upload endpoint, used for large emails). */
    public static byte[] buildMime(Outgoing e) throws Exception {
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO, addresses(e.to()));
        if (e.cc() != null && !e.cc().isEmpty()) msg.setRecipients(jakarta.mail.Message.RecipientType.CC, addresses(e.cc()));
        if (e.bcc() != null && !e.bcc().isEmpty()) msg.setRecipients(jakarta.mail.Message.RecipientType.BCC, addresses(e.bcc()));
        msg.setSubject(oneLine(e.subject()), "UTF-8");
        setContent(msg, e);
        if (e.inReplyTo() != null && !e.inReplyTo().isBlank()) msg.setHeader("In-Reply-To", oneLine(e.inReplyTo()));
        if (e.references() != null && !e.references().isBlank()) msg.setHeader("References", oneLine(e.references()));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        msg.writeTo(out);
        return out.toByteArray();
    }

    /**
     * Plain text only: a single text part. With HTML: multipart/alternative.
     * With files: multipart/mixed holding the body first, then each file.
     */
    private static void setContent(MimeMessage msg, Outgoing e) throws Exception {
        boolean hasFiles = e.files() != null && !e.files().isEmpty();
        boolean hasHtml = e.html() != null && !e.html().isBlank();
        String text = e.body() == null ? "" : e.body();
        if (!hasFiles && !hasHtml) {
            msg.setText(text, "UTF-8");
            return;
        }
        if (!hasFiles) {
            msg.setContent(alternative(text, e.html()));
            return;
        }
        MimeBodyPart bodyPart = new MimeBodyPart();
        if (hasHtml) bodyPart.setContent(alternative(text, e.html()));
        else bodyPart.setText(text, "UTF-8");
        MimeMultipart mixed = new MimeMultipart("mixed", bodyPart);
        for (OutgoingFile f : e.files()) mixed.addBodyPart(filePart(f));
        msg.setContent(mixed);
    }

    private static MimeMultipart alternative(String text, String html) throws Exception {
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText(text.isBlank() ? htmlToText(html) : text, "UTF-8");
        MimeBodyPart htmlPart = new MimeBodyPart();
        htmlPart.setText(html, "UTF-8", "html");
        return new MimeMultipart("alternative", plain, htmlPart);
    }

    private static MimeBodyPart filePart(OutgoingFile f) throws Exception {
        MimeBodyPart part = new MimeBodyPart();
        part.setDataHandler(new DataHandler(new ByteArrayDataSource(f.data(), f.mimeType())));
        part.setFileName(safeFileName(f.filename()));
        part.setDisposition(Part.ATTACHMENT);
        return part;
    }

    /** No folders, no line breaks: just a file name. */
    static String safeFileName(String name) {
        String n = oneLine(name).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        while (n.startsWith(".")) n = n.substring(1);
        return n.isBlank() ? "attachment" : n;
    }

    private static InternetAddress[] addresses(List<String> list) throws Exception {
        InternetAddress[] out = new InternetAddress[list.size()];
        for (int i = 0; i < list.size(); i++) {
            out[i] = new InternetAddress(oneLine(list.get(i)), true); // strict: rejects malformed addresses
        }
        return out;
    }

    /** Blocks header injection: no CR/LF in header values. */
    static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("[\\r\\n]+", " ").strip();
    }
}
