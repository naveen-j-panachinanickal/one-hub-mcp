package dev.onehub.web;

import dev.onehub.connectors.Connector;
import dev.onehub.google.GoogleWeb;
import dev.onehub.users.HubUsers;
import java.util.LinkedHashSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * "Sign in with Google" for the hub, used by the dashboard and by Claude's
 * connector sign-in. Google tells us the person's verified email address; that
 * address is their hub account, and it must be the owner or on the owner's list.
 * Apps may ask for extra access in the same step (Gmail does, so the main mailbox
 * is linked at sign-in).
 */
@Service
@Profile("!stdio")
public class HubSignIn {

    private static final Logger log = LoggerFactory.getLogger(HubSignIn.class);

    /** What to do once the person is known and allowed in. */
    @FunctionalInterface
    public interface SignedIn {
        ResponseEntity<String> as(String user) throws Exception;
    }

    private final GoogleWeb google;
    private final HubUsers users;
    private final List<Connector> connectors;

    public HubSignIn(GoogleWeb google, HubUsers users, List<Connector> connectors) {
        this.google = google;
        this.users = users;
        this.connectors = connectors;
    }

    public boolean ready() {
        return google.ready();
    }

    /**
     * A one-time link to Google's sign-in page; {@code then} runs after a successful,
     * allowed sign-in. {@code joinPassword} is the shared hub password, if the person
     * typed it: someone new who typed it correctly is let in with the Google address
     * they sign in with. A wrong one is refused before going to Google.
     */
    public String start(String joinPassword, SignedIn then) {
        boolean joining = joinPassword != null && !joinPassword.isBlank();
        if (joining && !users.checkJoinPassword(joinPassword)) {
            throw new IllegalArgumentException("Wrong hub password.");
        }
        LinkedHashSet<String> scopes = new LinkedHashSet<>();
        for (Connector c : connectors) scopes.addAll(c.signInScopes());
        return google.start(List.copyOf(scopes), null, grant -> {
            String user = grant.email();
            if (!users.exists(user) && joining) {
                users.add(user);
                log.info("New hub user joined with the hub password");
            }
            if (!users.exists(user)) {
                return GoogleWeb.page(HttpStatus.FORBIDDEN, user + " isn't on this hub yet. Go back and type the hub "
                        + "password the owner gave you, or sign in with a different Google account.");
            }
            for (Connector c : connectors) {
                try {
                    c.onGoogleSignIn(user, grant);
                } catch (Exception e) {
                    log.warn("{} could not use the sign-in for {}: {}", c.id(), user, e.getMessage());
                }
            }
            return then.as(user);
        });
    }
}
