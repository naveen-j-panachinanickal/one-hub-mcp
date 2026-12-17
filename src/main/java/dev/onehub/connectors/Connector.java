package dev.onehub.connectors;

import dev.onehub.google.GoogleWeb;
import java.util.List;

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

    /**
     * What Claude can do with this app, in plain words, for the page where people
     * connect Claude to the hub (e.g. "Search and read your mail").
     */
    default List<String> permissions() {
        return List.of();
    }

    /**
     * Extra Google scopes to ask for when someone signs in to the hub with Google,
     * so their main account is linked in the same step (Gmail asks for mail access).
     */
    default List<String> signInScopes() {
        return List.of();
    }

    /** Called after a Google sign-in to the hub, with whatever the person allowed. */
    default void onGoogleSignIn(String user, GoogleWeb.Grant grant) throws Exception {}

    record Status(boolean ready, String detail) {}
}
