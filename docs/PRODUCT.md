# One Hub: product overview

One Hub is one custom connector for Claude that holds many apps. Gmail is the first app.
Each new app plugs into the same server, so Claude sees a single connector and can use the
apps together (for example: read a train-ticket email, then check its PNR with a railway tool).

Setup, commands and the tools list are in the [main README](../README.md). This page covers
status, the product path and the roadmap.

## Status (December 2026)

One Hub is a **working personal tool**, not yet a product. It runs on one PC, for one owner,
linked to one Gmail inbox, inside Claude Desktop. It already has:

- A repeatable way to add apps (one package per app, tools named `<app>_<action>`).
- Local (stdio) and remote (HTTP + OAuth for claude.ai) modes.
- A read-only switch, destructive-send marking, and secrets kept outside the repo.

## Google's rules for Gmail access

One Hub uses `gmail.modify` (or `gmail.readonly` in read-only mode). Google classes both as
**restricted** scopes ([Gmail scopes](https://developers.google.com/workspace/gmail/api/auth/scopes)).

| Situation | What Google requires |
| --- | --- |
| Testing mode with listed test users (today) | No review; sign-ins expire every 7 days ([source](https://developers.google.com/identity/protocols/oauth2)) |
| Personal use by people you know | No verification ([source](https://developers.google.com/identity/protocols/oauth2/production-readiness/restricted-scope-verification)) |
| Public app, unverified | Capped at 100 new users ([source](https://support.google.com/cloud/answer/7454865?hl=en)) |
| Public app whose server handles the mail | Verification plus a yearly CASA security assessment (reported at $15,000 to $75,000, [Nylas](https://www.nylas.com/blog/google-oauth-app-verification/)) |

## Product paths

| Path | Who runs the server | Google review | Fits |
| --- | --- | --- | --- |
| Personal tool (today) | You | None | Learning, own use |
| Open source, self-hosted | Each user, with their own Google project | None per user | Developers |
| Hosted service | The maintainer, in the cloud | Verification + yearly CASA | Non-technical users |

The recommended next step is the **open-source, self-hosted** path. Large hosted hubs
(Zapier MCP, Composio, Pipedream) already cover thousands of apps, so One Hub's edge is
local-first privacy, apps those hubs skip (regional and niche services), and tools that
combine apps on purpose.

## Roadmap

| Phase | Goal | Done when |
| --- | --- | --- |
| 1. Personal tool (now) | Daily use by the owner | Used weekly without fixes |
| 2. Second connector | Prove the hub idea with an app that has no Claude connector, plus one cross-app tool | Claude uses two apps in one request |
| 3. Phone access | claude.ai and mobile via a fixed address | Connector survives restarts |
| 4. Open-source release | Licence, releases, installer or Docker image, "add a connector" guide | Five outside people run it |
| 5. Hosted decision | Multi-user accounts, privacy policy, Google verification budget | Go or no-go on real demand |

## Security notes

- Secrets live in `~/.one-hub/` (Google client, Gmail tokens, hashed hub tokens, logs).
- Emails can carry prompt-injection text; keep send confirmations on and prefer read-only mode
  when you only need to read.
- HTTP mode is single-owner: one hub password, one Gmail account. Do not share it as-is.
