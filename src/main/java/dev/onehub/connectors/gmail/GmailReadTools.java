package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Label;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.Profile;
import com.google.api.services.gmail.model.Thread;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** Read-only Gmail tools. Always registered. */
@Component
public class GmailReadTools {

    private final GmailAuth auth;

    public GmailReadTools(GmailConnector connector) {
        this.auth = connector.auth();
    }

    private Gmail gmail() {
        return auth.gmail();
    }

    @McpTool(name = "gmail_get_profile", title = "Gmail profile",
            description = "Get the linked Gmail address and message/thread totals.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String getProfile() {
        try {
            Profile p = gmail().users().getProfile("me").execute();
            return "Email: %s\nMessages: %d\nThreads: %d".formatted(p.getEmailAddress(), p.getMessagesTotal(), p.getThreadsTotal());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_search_messages", title = "Search Gmail",
            description = "Search messages with Gmail search syntax, e.g. 'from:amazon newer_than:7d', "
                    + "'is:unread label:inbox', 'subject:invoice has:attachment'. Returns ids, senders, subjects, dates and snippets.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String searchMessages(
            @McpToolParam(description = "Gmail search query. Default: in:inbox", required = false) String query,
            @McpToolParam(description = "How many results, 1 to 50. Default 10", required = false) Integer maxResults,
            @McpToolParam(description = "next_page_token from an earlier search", required = false) String pageToken) {
        String q = query == null || query.isBlank() ? "in:inbox" : query;
        long max = maxResults == null ? 10 : Math.max(1, Math.min(50, maxResults));
        try {
            ListMessagesResponse list = gmail().users().messages().list("me")
                    .setQ(q).setMaxResults(max).setPageToken(pageToken).execute();
            if (list.getMessages() == null || list.getMessages().isEmpty()) return "No messages match \"" + q + "\".";
            List<String> out = new ArrayList<>();
            for (Message ref : list.getMessages()) {
                Message m = gmail().users().messages().get("me", ref.getId())
                        .setFormat("metadata").setMetadataHeaders(List.of("From", "To", "Subject", "Date")).execute();
                out.add(summary(m) + "\nSnippet: " + (m.getSnippet() == null ? "" : m.getSnippet()));
            }
            String result = String.join("\n\n---\n\n", out);
            return list.getNextPageToken() == null ? result : result + "\n\nnext_page_token: " + list.getNextPageToken();
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_read_message", title = "Read email",
            description = "Read one message in full: headers, attachment names and the text body.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String readMessage(@McpToolParam(description = "Gmail message id") String messageId) {
        try {
            return full(gmail().users().messages().get("me", messageId).setFormat("full").execute());
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_read_thread", title = "Read conversation",
            description = "Read every message in a thread (conversation), oldest first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String readThread(@McpToolParam(description = "Gmail thread id") String threadId) {
        try {
            Thread t = gmail().users().threads().get("me", threadId).setFormat("full").execute();
            List<Message> msgs = t.getMessages() == null ? List.of() : t.getMessages();
            return "Thread %s, %d message(s)\n\n".formatted(threadId, msgs.size())
                    + msgs.stream().map(GmailReadTools::full).collect(Collectors.joining("\n\n=====\n\n"));
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_list_labels", title = "List labels",
            description = "List Gmail labels with their ids (system labels like INBOX, UNREAD, STARRED and your own labels).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String listLabels() {
        try {
            List<Label> labels = gmail().users().labels().list("me").execute().getLabels();
            if (labels == null) return "No labels.";
            return labels.stream().map(l -> "%s  (id: %s, %s)".formatted(l.getName(), l.getId(), l.getType()))
                    .collect(Collectors.joining("\n"));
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
