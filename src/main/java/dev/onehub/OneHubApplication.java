package dev.onehub;

import dev.onehub.connectors.gmail.GmailAuth;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point.
 *
 * <pre>
 *   java -jar one-hub.jar link-gmail                         one-time Google sign-in
 *   java -jar one-hub.jar --spring.profiles.active=stdio     local mode (Claude Desktop / Claude Code)
 *   java -jar one-hub.jar                                    HTTP mode (claude.ai custom connector)
 * </pre>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class OneHubApplication {

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("link-gmail")) {
            // Runs without Spring: opens the browser, signs in to Google, saves the token.
            GmailAuth.fromEnvironment().linkAccountInteractively();
            return;
        }
        SpringApplication.run(OneHubApplication.class, args);
    }
}
