package dev.onehub.security;

import static dev.onehub.web.Html.esc;

import dev.onehub.web.Html;

/** The small HTML page where you type your hub name and password to let Claude in. */
final class ConsentPage {
    private ConsentPage() {}

    static String render(String requestId, String clientName, String redirectHost, String error) {
        return Html.page("Connect to One Hub", "<h2>Connect to One Hub</h2>"
                + "<p><b>" + esc(clientName == null ? "An app" : clientName) + "</b> wants to use your hub's connectors (Gmail and more).</p>"
                + "<p class=\"muted\">After you approve, you'll go back to <b>" + esc(redirectHost) + "</b>.</p>"
                + (error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>")
                + "<form class=\"stack\" method=\"post\" action=\"/hub/approve\">"
                + "<input type=\"hidden\" name=\"request_id\" value=\"" + esc(requestId) + "\">"
                + "<label>Your name on this hub<input name=\"username\" autocomplete=\"username\" autofocus "
                + "placeholder=\"leave empty if you are the owner\"></label>"
                + "<label>Password<input type=\"password\" name=\"password\" autocomplete=\"current-password\" required></label>"
                + "<button class=\"primary\" name=\"action\" value=\"approve\">Approve</button>"
                + "<button name=\"action\" value=\"deny\" formnovalidate>Deny</button>"
                + "</form>");
    }

    static String message(String text) {
        return Html.message("One Hub", text, true);
    }
}
