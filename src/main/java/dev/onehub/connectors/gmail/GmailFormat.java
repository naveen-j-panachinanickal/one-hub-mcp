package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.Message;
import java.util.List;

/** Renders Gmail messages as the plain text Claude reads. */
final class GmailFormat {
    private GmailFormat() {}

    static String summary(Message m) {
        return "id: %s  thread: %s\nFrom: %s\nTo: %s\nDate: %s\nSubject: %s\nLabels: %s".formatted(
                m.getId(), m.getThreadId(), MailText.header(m, "From"), MailText.header(m, "To"),
                MailText.header(m, "Date"), MailText.header(m, "Subject"),
                m.getLabelIds() == null ? "" : String.join(", ", m.getLabelIds()));
    }

    static String full(Message m, BodyFormat format) {
        StringBuilder sb = new StringBuilder(summary(m));
        String cc = MailText.header(m, "Cc");
        if (!cc.isEmpty()) sb.append("\nCc: ").append(cc);
        List<Attachments.Info> atts = Attachments.list(m.getPayload());
        if (!atts.isEmpty()) {
            sb.append("\nAttachments (read one with gmail_get_attachment): ")
                    .append(String.join("; ", atts.stream().map(Attachments.Info::describe).toList()));
        }
        sb.append("\n\n");
        if (format == BodyFormat.HTML) {
            String html = MailText.htmlBody(m.getPayload());
            return sb.append(html.isEmpty() ? "(This email has no HTML part. Text body:)\n" + MailText.body(m.getPayload())
                    : html).toString();
        }
        return sb.append(MailText.body(m.getPayload())).toString();
    }
}
