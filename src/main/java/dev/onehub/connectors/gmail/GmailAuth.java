package dev.onehub.connectors.gmail;

import com.google.api.client.auth.oauth2.AuthorizationCodeRequestUrl;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.GmailScopes;
import dev.onehub.Hub;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Google sign-in for the Gmail connector.
 *
 * <p>You create a "Desktop app" OAuth client in Google Cloud and save its JSON as
 * {@code ~/.one-hub/google-credentials.json}. {@code link-gmail} opens Google in
 * your browser once and stores a refresh token under {@code ~/.one-hub/gmail-tokens/}.
 * After that the hub refreshes access tokens on its own.
 */
public class GmailAuth {

    static final JsonFactory JSON = GsonFactory.getDefaultInstance();
    private static final String USER = "owner";

    private final Path home;
    private final boolean readOnly;
    private volatile Gmail client;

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

    private GoogleAuthorizationCodeFlow flow(NetHttpTransport transport) throws IOException {
        Path file = credentialsFile();
        if (!Files.exists(file)) {
            throw new IllegalStateException("Google OAuth client file not found at " + file
                    + ". Download the \"Desktop app\" client JSON from Google Cloud Console and save it there. See README step 1.");
        }
        GoogleClientSecrets secrets;
        try (Reader r = Files.newBufferedReader(file)) {
            secrets = GoogleClientSecrets.load(JSON, r);
        }
        return new GoogleAuthorizationCodeFlow.Builder(transport, JSON, secrets, scopes())
                .setDataStoreFactory(new FileDataStoreFactory(tokenDir().toFile()))
                .setAccessType("offline")
                .build();
    }

    /** One-time interactive sign-in. Run with: java -jar one-hub.jar link-gmail */
    public void linkAccountInteractively() throws Exception {
        NetHttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
        GoogleAuthorizationCodeFlow flow = flow(transport);
        flow.getCredentialDataStore().delete(USER); // start fresh so Google returns a refresh token
        LocalServerReceiver receiver = new LocalServerReceiver.Builder().setHost("127.0.0.1").setPort(-1).build();
        Credential credential = new AuthorizationCodeInstalledApp(flow, receiver) {
            @Override
            protected void onAuthorization(AuthorizationCodeRequestUrl url) throws IOException {
                url.set("prompt", "consent");
                super.onAuthorization(url);
            }
        }.authorize(USER);
        Gmail gmail = build(transport, credential);
        String email = gmail.users().getProfile("me").execute().getEmailAddress();
        System.out.println("\nLinked " + email + ". Token saved in " + tokenDir());
    }

    /** An authorized Gmail client for the linked account. */
    public Gmail gmail() {
        Gmail c = client;
        if (c != null) return c;
        synchronized (this) {
            if (client != null) return client;
            try {
                NetHttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
                Credential credential = flow(transport).loadCredential(USER);
                if (credential == null) {
                    throw new IllegalStateException(
                            "No Gmail account is linked yet. Run `java -jar target/one-hub.jar link-gmail` first.");
                }
                client = build(transport, credential);
                return client;
            } catch (IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("Could not load the Gmail token: " + e.getMessage(), e);
            }
        }
    }

    public boolean isLinked() {
        return Files.exists(tokenDir().resolve("StoredCredential"));
    }

    private static Gmail build(NetHttpTransport transport, Credential credential) {
        return new Gmail.Builder(transport, JSON, credential).setApplicationName("One Hub").build();
    }
}
