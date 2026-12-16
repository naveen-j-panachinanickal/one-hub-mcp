package dev.onehub.connectors.gmail;

import io.modelcontextprotocol.common.McpTransportContext;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** Tag mailboxes so the user can say "send from work". */
@Component
public class GmailTagTools {

    private final GmailUsers users;

    public GmailTagTools(GmailUsers users) {
        this.users = users;
    }

    @McpTool(name = "gmail_set_tags", title = "Tag a mailbox",
            description = "Replace a linked mailbox's tags, e.g. [\"work\", \"job\"]. Tags are short words used as the "
                    + "`account` of other gmail_ tools (\"send from work\"). Give a mailbox the tag \"primary\" to make it "
                    + "the one that sends when no account is named (it moves from the old primary).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false, openWorldHint = false))
    public String setTags(McpTransportContext ctx,
            @McpToolParam(description = "The mailbox's email address (or a tag only it has)") String account,
            @McpToolParam(description = "The full new list of tags; an empty list removes them all") List<String> tags) {
        try {
            List<String> now = users.setTags(users.user(ctx), account, tags);
            return "Tags for " + account + ": " + (now.isEmpty() ? "none" : String.join(", ", now)) + ".";
        } catch (Exception e) {
            throw GmailErrors.wrap(e);
        }
    }
}
