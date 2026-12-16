package dev.onehub.connectors.gmail;

import io.modelcontextprotocol.common.McpTransportContext;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Link and unlink Gmail accounts from inside Claude (HTTP mode only; on a PC,
 * use the link-gmail command). Linking returns a one-time link to Google's
 * sign-in page; the token is saved for the signed-in hub user only.
 */
@Component
@Profile("!stdio")
public class GmailLinkTools {

    private final GmailUsers users;
    private final GmailWebLink web;

    public GmailLinkTools(GmailUsers users, GmailWebLink web) {
        this.users = users;
        this.web = web;
    }

    @McpTool(name = "gmail_link_account", title = "Link a Gmail account",
            description = "Start linking a Gmail account to the user's hub, or re-link one whose sign-in expired. "
                    + "Returns a one-time link (valid 15 minutes) that the user must open themselves to sign in with "
                    + "Google; give them the link and wait for them to say it's done.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = true))
    public String linkAccount(McpTransportContext ctx,
            @McpToolParam(description = "A short name for the account, e.g. personal, work, college "
                    + "(lowercase letters, digits, - or _). Re-using a name re-links that account.") String name) {
        try {
            String url = web.start(users.user(ctx), name);
            return "Open this link to sign in with Google and link the account as \"" + GmailAuth.normalizeName(name)
                    + "\" (valid 15 minutes, works once):\n" + url
                    + "\n\nPick the Google account to link, allow access, then come back here.";
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_unlink_account", title = "Unlink a Gmail account",
            description = "Remove a linked Gmail account from the user's hub (its saved sign-in is deleted; no "
                    + "email is touched). Confirm with the user first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false))
    public String unlinkAccount(McpTransportContext ctx,
            @McpToolParam(description = "The account's name, as gmail_list_accounts shows it") String name) {
        try {
            return users.unlink(users.user(ctx), name) ? "Unlinked \"" + name + "\"."
                    : "No linked account named \"" + name + "\".";
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }
}
