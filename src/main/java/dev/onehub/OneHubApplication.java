package dev.onehub;

import dev.onehub.connectors.gmail.GmailAuth;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point.
 *
 * <pre>
 *   java -jar one-hub.jar link-gmail work                    link a Gmail account under a name (repeat per account)
 *   java -jar one-hub.jar list-gmail                         show linked accounts
 *   java -jar one-hub.jar unlink-gmail work                  forget an account
 *   java -jar one-hub.jar --spring.profiles.active=stdio     local mode (Claude Desktop / Claude Code)
 *   java -jar one-hub.jar                                    HTTP mode (claude.ai custom connector)
 * </pre>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class OneHubApplication {

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].endsWith("-gmail")) {
            // Account management runs without Spring.
            GmailAuth auth = GmailAuth.fromEnvironment();
            switch (args[0]) {
                case "link-gmail" -> {
                    // Opens the browser, signs in to Google, saves the token under this name.
                    String name = args.length > 1 ? args[1] : (auth.accountNames().isEmpty() ? "main" : null);
                    if (name == null) {
                        System.err.println("Give this account a name, e.g.: link-gmail personal   (linked already: "
                                + String.join(", ", auth.accountNames()) + ")");
                        System.exit(2);
                    }
                    auth.linkAccountInteractively(name);
                }
                case "list-gmail" -> {
                    var names = auth.accountNames();
                    System.out.println(names.isEmpty() ? "No Gmail accounts linked." : "Linked: " + String.join(", ", names));
                }
                case "unlink-gmail" -> {
                    if (args.length < 2) { System.err.println("Usage: unlink-gmail <name>"); System.exit(2); }
                    System.out.println(auth.unlink(args[1]) ? "Removed " + args[1] + "." : "No account named " + args[1] + ".");
                }
                default -> { System.err.println("Unknown command " + args[0]); System.exit(2); }
            }
            return;
        }
        SpringApplication.run(OneHubApplication.class, args);
    }
}
