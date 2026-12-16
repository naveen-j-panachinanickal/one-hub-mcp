# One Hub (Java)

One Hub is your own **custom connector for Claude**. It is one server that holds many apps.
Gmail is the first app. Later apps (Calendar, a railway app, anything with an API) plug into the
same server, so Claude sees a single connector and can use the apps together.

Built with **Java 21, Spring Boot 4.2, Spring AI 2.1 (MCP server)** and **Google's official Gmail Java client**.

---

## How it works (the 2-minute version)

**MCP** (Model Context Protocol) is the standard Claude uses to talk to connectors. A connector is
just a server that says "here are my tools" and runs them when Claude asks.

```
 You: "Summarise my unread emails"
        │
        ▼
 Claude ──MCP──▶ One Hub (this app) ──Gmail API──▶ your Gmail
   ▲                 │
   └──── results ────┘
```

1. In Java, a tool is a normal method with `@McpTool` on it. Spring AI finds these methods, turns
   their parameters into a schema, and tells Claude about them.
2. When Claude calls `gmail_search_messages`, Spring AI runs your method and sends back the text it returns.
3. The method uses Google's Gmail client with **your** saved Google sign-in.

There are two separate sign-ins, and it helps to keep them apart:

| Sign-in | Who signs in | Where | Why |
| --- | --- | --- | --- |
| Google | You, once | `link-gmail` command | Lets the hub read and send your Gmail |
| Hub name + password | Each person, when adding the connector | Page shown by the hub | Proves to the hub who Claude is acting for (only needed for claude.ai) |

The hub can run in two modes:

- **stdio (local):** Claude Desktop or Claude Code starts the hub on your computer and talks to it
  through stdin/stdout. No internet setup, no password. Best for first tests.
- **HTTP (remote):** the hub runs as a web server at `/mcp`. claude.ai (web and phone) reaches it over
  HTTPS and signs in with OAuth. This is what "custom connector" means in claude.ai settings.

## Project layout

```
src/main/java/dev/onehub/
├── OneHubApplication.java        Starts the app (or runs `link-gmail`)
├── HubProperties.java            Settings (password, owner name, public URL, read-only)
├── users/
│   ├── HubUsers.java             People on the hub: owner, invites, hashed passwords
│   ├── Callers.java              "Which user is calling this tool?"
│   └── HubAdminTools.java        Owner-only tools: invite, list, remove people
├── web/                          Only used in HTTP mode
│   ├── DashboardController.java  /dashboard and /invite pages
│   ├── WebSessions.java          Dashboard sign-in cookie and CSRF tokens
│   └── Html.java                 Shared page frame and style
├── connectors/
│   ├── Connector.java            What every app module implements
│   ├── HubTools.java             hub_status tool: which apps are ready
│   └── gmail/
│       ├── GmailAuth.java        Google sign-in and one folder of saved tokens
│       ├── GmailUsers.java       Each hub user's own token folders and GmailService
│       ├── GmailAccounts.java    Picks which of a user's linked accounts a call uses
│       ├── GmailWebLink.java     Link Gmail on the web (Google redirect) + dashboard buttons
│       ├── GmailLinkTools.java   MCP tools: link / unlink a Gmail account
│       ├── GmailConnector.java   Gmail's status and dashboard card
│       ├── GmailService.java     All Gmail logic (the tools below only call this)
│       ├── GmailReadTools.java   MCP tools: search, read, attachments, labels, profile
│       ├── GmailWriteTools.java  MCP tools: labels, draft, send, trash
│       ├── GmailFormat.java      Turns messages into the text Claude reads
│       ├── Attachments.java      Finds attachments in a message by name or part id
│       ├── AttachmentReader.java Shows an attachment as text, image or PDF text
│       └── MailText.java         Email body parsing and building (HTML, files)
└── security/                     Only used in HTTP mode
    ├── OAuthController.java      OAuth endpoints Claude calls
    ├── HubOAuthService.java      Codes, tokens (each remembers its user), PKCE
    ├── BearerAuthFilter.java     Blocks /mcp without a valid token, passes the user on
    └── ConsentPage.java          The "type your hub name and password" page
```

## Gmail tools

| Tool | What it does |
| --- | --- |
| `hub_status` | Who you're signed in as, and which apps are linked |
| `gmail_link_account` | Gives you a one-time Google sign-in link to add (or re-link) a Gmail account (HTTP mode) |
| `gmail_unlink_account` | Removes a linked account from your hub (HTTP mode) |
| `hub_invite_user` / `hub_list_users` / `hub_remove_user` | Owner only: manage who can use the hub (HTTP mode) |
| `gmail_get_profile` | Linked address and totals |
| `gmail_search_messages` | Gmail search syntax, e.g. `is:unread newer_than:2d` |
| `gmail_read_message` / `gmail_read_thread` | Full text of a message or conversation, with its attachments listed. `format=html` returns the original HTML |
| `gmail_get_attachment` | Opens one attachment: PDFs and text files as text, images as pictures Claude can see |
| `gmail_list_labels` | Labels and their ids |
| `gmail_modify_labels` | Archive, mark read, star, label |
| `gmail_create_draft` | Save a draft (can reply inside a thread) |
| `gmail_send_message` | Send now. Marked destructive, so Claude asks you first |
| `gmail_trash_message` / `gmail_trash_thread` | Move to Trash (restorable for 30 days). The hub never deletes permanently |
| `gmail_untrash_message` / `gmail_untrash_thread` | Bring back from Trash |

