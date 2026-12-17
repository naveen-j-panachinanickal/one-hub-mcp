package dev.onehub.connectors.gmail;

import io.modelcontextprotocol.common.McpTransportContext;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Link and unlink mailboxes from inside Claude (HTTP mode only; on a PC, use the
 * link-gmail command). Linking returns a one-time link to Google's sign-in page;
 * the token is saved for the signed-in hub user only.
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
            description = "Start linking another Gmail account to the user's hub, or re-link one whose sign-in expired. "
                    + "Returns a one-time link (valid 15 minutes) that the user must open themselves to sign in with "
                    + "Google; give them the link and wait for them to say it's done.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = true))
    public String linkAccount(McpTransportContext ctx,
            @McpToolParam(description = "Tags for the new mailbox, e.g. [\"work\"] or [\"finance\", \"primary\"]",
                    required = false) List<String> tags) {
        try {
            return "Open this link to sign in with Google and pick the account to link (valid 15 minutes, works once):\n"
                    + web.start(users.user(ctx), tags) + "\n\nAllow access, then come back here.";
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }

    @McpTool(name = "gmail_unlink_account", title = "Unlink a Gmail account",
            description = "Remove a linked mailbox from the user's hub (its saved sign-in is deleted; no email is "
                    + "touched). Confirm with the user first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false))
    public String unlinkAccount(McpTransportContext ctx,
            @McpToolParam(description = "The mailbox's email address (or a tag only it has)") String account) {
        try {
            return "Unlinked " + users.unlink(users.user(ctx), account) + ".";
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }
}
