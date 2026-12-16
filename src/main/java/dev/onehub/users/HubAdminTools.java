package dev.onehub.users;

import dev.onehub.HubProperties;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Owner-only tools to manage who can use the hub. Everyone else gets a polite refusal. */
@Component
@Profile("!stdio")
public class HubAdminTools {

    private final HubUsers users;
    private final Callers callers;
    private final String base;

    public HubAdminTools(HubUsers users, Callers callers, HubProperties props) {
        this.users = users;
        this.callers = callers;
        this.base = props.baseUrl();
    }

    @McpTool(name = "hub_invite_user", title = "Invite someone to the hub",
            description = "Owner only. Create a one-time invite link (valid 48 hours) for a friend to join this hub with "
                    + "their own password and their own linked accounts. Give the link to the owner to send on.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String invite(McpTransportContext ctx,
            @McpToolParam(description = "The friend's hub name: 1-32 lowercase letters, digits, - or _, e.g. ravi") String name) {
        requireOwner(ctx);
        String link = base + "/invite?token=" + users.invite(name);
        return "Invite link for " + HubUsers.normalizeName(name) + " (works once, for 48 hours):\n" + link
                + "\n\nAlso add their Gmail address as a test user in Google Cloud (Google Auth Platform, Audience), "
                + "or Google will refuse their sign-in while the app is in testing.";
    }

    @McpTool(name = "hub_list_users", title = "List hub users",
            description = "Owner only. List the people who can use this hub and pending invites.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String list(McpTransportContext ctx) {
        requireOwner(ctx);
        String people = users.list().stream().map(u -> "- " + u.name() + (u.admin() ? " (owner)" : ""))
                .collect(Collectors.joining("\n"));
        List<String> pending = users.pendingInvites();
        return "Hub users:\n" + people + (pending.isEmpty() ? "" : "\nInvited, not joined yet: " + String.join(", ", pending));
    }

    @McpTool(name = "hub_remove_user", title = "Remove a hub user",
            description = "Owner only. Remove someone from the hub: deletes their saved sign-ins to Gmail and other "
                    + "apps on the hub and signs them out (their mail itself is not touched). Confirm with the owner first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false))
    public String remove(McpTransportContext ctx, @McpToolParam(description = "The user's hub name") String name)
            throws Exception {
        requireOwner(ctx);
        return users.remove(name) ? "Removed " + name + "." : "No user or invite called " + name + ".";
    }

    private void requireOwner(McpTransportContext ctx) {
        if (!callers.isAdmin(ctx)) throw new IllegalStateException("Only the hub's owner can manage users.");
    }
}
