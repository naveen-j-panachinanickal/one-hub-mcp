package dev.onehub.connectors.gmail;

import dev.onehub.HubProperties;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import dev.onehub.web.Api;
import dev.onehub.web.WebSessions;
import dev.onehub.web.WebSessions.Session;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gmail's part of the web app's JSON API (see {@link dev.onehub.web.HubApi}):
 * list the signed-in person's mailboxes, link another, change tags, unlink.
 */
@RestController
@Profile("!stdio")
@RequestMapping("/api/gmail")
public class GmailApi {

    /** One mailbox as the dashboard shows it. {@code problem} is null when it works. */
    public record Mailbox(String id, String email, List<String> tags, boolean working, String problem) {}

    public record Mailboxes(List<Mailbox> mailboxes, List<String> suggestedTags, boolean canLink, boolean readOnly) {}

    public record Tags(List<String> tags) {}

    private final GmailUsers users;
    private final GmailWebLink link;
    private final WebSessions sessions;
    private final HubProperties props;

    public GmailApi(GmailUsers users, GmailWebLink link, WebSessions sessions, HubProperties props) {
        this.users = users;
        this.link = link;
        this.sessions = sessions;
        this.props = props;
    }

    @GetMapping("/mailboxes")
    public ResponseEntity<?> mailboxes(HttpServletRequest req) {
        Session s = sessions.forApi(req);
        if (s == null) return Api.forbidden(null);
        List<Account> all;
        try {
            all = users.accounts(s.user()).all();
        } catch (IllegalStateException e) {
            all = List.of(); // nothing linked yet
        }
        List<Mailbox> out = all.stream().map(a -> {
            String problem = users.problem(s.user(), a);
            return new Mailbox(a.id(), a.email(), a.tags(), problem == null, problem);
        }).toList();
        return Api.ok(new Mailboxes(out, GmailTags.SUGGESTED, users.webLinkingReady(), users.readOnly()));
    }

    /** Where to send the browser to link another Gmail; it comes back to the dashboard afterwards. */
    @PostMapping("/link")
    public ResponseEntity<?> link(HttpServletRequest req, @RequestBody(required = false) Tags body) {
        Session s = sessions.forApi(req);
        if (s == null) return Api.forbidden(null);
        try {
            String done = props.hasWebApp() ? props.webBaseUrl() + "/dashboard?linked=1" : null;
            return Api.ok(Map.of("url", link.start(s.user(), body == null ? List.of() : body.tags(), done)));
        } catch (Exception e) {
            return Api.error(HttpStatus.BAD_REQUEST, GmailErrors.message(e));
        }
    }

    @PutMapping("/mailboxes/{account}/tags")
    public ResponseEntity<?> tags(HttpServletRequest req, @PathVariable("account") String account,
                                  @RequestBody Tags body) {
        Session s = sessions.forApi(req);
        if (s == null) return Api.forbidden(null);
        try {
            return Api.ok(new Tags(users.setTags(s.user(), account, body == null ? List.of() : body.tags())));
        } catch (Exception e) {
            return Api.error(HttpStatus.BAD_REQUEST, GmailErrors.message(e));
        }
    }

    @DeleteMapping("/mailboxes/{account}")
    public ResponseEntity<?> unlink(HttpServletRequest req, @PathVariable("account") String account) {
        Session s = sessions.forApi(req);
        if (s == null) return Api.forbidden(null);
        try {
            return Api.ok(Map.of("unlinked", users.unlink(s.user(), account)));
        } catch (Exception e) {
            return Api.error(HttpStatus.BAD_REQUEST, GmailErrors.message(e));
        }
    }
}
