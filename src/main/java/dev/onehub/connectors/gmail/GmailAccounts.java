package dev.onehub.connectors.gmail;

import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.services.gmail.Gmail;
import dev.onehub.HubProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Picks which linked Gmail account a tool call uses.
 *
 * <p>Tools take an optional {@code account}: the name you gave at link time
 * (e.g. "work") or the email address. When it's left out:
 * <ul>
 *   <li>search covers every linked account,</li>
 *   <li>reading or changing a message finds the account that has that message id,</li>
 *   <li>sending or drafting uses the default account, and asks Claude to choose when
 *       several are linked and no default is set.</li>
 * </ul>
 */
@Component
public class GmailAccounts {

    public record Account(String name, String email) {
        public String label() {
            return email == null ? name : name + " <" + email + ">";
        }
    }

    public record Located<T>(Account account, T value) {}

    private final GmailAuth auth;
    private final String configuredDefault;
    private final Map<String, String> emails = new ConcurrentHashMap<>();

    @Autowired
    public GmailAccounts(GmailConnector connector, HubProperties props) {
        this(connector.auth(), props.gmail() == null ? null : props.gmail().defaultAccount());
    }

    GmailAccounts(GmailAuth auth, String configuredDefault) {
        this.auth = auth;
        this.configuredDefault = configuredDefault;
    }

    public GmailAuth auth() {
        return auth;
    }

    public Gmail gmail(Account a) {
        return auth.gmail(a.name());
    }

    /** All linked accounts, with their email addresses (looked up once and cached). */
    public List<Account> all() {
        List<Account> out = new ArrayList<>();
        for (String name : auth.accountNames()) out.add(new Account(name, email(name)));
        if (out.isEmpty()) {
            throw new IllegalStateException(
                    "No Gmail account is linked yet. Run `java -jar one-hub.jar link-gmail <name>` (e.g. work) first.");
        }
        return out;
    }

    private String email(String name) {
        String cached = emails.get(name);
        if (cached != null) return cached;
        try {
            String e = auth.gmail(name).users().getProfile("me").execute().getEmailAddress();
            emails.put(name, e);
            return e;
        } catch (Exception e) {
            return null;
        }
    }

    /** One account by name or email. Blank means the default account. */
    public Account one(String account) {
        List<Account> all = all();
        if (account != null && !account.isBlank() && !account.equalsIgnoreCase("all")) return match(all, account);
        if (configuredDefault != null && !configuredDefault.isBlank()) return match(all, configuredDefault);
        if (all.size() == 1) return all.get(0);
        throw new IllegalArgumentException("Several Gmail accounts are linked, so say which one to use with the "
                + "`account` parameter: " + describe(all) + ".");
    }

    /** The accounts to search: one if named, otherwise all of them. */
    public List<Account> many(String account) {
        if (account == null || account.isBlank() || account.equalsIgnoreCase("all")) return all();
        return List.of(match(all(), account));
    }

    /** Finds which account a message/thread id belongs to by trying each account in turn. */
    public <T> Located<T> locate(String account, IdLookup<T> lookup) throws Exception {
        if (account != null && !account.isBlank() && !account.equalsIgnoreCase("all")) {
            Account a = match(all(), account);
            return new Located<>(a, lookup.get(gmail(a)));
        }
        Exception last = null;
        for (Account a : all()) {
            try {
                return new Located<>(a, lookup.get(gmail(a)));
            } catch (GoogleJsonResponseException e) {
                if (e.getStatusCode() != 404 && e.getStatusCode() != 400) throw e;
                last = e;
            }
        }
        throw new IllegalArgumentException("No linked account has that id (checked " + describe(all()) + ")."
                + (last == null ? "" : " Last error: " + GmailErrors.message(last)));
    }

    @FunctionalInterface
    public interface IdLookup<T> {
        T get(Gmail gmail) throws Exception;
    }

    static Account match(List<Account> all, String wanted) {
        String w = wanted.trim().toLowerCase(Locale.ROOT);
        for (Account a : all) {
            if (a.name().equals(w) || (a.email() != null && a.email().equalsIgnoreCase(w))) return a;
        }
        throw new IllegalArgumentException("No linked Gmail account called \"" + wanted + "\". Linked: " + describe(all) + ".");
    }

    static String describe(List<Account> all) {
        return String.join(", ", all.stream().map(Account::label).toList());
    }
}
