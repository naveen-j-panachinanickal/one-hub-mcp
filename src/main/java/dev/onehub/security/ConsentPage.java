package dev.onehub.security;

import org.springframework.web.util.HtmlUtils;

/** The small HTML page where you type your hub password to let Claude in. */
final class ConsentPage {
    private ConsentPage() {}

    private static final String STYLE = "<style>body{font-family:system-ui,sans-serif;max-width:420px;margin:12vh auto;"
            + "padding:0 20px;color:#222}input,button{font:inherit;padding:10px;width:100%;box-sizing:border-box;"
            + "margin-top:8px}button{cursor:pointer}.err{color:#b00020}.muted{color:#666;font-size:.9em}</style>";

    static String render(String requestId, String clientName, String redirectHost, String error) {
        return "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>Connect to One Hub</title>" + STYLE + "</head><body>"
                + "<h2>Connect to One Hub</h2>"
                + "<p><b>" + esc(clientName == null ? "An app" : clientName) + "</b> wants to use your hub's connectors (Gmail and more).</p>"
                + "<p class=\"muted\">After you approve, you'll go back to <b>" + esc(redirectHost) + "</b>.</p>"
                + (error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>")
                + "<form method=\"post\" action=\"/hub/approve\">"
                + "<input type=\"hidden\" name=\"request_id\" value=\"" + esc(requestId) + "\">"
                + "<label>Hub password<input type=\"password\" name=\"password\" autofocus required></label>"
                + "<button name=\"action\" value=\"approve\">Approve</button>"
                + "<button name=\"action\" value=\"deny\" formnovalidate>Deny</button>"
                + "</form></body></html>";
    }

    static String message(String text) {
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>One Hub</title>" + STYLE
                + "</head><body><h2>One Hub</h2><p class=\"err\">" + esc(text) + "</p></body></html>";
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }
}
