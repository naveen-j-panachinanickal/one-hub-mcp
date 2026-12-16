package dev.onehub.connectors.gmail;

import dev.onehub.connectors.Connector;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class GmailConnector implements Connector {

    private final GmailUsers users;

    public GmailConnector(GmailUsers users) {
        this.users = users;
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
    public Status status(String user) {
        GmailAccounts accounts = users.accounts(user);
        List<String> names = accounts.names();
        if (names.isEmpty()) return new Status(false, "no account linked (use gmail_link_account or the dashboard)");
        List<String> rows = new ArrayList<>();
        boolean anyReady = false;
        for (String name : names) {
            try {
                String email = accounts.storeOf(name).gmail(name).users().getProfile("me").execute().getEmailAddress();
                rows.add(name + " = " + email);
                anyReady = true;
            } catch (Exception e) {
                rows.add(name + " = not working (" + GmailErrors.message(e) + "; link it again)");
            }
        }
        return new Status(anyReady, names.size() + " account(s) linked: " + String.join("; ", rows)
                + (users.readOnly() ? " (read-only)" : ""));
    }
}
