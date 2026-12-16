package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Label;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.Profile;
import com.google.api.services.gmail.model.Thread;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.connectors.gmail.GmailAccounts.Located;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** Read-only Gmail tools. Always registered. Every tool works across all linked accounts. */
@Component
public class GmailReadTools {

    static final String ACCOUNT_HELP = "Which linked Gmail account: its name (e.g. work) or email address. "
            + "See gmail_list_accounts.";

    private final GmailAccounts accounts;

    public GmailReadTools(GmailAccounts accounts) {
        this.accounts = accounts;
    }

    @McpTool(name = "gmail_list_accounts", title = "List Gmail accounts",
            description = "List every Gmail account linked to this hub, with its name and email address. "
                    + "Use the name or email as the `account` parameter of other gmail_ tools.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String listAccounts() {
        try {
            List<Account> all = accounts.all();
            return "Linked Gmail accounts (" + all.size() + "):\n" + all.stream()
                    .map(a -> "- " + a.name() + ": " + (a.email() == null ? "(token not working, re-link it)" : a.email()))
                    .collect(Collectors.joining("\n"));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_get_profile", title = "Gmail profile",
            description = "Get an account's address and message/thread totals. Without `account`, shows every linked account.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String getProfile(@McpToolParam(description = ACCOUNT_HELP + " Default: all.", required = false) String account) {
        try {
            List<String> out = new ArrayList<>();
            for (Account a : accounts.many(account)) {
                Profile p = accounts.gmail(a).users().getProfile("me").execute();
                out.add("Account: %s\nEmail: %s\nMessages: %d\nThreads: %d"
                        .formatted(a.name(), p.getEmailAddress(), p.getMessagesTotal(), p.getThreadsTotal()));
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
    public String searchMessages(
            @McpToolParam(description = "Gmail search query. Default: in:inbox", required = false) String query,
            @McpToolParam(description = "Results per account, 1 to 50. Default 10", required = false) Integer maxResults,
            @McpToolParam(description = ACCOUNT_HELP + " Default: all accounts.", required = false) String account,
            @McpToolParam(description = "next_page_token from an earlier search of one account (needs `account`)",
                    required = false) String pageToken) {
        String q = query == null || query.isBlank() ? "in:inbox" : query;
        long max = maxResults == null ? 10 : Math.max(1, Math.min(50, maxResults));
        try {
            List<Account> targets = accounts.many(account);
            List<String> sections = new ArrayList<>();
            for (Account a : targets) {
                Gmail g = accounts.gmail(a);
                ListMessagesResponse list = g.users().messages().list("me")
                        .setQ(q).setMaxResults(max).setPageToken(targets.size() == 1 ? pageToken : null).execute();
                List<String> out = new ArrayList<>();
                if (list.getMessages() != null) {
                    for (Message ref : list.getMessages()) {
                        Message m = g.users().messages().get("me", ref.getId())
                                .setFormat("metadata").setMetadataHeaders(List.of("From", "To", "Subject", "Date")).execute();
                        out.add("account: " + a.name() + "\n" + summary(m)
                                + "\nSnippet: " + (m.getSnippet() == null ? "" : m.getSnippet()));
                    }
                }
                String head = "### " + a.label() + ": " + (out.isEmpty() ? "no matches" : out.size() + " result(s)");
                String more = list.getNextPageToken() == null ? ""
                        : "\n\nnext_page_token for account " + a.name() + ": " + list.getNextPageToken();
                sections.add(head + (out.isEmpty() ? "" : "\n\n" + String.join("\n\n---\n\n", out)) + more);
            }
            return "Search \"" + q + "\"\n\n" + String.join("\n\n", sections);
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_read_message", title = "Read email",
            description = "Read one message in full: headers, attachment names and the text body. "
                    + "Finds the right account by itself if `account` is left out.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String readMessage(
            @McpToolParam(description = "Gmail message id") String messageId,
            @McpToolParam(description = ACCOUNT_HELP, required = false) String account) {
        try {
            Located<Message> m = accounts.locate(account,
                    g -> g.users().messages().get("me", messageId).setFormat("full").execute());
            return "account: " + m.account().name() + "\n" + full(m.value());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_read_thread", title = "Read conversation",
            description = "Read every message in a thread (conversation), oldest first. "
                    + "Finds the right account by itself if `account` is left out.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String readThread(
            @McpToolParam(description = "Gmail thread id") String threadId,
            @McpToolParam(description = ACCOUNT_HELP, required = false) String account) {
        try {
            Located<Thread> t = accounts.locate(account,
                    g -> g.users().threads().get("me", threadId).setFormat("full").execute());
            List<Message> msgs = t.value().getMessages() == null ? List.of() : t.value().getMessages();
            return "account: %s\nThread %s, %d message(s)\n\n".formatted(t.account().name(), threadId, msgs.size())
                    + msgs.stream().map(GmailReadTools::full).collect(Collectors.joining("\n\n=====\n\n"));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_list_labels", title = "List labels",
            description = "List Gmail labels with their ids (system labels like INBOX, UNREAD, STARRED and your own "
                    + "labels). Label ids differ between accounts.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String listLabels(@McpToolParam(description = ACCOUNT_HELP + " Default: all.", required = false) String account) {
        try {
            List<String> out = new ArrayList<>();
            for (Account a : accounts.many(account)) {
                List<Label> labels = accounts.gmail(a).users().labels().list("me").execute().getLabels();
                out.add("### " + a.label() + "\n" + (labels == null ? "No labels." : labels.stream()
                        .map(l -> "%s  (id: %s, %s)".formatted(l.getName(), l.getId(), l.getType()))
                        .collect(Collectors.joining("\n"))));
            }
            return String.join("\n\n", out);
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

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
