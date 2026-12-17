package dev.onehub.connectors.gmail;

import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.services.gmail.Gmail;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One hub user's linked mailboxes, and which one a tool call uses.
 * Each hub user gets their own instance (see {@link GmailUsers}), built only
 * from that user's token stores, so it can never return someone else's mailbox.
 *
 * <p>Tools take an optional {@code account}: a mailbox's email address or one of
 * its tags (e.g. "work"; see {@link GmailTags}). When it's left out:
 * <ul>
 *   <li>search covers every mailbox,</li>
 *   <li>reading or changing a message finds the mailbox that has that message id,</li>
 *   <li>sending or drafting uses the primary mailbox.</li>
 * </ul>
 * A tag shared by several mailboxes picks all of them for search, and must be
 * narrowed down for sending.
 */
public class GmailAccounts {

    /**
     * A linked mailbox. {@code key} is where its token is saved: the email address
     * for mailboxes linked on the web, or the name given to {@code link-gmail}.
     */
    public record Account(String key, String email, List<String> tags) {
        /** How tools name the mailbox: its address when known. */
        public String id() {
            return email == null ? key : email;
        }

        public String label() {
            return id() + (tags.isEmpty() ? "" : " [" + String.join(", ", tags) + "]");
        }

        boolean matches(String wanted) {
            return key.equals(wanted) || (email != null && email.equalsIgnoreCase(wanted)) || tags.contains(wanted);
        }
    }

    public record Located<T>(Account account, T value) {}

    /** Where this user's tokens are, in lookup order: a mailbox in two stores is taken from the first. */
    private final List<GmailAuth> stores;
    private final GmailTags tags;
    private final String configuredDefault;
    private final Map<String, String> emails = new ConcurrentHashMap<>();

    GmailAccounts(List<GmailAuth> stores, GmailTags tags, String configuredDefault) {
        this.stores = List.copyOf(stores);
        this.tags = tags;
        this.configuredDefault = configuredDefault;
    }

    public GmailTags tags() {
        return tags;
    }

    public Gmail gmail(Account a) {
        return storeOf(a.key()).gmail(a.key());
    }

    /** The store holding a token key. */
    GmailAuth storeOf(String key) {
        for (GmailAuth s : stores) if (s.has(key)) return s;
        throw new IllegalArgumentException("No linked mailbox \"" + key + "\".");
    }

    /** Token keys across this user's stores. */
    public List<String> keys() {
        TreeSet<String> keys = new TreeSet<>();
        for (GmailAuth s : stores) keys.addAll(s.accountNames());
        return List.copyOf(keys);
    }

    /**
     * Every linked mailbox with its address (looked up once and cached) and tags,
     * primary first. The same address linked twice shows once.
     */
    public List<Account> all() {
        List<Account> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (GmailAuth s : stores) {
            for (String key : s.accountNames()) {
                String email = email(s, key);
                if (email != null && !seen.add(email)) continue;
                List<String> t = tags.of(email);
                // Mailboxes linked by name before tags existed keep that name as a tag until tagged.
                if (t.isEmpty() && !key.contains("@")) t = List.of(key);
                out.add(new Account(key, email, t));
            }
        }
        if (out.isEmpty()) {
            throw new IllegalStateException("No Gmail account is linked yet. Link one with gmail_link_account, "
                    + "or on the hub's dashboard page.");
        }
        out.sort((a, b) -> Boolean.compare(b.tags().contains(GmailTags.PRIMARY), a.tags().contains(GmailTags.PRIMARY)));
        return out;
    }

    /** Forget cached addresses, e.g. after a mailbox is re-linked. */
    public void refresh() {
        emails.clear();
    }

    private String email(GmailAuth store, String key) {
        if (key.contains("@")) return key.toLowerCase(Locale.ROOT);
        String cached = emails.get(key);
        if (cached != null) return cached;
        try {
            String e = store.gmail(key).users().getProfile("me").execute().getEmailAddress().toLowerCase(Locale.ROOT);
            emails.put(key, e);
            return e;
        } catch (Exception e) {
            return null;
        }
    }

    /** The one mailbox to send from: the one named, else the primary one. */
    public Account one(String account) {
        List<Account> all = all();
        if (account != null && !account.isBlank() && !account.equalsIgnoreCase("all")) return single(all, account);
        for (Account a : all) if (a.tags().contains(GmailTags.PRIMARY)) return a;
        if (configuredDefault != null && !configuredDefault.isBlank()) return single(all, configuredDefault);
        if (all.size() == 1) return all.get(0);
        throw new IllegalArgumentException("Several mailboxes are linked and none is primary, so say which one with "
                + "`account` (an address or tag): " + describe(all) + ". Tip: tag one as primary.");
    }

    /** The mailboxes to search: those matching an address or tag, otherwise all of them. */
    public List<Account> many(String account) {
        if (account == null || account.isBlank() || account.equalsIgnoreCase("all")) return all();
        return match(all(), account);
    }

    /** Finds which mailbox a message/thread id belongs to by trying each in turn. */
    public <T> Located<T> locate(String account, IdLookup<T> lookup) throws Exception {
        List<Account> candidates = many(account);
        Exception last = null;
        for (Account a : candidates) {
            try {
                return new Located<>(a, lookup.get(gmail(a)));
            } catch (GoogleJsonResponseException e) {
                if (e.getStatusCode() != 404 && e.getStatusCode() != 400) throw e;
                last = e;
            }
        }
        throw new IllegalArgumentException("No linked mailbox has that id (checked " + describe(candidates) + ")."
                + (last == null ? "" : " Last error: " + GmailErrors.message(last)));
    }

    @FunctionalInterface
    public interface IdLookup<T> {
        T get(Gmail gmail) throws Exception;
    }

    /** Every mailbox with that address or tag. */
    static List<Account> match(List<Account> all, String wanted) {
        String w = wanted.trim().toLowerCase(Locale.ROOT);
        List<Account> out = all.stream().filter(a -> a.matches(w)).toList();
        if (out.isEmpty()) {
            throw new IllegalArgumentException("No linked mailbox has the address or tag \"" + wanted + "\". Linked: "
                    + describe(all) + ".");
        }
        return out;
    }

    /** Exactly one mailbox with that address or tag. */
    static Account single(List<Account> all, String wanted) {
        List<Account> found = match(all, wanted);
        if (found.size() > 1) {
            throw new IllegalArgumentException("Several mailboxes are tagged \"" + wanted + "\": " + describe(found)
                    + ". Say which one by its address.");
        }
        return found.get(0);
    }

    static String describe(List<Account> all) {
        return String.join(", ", all.stream().map(Account::label).toList());
    }
}
