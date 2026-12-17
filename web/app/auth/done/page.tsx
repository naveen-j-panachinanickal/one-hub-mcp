"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import Link from "next/link";
import { Logo } from "@/components/Logo";
import { hub } from "@/lib/hub";

// Google sends people back to the hub, which sends them here with a one-time
// ticket. We trade it for the sign-in cookie, then open the dashboard.
function Finish() {
  const params = useSearchParams();
  const router = useRouter();
  const [error, setError] = useState("");

  useEffect(() => {
    const ticket = params.get("ticket");
    if (!ticket) {
      setError("This sign-in link is incomplete.");
      return;
    }
    hub
      .claim(ticket)
      .then(() => router.replace("/dashboard"))
      .catch((e: Error) => setError(e.message));
  }, [params, router]);

  return (
    <div className="panel" style={{ textAlign: "center" }}>
      <Logo size={48} />
      {error ? (
        <>
          <p className="notice err">{error}</p>
          <Link className="btn primary" href="/dashboard">
            Sign in again
          </Link>
        </>
      ) : (
        <p className="muted">Signing you in…</p>
      )}
    </div>
  );
}

export default function AuthDone() {
  return (
    <div className="center">
      <Suspense>
        <Finish />
      </Suspense>
    </div>
  );
}
