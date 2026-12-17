package dev.onehub.security;

import dev.onehub.HubProperties;
import dev.onehub.users.Callers;
import io.modelcontextprotocol.common.McpTransportContext;
import java.util.Map;
import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Guards /mcp: every request needs "Authorization: Bearer <token>" from our OAuth server.
 * Without one, we answer 401 and point Claude at our discovery document, which is
 * how Claude knows to start the sign-in flow. With one, the token's hub user is
 * passed on to the tools, so each person only ever reaches their own accounts.
 */
@Configuration
@Profile("!stdio")
public class BearerAuthFilter {

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> mcpAuthFilter(HubOAuthService oauth, HubProperties props) {
        String metadata = props.publicUrl().replaceAll("/+$", "") + "/.well-known/oauth-protected-resource/mcp";
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                String h = req.getHeader("Authorization");
                String token = h != null && h.regionMatches(true, 0, "Bearer ", 0, 7) ? h.substring(7).trim() : null;
                String user = oauth.userFor(token);
                if (user != null) {
                    req.setAttribute(Callers.KEY, user); // read by mcpUserContext() below
                    chain.doFilter(req, res);
                    return;
                }
                res.setStatus(401);
                res.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\", resource_metadata=\"" + metadata + "\"");
                res.setContentType("application/json");
                res.getWriter().write("{\"error\":\"invalid_token\",\"error_description\":\"Sign in to One Hub first\"}");
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> reg = new FilterRegistrationBean<>(filter);
        reg.addUrlPatterns("/mcp", "/mcp/*");
        return reg;
    }

    /** Copies the signed-in user from the HTTP request into every MCP tool call's context. */
    @Bean
    McpServerCustomizer<WebMvcStreamableServerTransportProvider.Builder> mcpUserContext() {
        return builder -> builder.contextExtractor(request -> {
            Object user = request.servletRequest().getAttribute(Callers.KEY);
            return user == null ? McpTransportContext.EMPTY : McpTransportContext.create(Map.of(Callers.KEY, user));
        });
    }
}
