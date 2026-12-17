package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.Label;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.Profile;
import com.google.api.services.gmail.model.Thread;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.connectors.gmail.GmailAccounts.Located;
import dev.onehub.connectors.gmail.GmailService.SearchPage;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ImageContent;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** Read-only Gmail tools. Always registered. Every tool works across all linked accounts. */
@Component
public class GmailReadTools {

    static final String ACCOUNT_HELP = "Which mailbox: its email address or a tag (e.g. work, finance). "
            + "See gmail_list_accounts.";

    private final GmailUsers users;

    public GmailReadTools(GmailUsers users) {
        this.users = users;
    }

    /** The signed-in caller's Gmail: each hub user only ever sees their own accounts. */
    private GmailService gmail(McpTransportContext ctx) {
        return users.service(ctx);
    }

    @McpTool(name = "gmail_list_accounts", title = "List Gmail accounts",
            description = "List every mailbox linked to the user's hub, with its email address and tags. The one tagged "
                    + "primary sends when no account is named. Use an address or tag as the `account` of other gmail_ tools.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String listAccounts(McpTransportContext ctx) {
        try {
            List<Account> all = gmail(ctx).accounts();
            return "Linked mailboxes (" + all.size() + "):\n" + all.stream()
                    .map(a -> "- " + a.label() + (a.email() == null ? " (token not working, re-link it)" : ""))
                    .collect(Collectors.joining("\n"));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_get_profile", title = "Gmail profile",
            description = "Get an account's address and message/thread totals. Without `account`, shows every linked account.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String getProfile(McpTransportContext ctx, @McpToolParam(description = ACCOUNT_HELP + " Default: all.", required = false) String account) {
        try {
            List<String> out = new ArrayList<>();
            for (Located<Profile> p : gmail(ctx).profiles(account)) {
                out.add("Account: %s\nEmail: %s\nMessages: %d\nThreads: %d".formatted(p.account().label(),
                        p.value().getEmailAddress(), p.value().getMessagesTotal(), p.value().getThreadsTotal()));
            }
            return String.join("\n\n", out);
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_search_messages", title = "Search Gmail",
            description = "Search messages with Gmail search syntax, e.g. 'from:amazon newer_than:7d', "
                    + "'is:unread label:inbox', 'subject:invoice has:attachment'. Searches every linked account "
                    + "unless `account` is given. Each result says which account it came from; pass that "
                    + "account along when reading or replying.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String searchMessages(McpTransportContext ctx,
            @McpToolParam(description = "Gmail search query. Default: in:inbox", required = false) String query,
            @McpToolParam(description = "Results per account, 1 to 50. Default 10", required = false) Integer maxResults,
            @McpToolParam(description = ACCOUNT_HELP + " Default: all accounts.", required = false) String account,
            @McpToolParam(description = "next_page_token from an earlier search of one account (needs `account`)",
                    required = false) String pageToken) {
        String q = query == null || query.isBlank() ? "in:inbox" : query;
        long max = maxResults == null ? 10 : Math.max(1, Math.min(50, maxResults));
        try {
            List<String> sections = new ArrayList<>();
            for (SearchPage page : gmail(ctx).search(q, max, account, pageToken)) {
                sections.add(formatPage(page));
            }
            return "Search \"" + q + "\"\n\n" + String.join("\n\n", sections);
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    private static String formatPage(SearchPage page) {
        List<String> out = page.messages().stream()
                .map(m -> "account: " + page.account().id() + "\n" + GmailFormat.summary(m)
                        + "\nSnippet: " + (m.getSnippet() == null ? "" : m.getSnippet()))
                .toList();
        String head = "### " + page.account().label() + ": " + (out.isEmpty() ? "no matches" : out.size() + " result(s)");
        String more = page.nextPageToken() == null ? ""
                : "\n\nnext_page_token for account " + page.account().id() + ": " + page.nextPageToken();
        return head + (out.isEmpty() ? "" : "\n\n" + String.join("\n\n---\n\n", out)) + more;
    }

    @McpTool(name = "gmail_read_message", title = "Read email",
            description = "Read one message in full: headers, attachments and the body. "
                    + "The body is plain text by default; set format=html to get the original HTML "
                    + "(useful for tables, links and layout). "
                    + "Finds the right account by itself if `account` is left out.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String readMessage(McpTransportContext ctx,
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = ACCOUNT_HELP, required = false) String account,
            @McpToolParam(description = "Body format: text (default) or html", required = false) String format) {
        try {
            Located<Message> m = gmail(ctx).message(messageId, account);
            return "account: " + m.account().id() + "\n" + GmailFormat.full(m.value(), BodyFormat.parse(format));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_get_attachment", title = "Read attachment",
            description = "Open one attachment of a message so you can read it: PDFs and text files (txt, csv, json, "
                    + "html...) come back as text, images (png, jpeg, gif, webp) as a picture you can see. Other types are "
                    + "described but not opened. Name the attachment by the file name or part id that "
                    + "gmail_read_message lists.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public CallToolResult getAttachment(McpTransportContext ctx,
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = "Attachment file name (e.g. invoice.pdf) or part id (e.g. 1)") String attachment,
            @McpToolParam(description = ACCOUNT_HELP, required = false) String account) {
        try {
            Located<AttachmentReader.File> f = gmail(ctx).attachment(messageId, attachment, account);
            String head = "account: %s\nAttachment: %s (%s, %s)\n".formatted(f.account().id(), f.value().filename(),
                    f.value().mimeType(), Attachments.humanSize(f.value().data().length));
            return switch (AttachmentReader.read(f.value())) {
                case AttachmentReader.Text t -> CallToolResult.builder().addTextContent(head + "\n" + t.text()).build();
                case AttachmentReader.Image i -> CallToolResult.builder()
                        .addTextContent(head)
                        .addContent(new ImageContent(null, Base64.getEncoder().encodeToString(i.data()), i.mimeType()))
                        .build();
                case AttachmentReader.Unreadable u -> CallToolResult.builder()
                        .addTextContent(head + "\nNot opened: " + u.reason() + ".").build();
            };
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_read_thread", title = "Read conversation",
            description = "Read every message in a thread (conversation), oldest first. "
                    + "Finds the right account by itself if `account` is left out.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String readThread(McpTransportContext ctx,
            @McpToolParam(description = "Gmail thread id") String threadId,
            @McpToolParam(description = ACCOUNT_HELP, required = false) String account) {
        try {
            Located<Thread> t = gmail(ctx).thread(threadId, account);
            List<Message> msgs = t.value().getMessages() == null ? List.of() : t.value().getMessages();
            return "account: %s\nThread %s, %d message(s)\n\n".formatted(t.account().id(), threadId, msgs.size())
                    + msgs.stream().map(m -> GmailFormat.full(m, BodyFormat.TEXT)).collect(Collectors.joining("\n\n=====\n\n"));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_list_labels", title = "List labels",
            description = "List Gmail labels with their ids (system labels like INBOX, UNREAD, STARRED and your own "
                    + "labels). Label ids differ between accounts.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String listLabels(McpTransportContext ctx, @McpToolParam(description = ACCOUNT_HELP + " Default: all.", required = false) String account) {
        try {
            List<String> out = new ArrayList<>();
            for (Located<List<Label>> l : gmail(ctx).labels(account)) {
                out.add("### " + l.account().label() + "\n" + (l.value().isEmpty() ? "No labels." : l.value().stream()
                        .map(x -> "%s  (id: %s, %s)".formatted(x.getName(), x.getId(), x.getType()))
                        .collect(Collectors.joining("\n"))));
            }
            return String.join("\n\n", out);
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }
}
