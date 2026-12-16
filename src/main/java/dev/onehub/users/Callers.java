package dev.onehub.users;

import dev.onehub.HubProperties;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Answers "which hub user is calling this tool?".
 *
 * <p>Over HTTP, the /mcp filter checks the caller's access token and puts their
 * user name on the request; the MCP transport copies it into the tool call's
 * {@link McpTransportContext}. Tools take that context as a parameter and ask
 * this class for it. A user is their main Gmail address. In local (stdio) mode
 * there is no sign-in: the person at the PC is the owner.
 */
@Component
public class Callers {

    /** Request attribute and transport-context key that carry the user's hub account (main Gmail address). */
    public static final String KEY = "onehub.user";

    private final String owner;
    private final boolean local;

    @Autowired
    public Callers(HubProperties props, Environment env) {
        this(props.owner(), Arrays.asList(env.getActiveProfiles()).contains("stdio"));
    }

    public Callers(String owner, boolean local) {
        this.owner = owner;
        this.local = local;
    }

    public String owner() {
        return owner;
    }

    public String user(McpTransportContext ctx) {
        Object u = ctx == null ? null : ctx.get(KEY);
        if (u instanceof String s && !s.isBlank()) return s;
        if (local) return owner;
        // Never fall back to the owner over HTTP: a missing user is a bug, not a guest.
        throw new IllegalStateException("This request has no signed-in hub user. Sign in to the connector again.");
    }

    public boolean isOwner(McpTransportContext ctx) {
        return owner.equals(user(ctx));
    }
}
