package dev.onehub.connectors;

import dev.onehub.users.Callers;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.stereotype.Component;

@Component
public class HubTools {

    private final List<Connector> connectors;
    private final Callers callers;

    public HubTools(List<Connector> connectors, Callers callers) {
        this.connectors = connectors;
        this.callers = callers;
    }

    @McpTool(name = "hub_status", title = "Hub status",
            description = "List the apps connected to this hub and whether each one is linked and ready.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String hubStatus(McpTransportContext ctx) {
        String user = callers.user(ctx);
        return "Signed in as " + user + ". One Hub connectors:\n" + connectors.stream()
                .map(c -> {
                    Connector.Status s = c.status(user);
                    return "- %s (%s): %s, %s".formatted(c.name(), c.id(), s.ready() ? "ready" : "not ready", s.detail());
                })
                .collect(Collectors.joining("\n"));
    }
}
