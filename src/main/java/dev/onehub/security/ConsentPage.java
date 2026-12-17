package dev.onehub.security;

import static dev.onehub.web.Html.esc;

import dev.onehub.web.Html;

/** The small HTML page where you let Claude in, after signing in with Google. */
final class ConsentPage {
    private ConsentPage() {}

    static String render(String requestId, String clientName, String redirectHost, String error) {
        return Html.page("Connect to One Hub", "<h2>Connect to One Hub</h2>"
                + "<p><b>" + esc(clientName == null ? "An app" : clientName) + "</b> wants to use your hub's connectors (Gmail and more).</p>"
                + "<p>Sign in with Google using your <b>main Gmail</b>: that address is your account on this hub. After that, "
                + "you'll go back to <b>" + esc(redirectHost) + "</b>.</p>"
                + (error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>")
                + "<form class=\"stack\" method=\"post\" action=\"/hub/approve\">"
                + "<input type=\"hidden\" name=\"request_id\" value=\"" + esc(requestId) + "\">"
                + "<label>Hub password <span class=\"muted\">(first time only, from the person who shared this hub)</span>"
                + "<input type=\"password\" name=\"password\" autocomplete=\"off\"></label>"
                + "<button class=\"primary\" name=\"action\" value=\"approve\">Continue with Google</button>"
                + "<button name=\"action\" value=\"deny\">Deny</button>"
                + "</form>");
    }

    static String message(String text) {
        return Html.message("One Hub", text, true);
    }
}