Drafts and sent emails can have an `html` body (sent with a plain-text copy for simple mail apps)
and attachments: `attachFromEmails` re-attaches files already in any linked mailbox (for example a
bill from your personal account sent from your work account), and `attachFiles` adds new files
Claude makes, as text or base64. Gmail's 25 MB limit applies.
| `gmail_list_accounts` | Every linked Gmail account, by name and address |

### Several Gmail accounts in one hub

Claude's built-in Gmail connector links one mailbox. One Hub can link as many as you like,
each under a short name you pick:

```bash
java -jar target/one-hub.jar link-gmail work        # sign in with your work Gmail
java -jar target/one-hub.jar link-gmail personal    # sign in with another Gmail
java -jar target/one-hub.jar list-gmail             # see what's linked
java -jar target/one-hub.jar unlink-gmail personal  # forget one
```

Every Gmail tool takes an optional `account` (the name or the email address):

- **Search** covers all accounts unless you name one, and each result says which account it came from.
- **Reading, labelling and replying** find the right account from the message id on their own.
- **Sending and new drafts** need to know which account sends. With one account, or with
  `ONEHUB_GMAIL_DEFAULT_ACCOUNT=work` set, that's automatic. Otherwise Claude asks you.

Each account must be a **Test user** on your Google consent screen while the app is in Testing.
An account linked before this feature existed shows up under the name `owner`.

Want read-only while you test? Set `ONEHUB_GMAIL_READ_ONLY=true`. The write tools disappear and
Google is asked for read-only access.

---

## Step 1. Create your Google OAuth client (once, about 10 minutes)

1. Go to <https://console.cloud.google.com/> and create a project, e.g. "One Hub".
2. **APIs & Services → Library**, search **Gmail API**, click **Enable**.
3. Open **Google Auth Platform** (also listed as APIs & Services → OAuth consent screen).
   - Branding: app name "One Hub", your email as support and developer contact.
   - Audience: **External**, keep it in **Testing**, and add your own Gmail under **Test users**.
4. **Clients → Create client → Application type: Desktop app**. Create it and **Download JSON**.
5. Save the file as `~/.one-hub/google-credentials.json`
   (Windows: `C:\Users\<you>\.one-hub\google-credentials.json`).

> While the Google app is in Testing, Google ends the sign-in after 7 days. Run `link-gmail <name>` again for that account
> when tools start reporting an expired or revoked token.

## Step 2. Build and link Gmail

You only need **Java 21+**. Maven comes with the project (the `mvnw` wrapper downloads it on first run).
On Windows you can install Java with `winget install Microsoft.OpenJDK.21`, then open a new terminal.

```bash
git clone https://github.com/naveen-j-panachinanickal/one-hub-mcp
cd one-hub-mcp
./mvnw package            # Windows PowerShell: .\mvnw.cmd package
java -jar target/one-hub.jar link-gmail work
```

Your browser opens Google sign-in. Choose your account. Google warns that the app isn't verified,
because it's your own test app: click **Continue**. The terminal prints `Linked you@gmail.com`.

## Step 3a. Test in Claude Desktop (easiest)

Claude Desktop → **Settings → Developer → Edit Config**, then add:

```json
{
  "mcpServers": {
    "one-hub": {
      "command": "java",
      "args": ["-jar", "/FULL/PATH/TO/one-hub-mcp/target/one-hub.jar", "--spring.profiles.active=stdio"]
    }
  }
}
```

On Windows use a path like `"C:\\Users\\you\\one-hub-mcp\\target\\one-hub.jar"`. Restart Claude
Desktop and ask: *"Use one-hub to show my 5 latest unread emails."*
Logs go to `~/.one-hub/one-hub.log`.

Claude Code: `claude mcp add one-hub -- java -jar /FULL/PATH/target/one-hub.jar --spring.profiles.active=stdio`

## Step 3b. Test as a claude.ai custom connector (web and phone)

claude.ai needs a public HTTPS address, so put a tunnel in front of the hub.

1. Start a tunnel to port 8787 and copy its https address, for example:
   `cloudflared tunnel --url http://localhost:8787` → `https://something.trycloudflare.com`
2. Start the hub with that address and a password only you know (12+ characters):

   ```bash
   ONEHUB_PUBLIC_URL=https://something.trycloudflare.com ONEHUB_PASSWORD='pick-a-long-password' \
     java -jar target/one-hub.jar
   ```

   PowerShell: `$env:ONEHUB_PUBLIC_URL="https://..."; $env:ONEHUB_PASSWORD="..."; java -jar target/one-hub.jar`
3. claude.ai → **Settings → Connectors → Add custom connector**. Name "One Hub", URL
   `https://something.trycloudflare.com/mcp`. Leave the advanced OAuth fields empty.
