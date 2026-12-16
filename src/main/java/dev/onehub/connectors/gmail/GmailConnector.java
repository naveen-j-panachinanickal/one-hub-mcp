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
        if (!auth.isLinked()) return new Status(false, "no account linked (run link-gmail)");
        try {
            String email = auth.gmail().users().getProfile("me").execute().getEmailAddress();
            return new Status(true, "linked to " + email + (auth.readOnly() ? " (read-only)" : ""));
        } catch (Exception e) {
            return new Status(false, "linked but Google refused: " + GmailErrors.message(e));
        }
    }
}
