package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.Draft;
import com.google.api.services.gmail.model.Message;
import dev.onehub.connectors.gmail.GmailAccounts.Located;
import dev.onehub.connectors.gmail.GmailService.Draftable;
import dev.onehub.connectors.gmail.GmailService.EmailAttachment;
import dev.onehub.connectors.gmail.GmailService.NewFile;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.List;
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

    private static final String HTML_HELP = "Optional HTML body (e.g. <p>Hi</p><b>bold</b>, tables, links). "
            + "Sent alongside the plain text so every mail app can show it; if `body` is empty a text version "
            + "is made from the HTML.";

    private static final String ACCOUNT_FOUND_HELP = GmailReadTools.ACCOUNT_HELP + " Found automatically if left out.";
    private static final String RESTORE_NOTE = " It stays restorable from Trash for 30 days.";

    private static final String FROM_EMAILS_HELP = "Files already in a linked mailbox to attach, e.g. to pass an "
            + "invoice from one account to another. Each: messageId, attachment (file name or part id), optional account.";
    private static final String FILES_HELP = "New files to attach that you create, each with filename and either "
            + "text (for txt/csv/md/html...) or base64 (binary). The whole email must stay under 25 MB.";

    private final GmailUsers users;

    public GmailWriteTools(GmailUsers users) {
        this.users = users;
    }

    /** The signed-in caller's Gmail: each hub user only ever sees their own accounts. */
    private GmailService gmail(McpTransportContext ctx) {
        return users.service(ctx);
    }

    @McpTool(name = "gmail_modify_labels", title = "Change labels",
            description = "Add or remove labels on a message. Archive = remove INBOX. Mark read = remove UNREAD. "
                    + "Star = add STARRED. Use label ids from gmail_list_labels for the same account.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String modifyLabels(McpTransportContext ctx,
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = "Label ids to add", required = false) List<String> addLabelIds,
            @McpToolParam(description = "Label ids to remove", required = false) List<String> removeLabelIds,
            @McpToolParam(description = GmailReadTools.ACCOUNT_HELP + " Found automatically if left out.",
                    required = false) String account) {
        try {
            Located<Message> m = gmail(ctx).modifyLabels(messageId, addLabelIds, removeLabelIds, account);
            return "Updated message %s in %s. Labels now: %s".formatted(m.value().getId(), m.account().label(),
                    String.join(", ", m.value().getLabelIds()));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_create_draft", title = "Create draft",
            description = "Save an email as a draft in one Gmail account without sending it. Prefer this when unsure.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String createDraft(McpTransportContext ctx,
            @McpToolParam(description = "Recipient email addresses") List<String> to,
            @McpToolParam(description = "Subject line") String subject,
            @McpToolParam(description = "Plain text body. Optional when `html` is given.", required = false) String body,
            @McpToolParam(description = HTML_HELP, required = false) String html,
            @McpToolParam(description = "Cc addresses", required = false) List<String> cc,
            @McpToolParam(description = "Bcc addresses", required = false) List<String> bcc,
            @McpToolParam(description = "Gmail message id to reply to; keeps the reply in the same thread",
                    required = false) String replyToMessageId,
            @McpToolParam(description = FROM_HELP, required = false) String account,
            @McpToolParam(description = FROM_EMAILS_HELP, required = false) List<EmailAttachment> attachFromEmails,
            @McpToolParam(description = FILES_HELP, required = false) List<NewFile> attachFiles) {
        try {
            Located<Draft> d = gmail(ctx).createDraft(
                    new Draftable(to, subject, body, html, cc, bcc, replyToMessageId, account, attachFromEmails, attachFiles));
            return "Draft saved in %s (draft id: %s, message id: %s)%s. It has not been sent."
                    .formatted(d.account().label(), d.value().getId(), d.value().getMessage().getId(),
                            attachedNote(attachFromEmails, attachFiles));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_send_message", title = "Send email",
            description = "Send an email now from one linked account, optionally with HTML and attachments. This cannot be "
                    + "undone: always show the user which account it sends from, the recipients, subject, body and "
                    + "attachment names, and get an explicit yes first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = true))
    public String sendMessage(McpTransportContext ctx,
            @McpToolParam(description = "Recipient email addresses") List<String> to,
            @McpToolParam(description = "Subject line") String subject,
            @McpToolParam(description = "Plain text body. Optional when `html` is given.", required = false) String body,
            @McpToolParam(description = HTML_HELP, required = false) String html,
            @McpToolParam(description = "Cc addresses", required = false) List<String> cc,
            @McpToolParam(description = "Bcc addresses", required = false) List<String> bcc,
            @McpToolParam(description = "Gmail message id to reply to; keeps the reply in the same thread",
                    required = false) String replyToMessageId,
            @McpToolParam(description = FROM_HELP, required = false) String account,
            @McpToolParam(description = FROM_EMAILS_HELP, required = false) List<EmailAttachment> attachFromEmails,
            @McpToolParam(description = FILES_HELP, required = false) List<NewFile> attachFiles) {
        try {
            Located<Message> sent = gmail(ctx).send(new Draftable(to, subject, body, html, cc, bcc, replyToMessageId, account, attachFromEmails, attachFiles));
            return "Sent from %s%s. Message id: %s, thread: %s."
                    .formatted(sent.account().label(), attachedNote(attachFromEmails, attachFiles),
                            sent.value().getId(), sent.value().getThreadId());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_trash_message", title = "Move email to Trash",
            description = "Move one message to Trash in its account. It can be restored with gmail_untrash_message "
                    + "for 30 days, after which Gmail deletes it. This hub never deletes permanently. "
                    + "Tell the user which account and message first, and get a yes.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String trashMessage(McpTransportContext ctx,
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = ACCOUNT_FOUND_HELP, required = false) String account) {
        try {
            return "Moved to Trash in " + describe(gmail(ctx).trashMessage(messageId, account)) + RESTORE_NOTE;
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_untrash_message", title = "Restore email from Trash",
            description = "Move a message out of Trash, back to where it was.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String untrashMessage(McpTransportContext ctx,
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = ACCOUNT_FOUND_HELP, required = false) String account) {
        try {
            return "Restored from Trash in " + describe(gmail(ctx).untrashMessage(messageId, account));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_trash_thread", title = "Move conversation to Trash",
            description = "Move every message in a thread (conversation) to Trash. Restorable for 30 days with "
                    + "gmail_untrash_thread; never deleted permanently by this hub. "
                    + "Tell the user which account and conversation first, and get a yes.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String trashThread(McpTransportContext ctx,
            @McpToolParam(description = "Gmail thread id") String threadId,
            @McpToolParam(description = ACCOUNT_FOUND_HELP, required = false) String account) {
        try {
            return "Moved conversation to Trash in " + describe(gmail(ctx).trashThread(threadId, account)) + RESTORE_NOTE;
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_untrash_thread", title = "Restore conversation from Trash",
            description = "Move every message in a thread (conversation) out of Trash.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public String untrashThread(McpTransportContext ctx,
            @McpToolParam(description = "Gmail thread id") String threadId,
            @McpToolParam(description = ACCOUNT_FOUND_HELP, required = false) String account) {
        try {
            return "Restored conversation from Trash in " + describe(gmail(ctx).untrashThread(threadId, account));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    private static String attachedNote(List<EmailAttachment> fromEmails, List<NewFile> files) {
        int n = (fromEmails == null ? 0 : fromEmails.size()) + (files == null ? 0 : files.size());
        return n == 0 ? "" : " with " + n + " attachment(s)";
    }

    private static String describe(Located<Message> m) {
        return "%s: \"%s\" from %s (message %s, thread %s).".formatted(m.account().label(),
                MailText.header(m.value(), "Subject"), MailText.header(m.value(), "From"),
                m.value().getId(), m.value().getThreadId());
    }
}
