"use client";

import { Suspense, useCallback, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import Link from "next/link";
import { Logo } from "@/components/Logo";
import { GmailCard } from "@/components/GmailCard";
import { PeopleCard } from "@/components/PeopleCard";
import { ConnectClaudeCard } from "@/components/ConnectClaudeCard";
import { hub, HubError, type Me } from "@/lib/hub";

function SignIn({ error }: { error?: string }) {
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState(error ?? "");
  const [password, setPassword] = useState("");
  const [joining, setJoining] = useState(false);

  async function start() {
    setBusy(true);
    setProblem("");
    try {
      const { url } = await hub.googleSignIn(joining ? password : undefined);
      window.location.assign(url);
    } catch (e) {
      setProblem((e as Error).message);
      setBusy(false);
    }
  }

  return (
    <div className="center">
      <div className="panel" style={{ textAlign: "center" }}>
        <Logo size={52} />
        <h1>Sign in to One For Many</h1>
        <p className="lead">Use your main Gmail. Google also asks to let the hub use that mailbox, so it&rsquo;s linked in the same step.</p>
        {problem && <p className="notice err">{problem}</p>}
        {joining && (
          <input
            className="field"
            style={{ width: "100%", marginBottom: 10 }}
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder="Hub password from the owner"
            aria-label="Hub password"
          />
        )}
        <button className="btn primary block" onClick={start} disabled={busy || (joining && !password)}>
          {busy ? "Opening Google…" : "Sign in with Google"}
        </button>
        <p className="fineprint">
          {joining ? (
            <>Type it once; after that, Google is enough.</>
          ) : (
            <>
              New here?{" "}
              <a href="#" onClick={(e) => { e.preventDefault(); setJoining(true); }}>
                I have a hub password
              </a>
              , or ask the owner to add your Gmail address.
            </>
          )}
        </p>
      </div>
    </div>
  );
}

function Dashboard() {
  const params = useSearchParams();
  const [me, setMe] = useState<Me | null>(null);
  const [state, setState] = useState<"loading" | "signed-out" | "ready" | "error">("loading");
  const [error, setError] = useState("");

  const load = useCallback(() => {
    hub.me().then(
      (m) => {
        setMe(m);
        setState("ready");
      },
      (e: HubError) => {
        if (e.status === 401) setState("signed-out");
        else {
          setError(e.message);
          setState("error");
        }
      },
    );
  }, []);

  useEffect(load, [load]);

  async function signOut() {
    await hub.logout().catch(() => undefined);
    setMe(null);
    setState("signed-out");
  }

  if (state === "loading") {
    return (
      <div className="center">
        <Logo size={48} />
      </div>
    );
  }
  if (state === "signed-out") return <SignIn />;
  if (state === "error" || !me) return <SignIn error={error} />;

  return (
    <>
      <header className="top">
        <Link className="brand" href="/">
          <Logo size={30} /> One For Many
        </Link>
        <div className="who">
          <span>{me.email}</span>
          <button className="btn small" onClick={signOut}>
            Sign out
          </button>
        </div>
      </header>
      <main className="wrap">
        <h1>Your accounts</h1>
        <p className="muted">Everything Claude can reach through One For Many.</p>
        {params.get("linked") && <p className="notice ok">Mailbox linked.</p>}
        <GmailCard />
        <ConnectClaudeCard mcpUrl={me.mcpUrl} email={me.email} />
        {me.owner && <PeopleCard />}
        <p className="muted small" style={{ marginTop: 28 }}>
          One Hub {me.version}
        </p>
      </main>
    </>
  );
}

export default function DashboardPage() {
  return (
    <Suspense>
      <Dashboard />
    </Suspense>
  );
}
