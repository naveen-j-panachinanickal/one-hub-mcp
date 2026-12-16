package dev.onehub.web;

import org.springframework.web.util.HtmlUtils;

/**
 * The hub's few web pages (sign-in, invites, dashboard) are plain HTML strings
 * built on the server: no JavaScript framework and no template engine, so they
 * add almost nothing to memory on the 1 GB server. This class holds the shared
 * page frame and style.
 */
public final class Html {
    private Html() {}

    static final String STYLE = "<style>"
            + "body{font-family:system-ui,sans-serif;max-width:640px;margin:6vh auto;padding:0 20px;color:#222;line-height:1.45}"
            + "input,button,select{font:inherit;padding:9px;box-sizing:border-box}"
            + "form.stack input,form.stack button{width:100%;margin-top:8px}"
            + "button{cursor:pointer;border:1px solid #888;border-radius:6px;background:#f4f4f4}"
            + "button.primary{background:#1a5fd0;color:#fff;border-color:#1a5fd0}"
            + "button.danger{color:#b00020}"
            + ".card{border:1px solid #ddd;border-radius:10px;padding:14px 18px;margin:16px 0}"
            + ".row{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin:8px 0}"
            + ".row form{display:inline}"
            + ".err{color:#b00020}.ok{color:#137333}.muted{color:#666;font-size:.9em}"
            + "code,.copy{background:#f2f2f2;padding:2px 6px;border-radius:4px;word-break:break-all}"
            + "nav{display:flex;justify-content:space-between;align-items:center}"
            + "</style>";

    /** A complete page. {@code body} must already be escaped where it holds user text. */
    public static String page(String title, String body) {
        return "<!doctype html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(title) + "</title>" + STYLE + "</head><body>" + body + "</body></html>";
    }

    /** A page with a heading and one message. */
    public static String message(String title, String text, boolean error) {
        return page(title, "<h2>" + esc(title) + "</h2><p class=\"" + (error ? "err" : "ok") + "\">" + esc(text) + "</p>");
    }

    public static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }
}
