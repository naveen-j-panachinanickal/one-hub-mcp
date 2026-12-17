package dev.onehub.connectors.gmail;

import static dev.onehub.web.Html.esc;

import dev.onehub.connectors.Connector;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.google.GoogleWeb;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class GmailConnector implements Connector {

    private final GmailUsers users;

    public GmailConnector(GmailUsers users) {
        this.users = users;
    }

    @Override
    public String id() {
        return "gmail";
    }

    @Override
    public String name() {
        return "Gmail";
    }

    /** Signing in to the hub with Google also links that Gmail, so the main mailbox is there from the start. */
    @Override
    public List<String> signInScopes() {
        return List.of(users.scope());
    }

    @Override
    public void onGoogleSignIn(String user, GoogleWeb.Grant grant) throws Exception {
        // Only the hub account's own mailbox, and only if they allowed mail access.
        if (grant.email().equals(user) && grant.allows(users.scope())) users.link(user, grant.email(), grant.tokens(), List.of());
    }

    @Override
    public List<String> permissions() {
        List<String> out = new ArrayList<>(List.of("Search and read mail and attachments in your linked mailboxes",
                "See your labels"));
        if (!users.readOnly()) {
            out.addAll(List.of("Write drafts and send mail (Claude shows you the mail first)", "Add and remove labels",
                    "Move mail to the trash and back (never deletes it for good)"));
        }
        return out;
    }

    @Override
    public Status status(String user) {
        List<Account> all;
        try {
            all = users.accounts(user).all();
        } catch (IllegalStateException e) {
            return new Status(false, "no mailbox linked (use gmail_link_account, the dashboard, or link-gmail on a PC)");
        }
        List<String> rows = new ArrayList<>();
        boolean anyReady = false;
        for (Account a : all) {
            String health = users.problem(user, a);
            anyReady |= health == null;
            rows.add(a.label() + (health == null ? "" : " (not working: " + health + "; link it again)"));
        }
        return new Status(anyReady, all.size() + " mailbox(es): " + String.join("; ", rows)
                + (users.readOnly() ? " (read-only)" : ""));
    }

    /** The Gmail card: each mailbox with its health and tags, and buttons to re-link, retag and unlink. */
    @Override
    public String dashboardHtml(String user, String csrf) {
        StringBuilder html = new StringBuilder("<div class=\"card\"><h3>Gmail</h3>");
        List<Account> all;
        try {
            all = users.accounts(user).all();
        } catch (IllegalStateException e) {
            all = List.of();
            html.append("<p>No mailbox linked yet.</p>");
        }
        for (Account a : all) {
            String health = users.problem(user, a);
            html.append("<div class=\"row\"><b>").append(esc(a.id())).append("</b> ")
                    .append(health == null ? "<span class=\"ok\">working</span>"
                            : "<span class=\"err\">not working: " + esc(health) + "</span>")
                    .append("</div><div class=\"row\">")
                    .append("<form method=\"post\" action=\"/dashboard/gmail/tags\">").append(csrfField(csrf))
                    .append(hidden("account", a.id()))
                    .append("<input name=\"tags\" list=\"tag-ideas\" size=\"28\" value=\"").append(esc(String.join(", ", a.tags())))
                    .append("\" placeholder=\"tags, e.g. work, finance\"><button>Save tags</button></form>")
                    .append("<form method=\"post\" action=\"/dashboard/gmail/link\">").append(csrfField(csrf))
                    .append("<button>").append(health == null ? "Re-link" : "Link again").append("</button></form>")
                    .append("<form method=\"post\" action=\"/dashboard/gmail/unlink\">").append(csrfField(csrf))
                    .append(hidden("account", a.id())).append("<button class=\"danger\">Unlink</button></form></div>");
        }
        html.append("<datalist id=\"tag-ideas\">");
        for (String t : GmailTags.SUGGESTED) html.append("<option value=\"").append(t).append("\">");
        html.append("</datalist>");
        if (users.webLinkingReady()) {
            html.append("<form class=\"row\" method=\"post\" action=\"/dashboard/gmail/link\">").append(csrfField(csrf))
                    .append("<input name=\"tags\" list=\"tag-ideas\" placeholder=\"tags for it, e.g. work\">")
                    .append("<button class=\"primary\">Link another Gmail</button></form>")
                    .append("<p class=\"muted\">Tags let you say \"send from work\". The <b>primary</b> mailbox sends when you "
                            + "don't say which. While the Google app is in testing, each address must be on the owner's "
                            + "Google test-user list, and links expire after 7 days (use Re-link).</p>");
        }
        return html.append("</div>").toString();
    }

    private static String hidden(String name, String value) {
        return "<input type=\"hidden\" name=\"" + name + "\" value=\"" + esc(value) + "\">";
    }

    private static String csrfField(String csrf) {
        return hidden("csrf", csrf);
    }
}
