package dev.onehub.connectors.gmail;

import com.google.api.client.auth.oauth2.AuthorizationCodeRequestUrl;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.auth.oauth2.StoredCredential;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.DataStore;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.GmailScopes;
import dev.onehub.Hub;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Google sign-in for the Gmail connector, for one or more Gmail accounts.
 *
 * <p>You create a "Desktop app" OAuth client in Google Cloud and save its JSON as
 * {@code ~/.one-hub/google-credentials.json}. Each {@code link-gmail <name>} opens
 * Google in your browser once and stores that account's refresh token under the
 * name you chose (e.g. "work", "personal") in {@code ~/.one-hub/gmail-tokens/}.
 * All accounts share the same Google client and the same token folder.
 *
 * <p>Accounts linked before multi-account support were saved under the name
 * "owner"; they keep working and show up as an account called "owner".
 */
public class GmailAuth {

    static final JsonFactory JSON = GsonFactory.getDefaultInstance();
    /** Name used by single-account versions of the hub. */
    static final String LEGACY_NAME = "owner";
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");

    private final Path home;
    private final boolean readOnly;
    private final Map<String, Gmail> clients = new ConcurrentHashMap<>();
    private volatile NetHttpTransport transport;
    private volatile GoogleAuthorizationCodeFlow flow;

    public GmailAuth(Path home, boolean readOnly) {
        this.home = home;
        this.readOnly = readOnly;
    }

    public static GmailAuth fromEnvironment() {
        return new GmailAuth(Hub.home(null), "true".equalsIgnoreCase(System.getenv("ONEHUB_GMAIL_READ_ONLY")));
    }

    /** gmail.modify = read, label, draft and send (but never permanently delete). */
    List<String> scopes() {
        return List.of(readOnly ? GmailScopes.GMAIL_READONLY : GmailScopes.GMAIL_MODIFY);
    }

    public boolean readOnly() {
        return readOnly;
    }

    public Path credentialsFile() {
        String env = System.getenv("GOOGLE_CREDENTIALS_PATH");
        return env != null && !env.isBlank() ? Path.of(env) : home.resolve("google-credentials.json");
    }

    public Path tokenDir() {
        return home.resolve("gmail-tokens");
    }

    public boolean hasCredentialsFile() {
        return Files.exists(credentialsFile());
    }

    /** Account names must be short, lowercase, and safe to type: letters, digits, - and _. */
    public static String normalizeName(String name) {
        String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(n).matches()) {
            throw new IllegalArgumentException("Account name \"" + name
                    + "\" is not allowed. Use 1-32 lowercase letters, digits, - or _, e.g. work or personal.");
        }
        return n;
    }

    private GoogleAuthorizationCodeFlow flow() throws IOException {
        if (flow != null) return flow;
        synchronized (this) {
            if (flow != null) return flow;
            Path file = credentialsFile();
            if (!Files.exists(file)) {
                throw new IllegalStateException("Google OAuth client file not found at " + file
                        + ". Download the \"Desktop app\" client JSON from Google Cloud Console and save it there. See README step 1.");
            }
            GoogleClientSecrets secrets;
            try (Reader r = Files.newBufferedReader(file)) {
                secrets = GoogleClientSecrets.load(JSON, r);
            }
            try {
                transport = GoogleNetHttpTransport.newTrustedTransport();
            } catch (Exception e) {
                throw new IOException("Could not start HTTPS transport", e);
            }
            flow = new GoogleAuthorizationCodeFlow.Builder(transport, JSON, secrets, scopes())
                    .setDataStoreFactory(new FileDataStoreFactory(tokenDir().toFile()))
                    .setAccessType("offline")
                    .build();
            return flow;
        }
    }

    /** Names of all linked accounts, in a stable order. Empty if none or not set up. */
    public List<String> accountNames() {
        if (!isLinked()) return List.of();
        try {
            DataStore<StoredCredential> store = flow().getCredentialDataStore();
            List<String> names = new ArrayList<>(store.keySet());
            names.sort(String::compareTo);
            return names;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** One-time interactive sign-in for one account. Run with: java -jar one-hub.jar link-gmail work */
    public void linkAccountInteractively(String rawName) throws Exception {
        String name = normalizeName(rawName);
        GoogleAuthorizationCodeFlow f = flow();
        f.getCredentialDataStore().delete(name); // start fresh so Google returns a refresh token
        LocalServerReceiver receiver = new LocalServerReceiver.Builder().setHost("127.0.0.1").setPort(-1).build();
        Credential credential = new AuthorizationCodeInstalledApp(f, receiver) {
            @Override
            protected void onAuthorization(AuthorizationCodeRequestUrl url) throws IOException {
                url.set("prompt", "select_account consent"); // let you pick which Google account
                super.onAuthorization(url);
            }
        }.authorize(name);
        Gmail gmail = build(credential);
        String email = gmail.users().getProfile("me").execute().getEmailAddress();
        clients.put(name, gmail);
        System.out.println("\nLinked " + email + " as \"" + name + "\". Token saved in " + tokenDir());
        List<String> all = accountNames();
        System.out.println("Linked accounts: " + String.join(", ", all));
    }

    /** Removes an account's saved token. Run with: java -jar one-hub.jar unlink-gmail work */
    public boolean unlink(String rawName) throws IOException {
        String name = rawName.trim().toLowerCase(Locale.ROOT);
        clients.remove(name);
        DataStore<StoredCredential> store = flow().getCredentialDataStore();
        if (!store.containsKey(name)) return false;
        store.delete(name);
        return true;
    }

    /** An authorized Gmail client for the named account. */
    public Gmail gmail(String name) {
        Gmail c = clients.get(name);
        if (c != null) return c;
        synchronized (this) {
            c = clients.get(name);
            if (c != null) return c;
            try {
                Credential credential = flow().loadCredential(name);
                if (credential == null) {
                    throw new IllegalStateException("No Gmail account named \"" + name + "\" is linked. Linked: "
                            + String.join(", ", accountNames()) + ". Add one with `java -jar one-hub.jar link-gmail <name>`.");
                }
                c = build(credential);
                clients.put(name, c);
                return c;
            } catch (IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("Could not load the Gmail token for \"" + name + "\": " + e.getMessage(), e);
            }
        }
    }

    public boolean isLinked() {
        return Files.exists(tokenDir().resolve("StoredCredential"));
    }

    private Gmail build(Credential credential) {
        return new Gmail.Builder(transport, JSON, credential).setApplicationName("One Hub").build();
    }
}
