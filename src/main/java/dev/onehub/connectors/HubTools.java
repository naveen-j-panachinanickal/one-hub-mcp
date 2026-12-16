package dev.onehub.connectors;

import java.util.List;
import java.util.stream.Collectors;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.stereotype.Component;

@Component
public class HubTools {

    private final List<Connector> connectors;

    public HubTools(List<Connector> connectors) {
        this.connectors = connectors;
    }

    @McpTool(name = "hub_status", title = "Hub status",
            description = "List the apps connected to this hub and whether each one is linked and ready.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    public String hubStatus() {
        return "One Hub connectors:\n" + connectors.stream()
                .map(c -> {
                    Connector.Status s = c.status();
                    return "- %s (%s): %s, %s".formatted(c.name(), c.id(), s.ready() ? "ready" : "not ready", s.detail());
                })
                .collect(Collectors.joining("\n"));
    }
}
