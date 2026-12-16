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

    /**
     * This app's card on the hub's web dashboard, as HTML (escape anything that
     * came from users or Google). Forms must post {@code csrf} back as a field
     * named "csrf". Empty means the app has no card.
     */
    default String dashboardHtml(String user, String csrf) {
        return "";
    }

    record Status(boolean ready, String detail) {}
}
