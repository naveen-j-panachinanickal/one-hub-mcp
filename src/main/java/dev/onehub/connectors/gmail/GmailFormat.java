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

    static String full(Message m) {
        StringBuilder sb = new StringBuilder(summary(m));
        String cc = MailText.header(m, "Cc");
        if (!cc.isEmpty()) sb.append("\nCc: ").append(cc);
        List<String> atts = MailText.attachments(m.getPayload());
        if (!atts.isEmpty()) sb.append("\nAttachments: ").append(String.join("; ", atts));
        return sb.append("\n\n").append(MailText.body(m.getPayload())).toString();
    }
}
