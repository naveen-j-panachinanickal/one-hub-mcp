package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.Draft;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.ModifyMessageRequest;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.connectors.gmail.GmailAccounts.Located;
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

    private static final String FROM_HELP = "Which linked Gmail account sends it: name (e.g. work) or email. "
            + "Required when several accounts are linked, unless replying (then the reply comes from the account "
            + "that received the message).";

    private final GmailAccounts accounts;

    public GmailWriteTools(GmailAccounts accounts) {
        this.accounts = accounts;
    }

    @McpTool(name = "gmail_modify_labels", title = "Change labels",
            description = "Add or remove labels on a message. Archive = remove INBOX. Mark read = remove UNREAD. "
                    + "Star = add STARRED. Use label ids from gmail_list_labels for the same account.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String modifyLabels(
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = "Label ids to add", required = false) List<String> addLabelIds,
            @McpToolParam(description = "Label ids to remove", required = false) List<String> removeLabelIds,
            @McpToolParam(description = GmailReadTools.ACCOUNT_HELP + " Found automatically if left out.",
                    required = false) String account) {
        try {
            ModifyMessageRequest req = new ModifyMessageRequest()
                    .setAddLabelIds(addLabelIds == null ? List.of() : addLabelIds)
                    .setRemoveLabelIds(removeLabelIds == null ? List.of() : removeLabelIds);
            Located<Message> m = accounts.locate(account, g -> g.users().messages().modify("me", messageId, req).execute());
            return "Updated %s in %s. Labels now: %s".formatted(messageId, m.account().label(),
                    String.join(", ", m.value().getLabelIds()));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_create_draft", title = "Create draft",
            description = "Save an email as a draft in one Gmail account without sending it. Prefer this when unsure.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String createDraft(
            @McpToolParam(description = "Recipient email addresses") List<String> to,
            @McpToolParam(description = "Subject line") String subject,
            @McpToolParam(description = "Plain text body") String body,
            @McpToolParam(description = "Cc addresses", required = false) List<String> cc,
            @McpToolParam(description = "Bcc addresses", required = false) List<String> bcc,
            @McpToolParam(description = "Gmail message id to reply to; keeps the reply in the same thread",
                    required = false) String replyToMessageId,
            @McpToolParam(description = FROM_HELP, required = false) String account) {
        try {
            Composed c = compose(to, subject, body, cc, bcc, replyToMessageId, account);
            Draft d = accounts.gmail(c.from()).users().drafts()
                    .create("me", new Draft().setMessage(c.message())).execute();
            return "Draft saved in %s (draft id: %s, message id: %s). It has not been sent."
                    .formatted(c.from().label(), d.getId(), d.getMessage().getId());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_send_message", title = "Send email",
            description = "Send an email now from one linked account. This cannot be undone: always show the user "
                    + "which account it sends from, the recipients, subject and body, and get an explicit yes first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = true))
    public String sendMessage(
            @McpToolParam(description = "Recipient email addresses") List<String> to,
            @McpToolParam(description = "Subject line") String subject,
            @McpToolParam(description = "Plain text body") String body,
            @McpToolParam(description = "Cc addresses", required = false) List<String> cc,
            @McpToolParam(description = "Bcc addresses", required = false) List<String> bcc,
            @McpToolParam(description = "Gmail message id to reply to; keeps the reply in the same thread",
                    required = false) String replyToMessageId,
            @McpToolParam(description = FROM_HELP, required = false) String account) {
        try {
            Composed c = compose(to, subject, body, cc, bcc, replyToMessageId, account);
            Message sent = accounts.gmail(c.from()).users().messages().send("me", c.message()).execute();
            return "Sent from %s. Message id: %s, thread: %s.".formatted(c.from().label(), sent.getId(), sent.getThreadId());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    private record Composed(Account from, Message message) {}

    private Composed compose(List<String> to, String subject, String body, List<String> cc, List<String> bcc,
                             String replyToMessageId, String account) throws Exception {
        if (to == null || to.isEmpty()) throw new IllegalArgumentException("At least one recipient is required.");
        Account from;
        String threadId = null, inReplyTo = null, references = null;
        if (replyToMessageId != null && !replyToMessageId.isBlank()) {
            Located<Message> orig = accounts.locate(account, g -> g.users().messages().get("me", replyToMessageId)
                    .setFormat("metadata").setMetadataHeaders(List.of("Message-ID", "References")).execute());
            from = orig.account();
            threadId = orig.value().getThreadId();
            inReplyTo = MailText.header(orig.value(), "Message-ID");
            references = Stream.of(MailText.header(orig.value(), "References"), inReplyTo)
                    .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(" "));
        } else {
            from = accounts.one(account);
        }
        String raw = MailText.buildRaw(new MailText.Outgoing(to, cc, bcc, subject, body, inReplyTo, references));
        return new Composed(from, new Message().setRaw(raw).setThreadId(threadId));
    }
}
