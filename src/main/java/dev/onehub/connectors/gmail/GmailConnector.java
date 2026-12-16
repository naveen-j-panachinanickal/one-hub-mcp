package dev.onehub.connectors.gmail;

import dev.onehub.HubProperties;
import dev.onehub.connectors.Connector;
import org.springframework.stereotype.Component;

@Component
public class GmailConnector implements Connector {

    private final GmailAuth auth;

    public GmailConnector(HubProperties props) {
        this.auth = new GmailAuth(props.homePath(), props.gmail() != null && props.gmail().readOnly());
    }

    public GmailAuth auth() {
        return auth;
    }

    @Override
    public String id() {
        return "gmail";
    }

    @Override
    public String name() {
        return "Gmail";
    }

    @Override
    public Status status() {
        if (!auth.hasCredentialsFile()) return new Status(false, "Google OAuth client file missing");
        java.util.List<String> names = auth.accountNames();
        if (names.isEmpty()) return new Status(false, "no account linked (run link-gmail <name>)");
        java.util.List<String> rows = new java.util.ArrayList<>();
        boolean anyReady = false;
        for (String name : names) {
            try {
                String email = auth.gmail(name).users().getProfile("me").execute().getEmailAddress();
                rows.add(name + " = " + email);
                anyReady = true;
            } catch (Exception e) {
                rows.add(name + " = not working (" + GmailErrors.message(e) + "; run link-gmail " + name + " again)");
            }
        }
        return new Status(anyReady, names.size() + " account(s) linked: " + String.join("; ", rows)
                + (auth.readOnly() ? " (read-only)" : ""));
    }
}
