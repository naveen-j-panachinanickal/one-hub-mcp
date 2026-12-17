"use client";

import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { ClientMark, Logo } from "@/components/Logo";
import { hub, type ConnectRequest } from "@/lib/hub";

// The page Claude opens when you add One For Many as a connector. The hub
// redirects /authorize here; the buttons post back to the hub, which then asks
// Google who you are and returns you to Claude.
function Connect() {
  const params = useSearchParams();
  const requestId = params.get("request") ?? "";
  const [req, setReq] = useState<ConnectRequest | null>(null);
  const [error, setError] = useState("");
  const [signedInAs, setSignedInAs] = useState("");
  const [sending, setSending] = useState(false);

  useEffect(() => {
    if (!requestId) {
      setError("This page needs to be opened from Claude.");
      return;
    }
    hub.connectRequest(requestId).then(setReq, (e: Error) => setError(e.message));
    hub.me().then((me) => setSignedInAs(me.email), () => setSignedInAs(""));
  }, [requestId]);

  if (error) {
    return (
      <div className="panel" style={{ textAlign: "center" }}>
        <Logo size={48} />
        <h1>Couldn&rsquo;t connect</h1>
        <p className="notice err">{error}</p>
        <p className="muted small">Go back to Claude and choose Connect again.</p>
      </div>
    );
  }
  if (!req) {
    return (
      <div className="panel" style={{ textAlign: "center" }}>
        <Logo size={48} />
        <p className="muted">Loading…</p>
      </div>
    );
  }

  return (
    <div className="panel">
      <div className="pair">
        <ClientMark name={req.client} size={52} />
        <div className="dots" aria-hidden>
          <span />
          <span />
          <span />
        </div>
        <Logo size={52} />
      </div>
      <h1>
        {req.client} wants to connect to One For Many
      </h1>
      <p className="lead">
        {signedInAs ? (
          <>
            Your hub account is <b>{signedInAs}</b>.
          </>
        ) : (
          <>Sign in with Google using your main Gmail.</>
        )}
      </p>

      <div className="section-title">It will be able to</div>
      {req.apps.map((app) => (
        <div key={app.id}>
          {req.apps.length > 1 && <div className="app-name">{app.name}</div>}
          <ul className="checks">
            {app.permissions.map((p) => (
              <li key={p}>{p}</li>
            ))}
          </ul>
        </div>
      ))}

      <form method="post" action={req.approveUrl} onSubmit={() => setSending(true)}>
        <input type="hidden" name="request_id" value={requestId} />
        <div className="actions">
          <button className="btn" name="action" value="deny" disabled={sending}>
            Cancel
          </button>
          <button className="btn primary" name="action" value="approve" disabled={sending}>
            Continue with Google
          </button>
        </div>
      </form>
      <p className="fineprint">
        Next, Google asks you to pick an account, then you go back to <b>{req.returnsTo}</b>. Only continue if you started
        this from Claude. You can disconnect any time in Claude&rsquo;s Settings, Connectors.
      </p>
    </div>
  );
}

export default function ConnectPage() {
  return (
    <div className="center">
      <Suspense>
        <Connect />
      </Suspense>
    </div>
  );
}
