package dev.onehub.users;

import dev.onehub.HubProperties;
import io.modelcontextprotocol.common.McpTransportContext;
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

    @McpTool(name = "hub_add_user", title = "Let someone use the hub",
            description = "Owner only. Let a friend use this hub with their own mailboxes: they sign in with Google using "
                    + "this main Gmail address.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String add(McpTransportContext ctx,
            @McpToolParam(description = "The friend's main Gmail address") String email) {
        requireOwner(ctx);
        String added = users.add(email);
        return "Added " + added + ". Send them " + base + "/dashboard (sign in with Google), and the connector URL "
                + base + "/mcp for Claude. While the Google app is in testing, also add " + added
                + " as a test user in Google Cloud (Google Auth Platform, Audience), or Google will refuse their sign-in.";
    }

    @McpTool(name = "hub_set_password", title = "Set the hub password",
            description = "Owner only. Set the shared hub password that lets a friend join: they add the connector URL "
                    + "in their Claude, type this password once, and sign in with Google. Empty turns joining off. "
                    + "Only use a password the owner gave you.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String setPassword(McpTransportContext ctx,
            @McpToolParam(description = "The new hub password, 10+ characters; empty to turn joining off",
                    required = false) String password) {
        requireOwner(ctx);
        users.setJoinPassword(password);
        return password == null || password.isBlank() ? "Joining turned off." : "Hub password set. Share it with "
                + base + "/mcp; a friend types it once when connecting, then signs in with Google.";
    }

    @McpTool(name = "hub_list_users", title = "List hub users",
            description = "Owner only. List the main Gmail addresses that can use this hub.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String list(McpTransportContext ctx) {
        requireOwner(ctx);
        return "Hub users:\n" + users.list().stream().map(u -> "- " + u.email() + (u.owner() ? " (owner)" : ""))
                .collect(Collectors.joining("\n"));
    }

    @McpTool(name = "hub_remove_user", title = "Remove a hub user",
            description = "Owner only. Remove someone from the hub: deletes their saved sign-ins to Gmail and other "
                    + "apps on the hub and signs them out (their mail itself is not touched). Confirm with the owner first.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true, openWorldHint = false))
    public String remove(McpTransportContext ctx, @McpToolParam(description = "Their main Gmail address") String email)
            throws Exception {
        requireOwner(ctx);
        return users.remove(email) ? "Removed " + email + "." : email + " wasn't on the hub.";
    }

    private void requireOwner(McpTransportContext ctx) {
        if (!callers.isOwner(ctx)) throw new IllegalStateException("Only the hub's owner can manage users.");
    }
}
