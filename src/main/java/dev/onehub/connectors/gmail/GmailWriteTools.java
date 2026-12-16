package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Draft;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.ModifyMessageRequest;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Tools that change things. Left out when onehub.gmail.read-only=true. */
@Component
@ConditionalOnProperty(name = "onehub.gmail.read-only", havingValue = "false", matchIfMissing = true)
public class GmailWriteTools {

    private final GmailAuth auth;

    public GmailWriteTools(GmailConnector connector) {
        this.auth = connector.auth();
    }

    private Gmail gmail() {
        return auth.gmail();
    }

    @McpTool(name = "gmail_modify_labels", title = "Change labels",
            description = "Add or remove labels on a message. Archive = remove INBOX. Mark read = remove UNREAD. "
                    + "Star = add STARRED. Use label ids from gmail_list_labels.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String modifyLabels(
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = "Label ids to add", required = false) List<String> addLabelIds,
            @McpToolParam(description = "Label ids to remove", required = false) List<String> removeLabelIds) {
        try {
            Message m = gmail().users().messages().modify("me", messageId, new ModifyMessageRequest()
                    .setAddLabelIds(addLabelIds == null ? List.of() : addLabelIds)
                    .setRemoveLabelIds(removeLabelIds == null ? List.of() : removeLabelIds)).execute();
            return "Updated %s. Labels now: %s".formatted(messageId, String.join(", ", m.getLabelIds()));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_create_draft", title = "Create draft",
            description = "Save an email as a draft in Gmail without sending it. Prefer this when unsure.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String createDraft(
            @McpToolParam(description = "Recipient email addresses") List<String> to,
            @McpToolParam(description = "Subject line") String subject,
            @McpToolParam(description = "Plain text body") String body,
            @McpToolParam(description = "Cc addresses", required = false) List<String> cc,
            @McpToolParam(description = "Bcc addresses", required = false) List<String> bcc,
            @McpToolParam(description = "Gmail message id to reply to; keeps the reply in the same thread",
                    required = false) String replyToMessageId) {
        try {
            Draft d = gmail().users().drafts()
                    .create("me", new Draft().setMessage(compose(to, subject, body, cc, bcc, replyToMessageId)))
                    .execute();
            return "Draft saved (draft id: %s, message id: %s). It has not been sent."
                    .formatted(d.getId(), d.getMessage().getId());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_send_message", title = "Send email",
            description = "Send an email now from the linked account. This cannot be undone: always show the user "
                    + "the recipients, subject and body and get an explicit yes first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = true))
    public String sendMessage(
            @McpToolParam(description = "Recipient email addresses") List<String> to,
            @McpToolParam(description = "Subject line") String subject,
            @McpToolParam(description = "Plain text body") String body,
            @McpToolParam(description = "Cc addresses", required = false) List<String> cc,
            @McpToolParam(description = "Bcc addresses", required = false) List<String> bcc,
            @McpToolParam(description = "Gmail message id to reply to; keeps the reply in the same thread",
                    required = false) String replyToMessageId) {
        try {
            Message sent = gmail().users().messages()
                    .send("me", compose(to, subject, body, cc, bcc, replyToMessageId)).execute();
            return "Sent. Message id: %s, thread: %s.".formatted(sent.getId(), sent.getThreadId());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    private Message compose(List<String> to, String subject, String body, List<String> cc, List<String> bcc,
                            String replyToMessageId) throws Exception {
        if (to == null || to.isEmpty()) throw new IllegalArgumentException("At least one recipient is required.");
        String threadId = null, inReplyTo = null, references = null;
        if (replyToMessageId != null && !replyToMessageId.isBlank()) {
            Message orig = gmail().users().messages().get("me", replyToMessageId)
                    .setFormat("metadata").setMetadataHeaders(List.of("Message-ID", "References")).execute();
            threadId = orig.getThreadId();
            inReplyTo = MailText.header(orig, "Message-ID");
            references = Stream.of(MailText.header(orig, "References"), inReplyTo)
                    .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(" "));
        }
        String raw = MailText.buildRaw(new MailText.Outgoing(to, cc, bcc, subject, body, inReplyTo, references));
        return new Message().setRaw(raw).setThreadId(threadId);
    }
}
