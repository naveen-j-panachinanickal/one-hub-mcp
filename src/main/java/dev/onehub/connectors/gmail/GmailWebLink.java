package dev.onehub.connectors.gmail;

import dev.onehub.google.GoogleWeb;
import dev.onehub.web.WebSessions;
import dev.onehub.web.WebSessions.Session;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Linking more mailboxes through Google sign-in on the hub (from Claude with
 * {@code gmail_link_account}, or the dashboard), plus the dashboard's Gmail
 * buttons: change tags and unlink.
 *
 * <p>The person picks a Google account; whatever address they pick is linked to
 * the signed-in hub user, under that address, with the tags they asked for.
 */
@RestController
@Profile("!stdio")
public class GmailWebLink {

    private final GmailUsers users;
    private final GoogleWeb google;
    private final WebSessions sessions;

    public GmailWebLink(GmailUsers users, GoogleWeb google, WebSessions sessions) {
        this.users = users;
        this.google = google;
        this.sessions = sessions;
    }

    /** A one-time link (15 minutes) that signs in to Google and links that mailbox for {@code user}. */
    public String start(String user, List<String> tags) {
        return start(user, tags, null);
    }

    /**
     * Like {@link #start(String, List)}, but after linking the browser goes to
     * {@code doneUrl} (e.g. the web app's dashboard) instead of a "you can close
     * this tab" page. Errors still show a hub page.
     */
    public String start(String user, List<String> tags, String doneUrl) {
        List<String> clean = GmailTags.normalize(tags);
        return google.start(List.of(users.scope()), null, grant -> {
            if (!grant.allows(users.scope())) {
                return GoogleWeb.page(HttpStatus.BAD_REQUEST, "Google didn't give access to " + grant.email()
                        + "'s mail (the Gmail box was unticked?). Nothing was linked; try again and allow it.");
            }
            users.link(user, grant.email(), grant.tokens(), clean);
            if (doneUrl != null) return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(doneUrl)).build();
            List<String> now = users.accounts(user).tags().of(grant.email());
            return GoogleWeb.page(HttpStatus.OK, "Linked " + grant.email() + (now.isEmpty() ? "" : " with tags: "
                    + String.join(", ", now)) + ". You can close this tab and go back to Claude.");
        });
    }

    // ---- dashboard buttons ----

    @PostMapping(path = "/dashboard/gmail/link", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> linkFromDashboard(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                                    @RequestParam(value = "tags", required = false) String tags) {
        Session s = sessions.forPost(req, csrf);
        if (s == null) return back(req, "Please sign in again.");
        try {
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(start(s.user(), split(tags)))).build();
        } catch (Exception e) {
            return back(req, GmailErrors.message(e));
        }
    }

    @PostMapping(path = "/dashboard/gmail/tags", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> tags(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                       @RequestParam("account") String account,
                                       @RequestParam(value = "tags", required = false) String tags) {
        Session s = sessions.forPost(req, csrf);
        if (s == null) return back(req, "Please sign in again.");
        try {
            List<String> now = users.setTags(s.user(), account, split(tags));
            return back(req, "Tags for " + account + ": " + (now.isEmpty() ? "none" : String.join(", ", now)) + ".");
        } catch (Exception e) {
            return back(req, GmailErrors.message(e));
        }
    }

    @PostMapping(path = "/dashboard/gmail/unlink", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> unlink(HttpServletRequest req, @RequestParam("csrf") String csrf,
                                         @RequestParam("account") String account) {
        Session s = sessions.forPost(req, csrf);
        if (s == null) return back(req, "Please sign in again.");
        try {
            return back(req, "Unlinked " + users.unlink(s.user(), account) + ".");
        } catch (Exception e) {
            return back(req, GmailErrors.message(e));
        }
    }

    private static List<String> split(String tags) {
        return tags == null || tags.isBlank() ? List.of() : List.of(tags);
    }

    private ResponseEntity<String> back(HttpServletRequest req, String notice) {
        sessions.notice(req, notice);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create("/dashboard")).build();
    }
}
