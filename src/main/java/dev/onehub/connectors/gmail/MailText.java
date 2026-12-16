package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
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

    public static List<String> attachments(MessagePart payload) {
        List<String> out = new ArrayList<>();
        walkAttachments(payload, out);
        return out;
    }

    private static void walkAttachments(MessagePart p, List<String> out) {
        if (p == null) return;
        if (p.getFilename() != null && !p.getFilename().isEmpty()) {
            int size = p.getBody() != null && p.getBody().getSize() != null ? p.getBody().getSize() : 0;
            out.add("%s (%s, %d bytes)".formatted(p.getFilename(), p.getMimeType(), size));
        }
        if (p.getParts() != null) p.getParts().forEach(c -> walkAttachments(c, out));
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
                           String html, String inReplyTo, String references) {}

    /** Builds the base64url RFC 822 message the Gmail API expects in {@code raw}. */
    public static String buildRaw(Outgoing e) throws Exception {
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
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    private static void setContent(MimeMessage msg, Outgoing e) throws Exception {
        String text = e.body() == null ? "" : e.body();
        if (e.html() == null || e.html().isBlank()) {
            msg.setText(text, "UTF-8");
            return;
        }
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText(text.isBlank() ? htmlToText(e.html()) : text, "UTF-8");
        MimeBodyPart html = new MimeBodyPart();
        html.setText(e.html(), "UTF-8", "html");
        msg.setContent(new MimeMultipart("alternative", plain, html));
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