4. Click **Connect**. The "Connect to One Hub" page opens. Type your hub password and approve.

What happens behind the scenes when you click Connect:

```
Claude ── POST /mcp ───────────────▶ hub: 401 + "my sign-in info is at /.well-known/..."
Claude ── GET /.well-known/... ────▶ hub: "register at /register, sign in at /authorize"
Claude ── POST /register ──────────▶ hub: gives Claude a client id
You    ── /authorize page ─────────▶ type hub password → hub sends a one-time code to Claude
Claude ── POST /token (code+PKCE) ─▶ hub: access token (1 hour) + refresh token (30 days)
Claude ── POST /mcp + token ───────▶ hub runs your tools
```

Quick tunnel addresses change on every run, and then you'd re-add the connector. For a fixed
address use a named Cloudflare tunnel, an ngrok static domain, or deploy to a server.

## Sharing the hub with friends (several users)

One server can serve several people. Each person has their own hub name and password, links their
own Gmail accounts, and only ever sees their own: every token on the hub remembers whose it is, and
tools look up accounts by the signed-in user, never by anything Claude sends.

```
 owner ──"invite ravi"──▶ hub ──▶ one-time link (48 h) ──▶ ravi picks a password
 ravi  ── adds <hub>/mcp in claude.ai, signs in as "ravi"
 ravi  ──"link my Gmail as personal"──▶ hub ──▶ Google sign-in ──▶ token saved in users/ravi/
```

- **Owner:** set `ONEHUB_ADMIN_USER` (e.g. `rio`). The owner signs in with `ONEHUB_PASSWORD`; on the
  sign-in pages the name can be left empty. Accounts linked with `link-gmail` stay the owner's.
- **Invite:** on the dashboard (People card) or ask Claude to `hub_invite_user`. Send the link.
- **Google test users:** while the Google app is in Testing, add each friend's Gmail address under
  Google Auth Platform → Audience → Test users (up to 100). Their links expire every 7 days; they
  re-link from the dashboard or by asking Claude.
- **Remove:** deletes that person's saved Google sign-ins from the hub and signs them out.
- Be upfront with friends: whoever runs the server can technically reach the tokens stored on it.

### The dashboard

Open `https://<your hub>/dashboard` (the bare address redirects there) and sign in with your hub name
and password. You'll see each linked account and whether it works, with **Link**, **Re-link**,
**Rename** and **Unlink**; the steps to add the connector in Claude; and, for the owner, the people on
the hub with invite and remove buttons.

### Linking Gmail on the hub (Google "Web application" client)

`link-gmail` opens a browser on the same PC, which friends can't do on your server. The hub links
Gmail through its own web pages instead, which needs a second Google OAuth client:

1. Google Cloud → Google Auth Platform → **Clients → Create client → Web application**.
2. **Authorized redirect URIs:** `https://<your hub>/hub/gmail/callback`
   (for example `https://140-245-212-85.sslip.io/hub/gmail/callback`).
3. Download the JSON and save it as `~/.one-hub/google-web-credentials.json` on the PC you deploy
   from (the deploy script copies it), or directly in the server's `ONEHUB_HOME`.

## Adding the next app

1. Create a package `dev.onehub.connectors.<app>`.
2. Add a `@Component` that implements `Connector` (so `hub_status` can report it).
3. Put the app's logic in a plain class, then add a `@Component` with thin `@McpTool`
   methods named `<app>_<action>` that call it (see `GmailService` and `GmailReadTools`).
4. Every tool takes `McpTransportContext ctx` as its first parameter (Spring AI fills it in; it's not
   shown to Claude). Ask `Callers.user(ctx)` who is calling, and keep that user's secrets under
   `Hub.userHome(home, user)`, so users stay apart and removing a user removes their data.
5. Optionally override `Connector.dashboardHtml` to give the app a card on the dashboard.
6. Rebuild. Spring finds the new tools on its own.

All apps share one server, one sign-in and the `~/.one-hub` folder, so Claude can, for example,
read a ticket email with `gmail_read_message` and pass the PNR straight to a railway tool.

## Secrets and disconnecting

Everything secret lives in `~/.one-hub/` (change it with `ONEHUB_HOME`):
`google-credentials.json`, `google-web-credentials.json`, `gmail-tokens/` (the owner's, from
`link-gmail`), `users/<name>/gmail-tokens/` (each person's, from the web), `users.json` (password
hashes and invite hashes) and `oauth-store.json` (token hashes). Never commit or share them.
To disconnect, delete `gmail-tokens/` and remove "One Hub" at <https://myaccount.google.com/permissions>.

## Tests

`./mvnw test` (Windows: `.\mvnw.cmd test`) runs the unit tests: email building (including a check that a
subject line can't sneak in extra recipients), attachments, HTML, and `GmailService` against a fake Gmail
API (`FakeGmail`), which checks things like "trash never sends a permanent delete". `GmailUsersTest`,
`HubUsersTest` and `HubOAuthServiceTest` check that users can't see, pick or unlink each other's accounts,
that invites work once, and that removed users' tokens stop working.
