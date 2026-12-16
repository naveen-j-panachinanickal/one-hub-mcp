package dev.onehub.connectors.gmail;

import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.services.gmail.Gmail;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One hub user's linked Gmail accounts, and which one a tool call uses.
 * Each hub user gets their own instance (see {@link GmailUsers}), built only
 * from that user's token stores, so it can never return someone else's mailbox.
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
public class GmailAccounts {

    public record Account(String name, String email) {
        public String label() {
            return email == null ? name : name + " <" + email + ">";
        }
    }

    public record Located<T>(Account account, T value) {}

    /** Where this user's tokens are, in lookup order: if two stores share a name, the first wins. */
    private final List<GmailAuth> stores;
    private final String configuredDefault;
    private final Map<String, String> emails = new ConcurrentHashMap<>();

    GmailAccounts(List<GmailAuth> stores, String configuredDefault) {
        this.stores = List.copyOf(stores);
        this.configuredDefault = configuredDefault;
    }

    public Gmail gmail(Account a) {
        return storeOf(a.name()).gmail(a.name());
    }

    /** The store holding an account name. */
    GmailAuth storeOf(String name) {
        for (GmailAuth s : stores) if (s.has(name)) return s;
        throw new IllegalArgumentException("No linked Gmail account called \"" + name + "\".");
    }

    /** Account names across this user's stores, sorted, without duplicates. */
    public List<String> names() {
        TreeSet<String> names = new TreeSet<>();
        for (GmailAuth s : stores) names.addAll(s.accountNames());
        return List.copyOf(names);
    }

    /** All linked accounts, with their email addresses (looked up once and cached). */
    public List<Account> all() {
        List<Account> out = new ArrayList<>();
        for (String name : names()) out.add(new Account(name, email(name)));
        if (out.isEmpty()) {
            throw new IllegalStateException("No Gmail account is linked yet. Link one with gmail_link_account "
                    + "(e.g. name: personal), or on the hub's dashboard page.");
        }
        return out;
    }

    /** Forget cached addresses, e.g. after an account is re-linked or renamed. */
    public void refresh() {
        emails.clear();
    }

    private String email(String name) {
        String cached = emails.get(name);
        if (cached != null) return cached;
        try {
            String e = storeOf(name).gmail(name).users().getProfile("me").execute().getEmailAddress();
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
