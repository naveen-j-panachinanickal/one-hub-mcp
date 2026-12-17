# One For Many web app

The website people see: the **dashboard** (your linked mailboxes, tags, the people on the hub)
and the **connect page** Claude opens when you add One For Many as a connector. It's a small
Next.js app meant for Vercel's free plan. The hub (the Java server in the folder above) still does
all sign-in and keeps every token; this app only shows pages and calls the hub's JSON API.

## How the two talk

```
Browser ──> this app (Vercel) ── /api/hub/*  ──forwarded──> hub /api/*   (JSON)
   │                                                          │
   └── Google sign-in ──> Google ──> hub /hub/google/callback ┘
                                        └─> back to this app with a one-time ticket
```

- `next.config.ts` forwards `/api/hub/*` to the hub (`HUB_URL`). To the browser it's one site, so
  the sign-in cookie belongs to this app and there's no CORS to set up.
- Signing in: the dashboard asks the hub for a Google link, Google returns to the hub, and the hub
  sends the browser to `/auth/done?ticket=...`. That page trades the ticket (single use, 2 minutes)
  for the session cookie. Google tokens never leave the hub.
- Connecting Claude: Claude opens the hub's `/authorize`, which redirects to `/connect?request=...`
  here. The page shows what Claude will be able to do; its buttons post straight back to the hub.
- Calls that change something send the session's CSRF token in the `X-CSRF-Token` header.

## Pages

| Path | What it is |
|---|---|
| `/` | Short intro with a link to the dashboard |
| `/dashboard` | Sign in with Google; mailboxes, tags, connect steps, people (owner) |
| `/connect` | The page Claude opens to connect |
| `/auth/done` | Finishes sign-in (trades the ticket) |

## Run it locally

```
cd web
npm install
HUB_URL=http://localhost:8787 npm run dev       # PowerShell: $env:HUB_URL="http://localhost:8787"; npm run dev
```

Start the hub with `ONEHUB_WEB_URL=http://localhost:3000` so it sends people here.

## Deploy on Vercel (free)

1. On vercel.com, **Add New, Project**, import the `one-hub-mcp` repository.
2. Set **Root Directory** to `web`. Vercel finds Next.js by itself.
3. Add the environment variable `HUB_URL` = your hub, e.g. `https://140-245-212-85.sslip.io`.
4. Deploy, and note the address (e.g. `https://one-for-many.vercel.app`).
5. Tell the hub about it: `deploy.ps1 -WebUrl https://one-for-many.vercel.app` (or set
   `ONEHUB_WEB_URL` in `/etc/one-hub.env` and restart).
