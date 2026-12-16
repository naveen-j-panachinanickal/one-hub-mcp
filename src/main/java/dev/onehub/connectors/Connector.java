package dev.onehub.connectors;

/**
 * Every app that plugs into the hub implements this and exposes its tools as
 * {@code @McpTool} methods named {@code <id>_<action>}. All apps share one MCP
 * server, so Claude sees one connector and can chain tools across apps.
 */
public interface Connector {
    String id();

    String name();

    /** Whether the app is linked and usable for this hub user, with a human-readable detail. */
    Status status(String user);

    record Status(boolean ready, String detail) {}
}
