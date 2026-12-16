package dev.onehub.connectors.gmail;

import static dev.onehub.web.Html.esc;

import dev.onehub.connectors.Connector;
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

    @Override
    public Status status(String user) {
        GmailAccounts accounts = users.accounts(user);
        List<String> names = accounts.names();
        if (names.isEmpty()) return new Status(false, "no account linked (use gmail_link_account, the dashboard, or link-gmail on a PC)");
        List<String> rows = new ArrayList<>();
        boolean anyReady = false;
        for (String name : names) {
            try {
                String email = accounts.storeOf(name).gmail(name).users().getProfile("me").execute().getEmailAddress();
                rows.add(name + " = " + email);
                anyReady = true;
            } catch (Exception e) {
                rows.add(name + " = not working (" + GmailErrors.message(e) + "; link it again)");
            }
        }
        return new Status(anyReady, names.size() + " account(s) linked: " + String.join("; ", rows)
                + (users.readOnly() ? " (read-only)" : ""));
    }

    /** The Gmail card: each linked account with its health, and buttons to link, re-link, rename and unlink. */
    @Override
    public String dashboardHtml(String user, String csrf) {
        GmailAccounts accounts = users.accounts(user);
        StringBuilder html = new StringBuilder("<div class=\"card\"><h3>Gmail</h3>");
        List<String> names = accounts.names();
        if (names.isEmpty()) html.append("<p>No Gmail account linked yet.</p>");
        for (String name : names) {
            String detail;
            boolean ok;
            try {
                detail = accounts.storeOf(name).gmail(name).users().getProfile("me").execute().getEmailAddress();
                ok = true;
            } catch (Exception e) {
                detail = "not working: " + GmailErrors.message(e) + ". Link it again.";
                ok = false;
            }
            html.append("<div class=\"row\"><b>").append(esc(name)).append("</b> <span class=\"")
                    .append(ok ? "ok" : "err").append("\">").append(esc(detail)).append("</span></div>")
                    .append("<div class=\"row\">")
                    .append(form("/dashboard/gmail/link", csrf, name, "", ok ? "Re-link" : "Link again", ""))
                    .append(form("/dashboard/gmail/rename", csrf, name,
                            "<input name=\"to\" placeholder=\"new name\" required size=\"10\">", "Rename", ""))
                    .append(form("/dashboard/gmail/unlink", csrf, name, "", "Unlink", "danger"))
                    .append("</div>");
        }
        if (users.webLinkingReady()) {
            html.append("<form class=\"row\" method=\"post\" action=\"/dashboard/gmail/link\">")
                    .append(csrfField(csrf))
                    .append("<input name=\"name\" placeholder=\"name, e.g. personal\" required pattern=\"[a-zA-Z0-9][a-zA-Z0-9_-]{0,31}\">")
                    .append("<button class=\"primary\">Link a Gmail account</button></form>")
                    .append("<p class=\"muted\">You'll sign in with Google. While the Google app is in testing, your Gmail "
                            + "address must be on the hub owner's test-user list, Google shows an \"unverified app\" "
                            + "warning, and links expire after 7 days (use Re-link).</p>");
        } else {
            html.append("<p class=\"muted\">Linking Gmail from this page isn't set up yet: the hub owner needs to add "
                    + "a Google \"Web application\" client (see the README).</p>");
        }
        return html.append("</div>").toString();
    }

    private static String form(String action, String csrf, String name, String extra, String label, String cls) {
        return "<form method=\"post\" action=\"" + action + "\">" + csrfField(csrf)
                + "<input type=\"hidden\" name=\"name\" value=\"" + esc(name) + "\">" + extra
                + "<button class=\"" + cls + "\">" + label + "</button></form>";
    }

    private static String csrfField(String csrf) {
        return "<input type=\"hidden\" name=\"csrf\" value=\"" + esc(csrf) + "\">";
    }
}
