"use client";

import { useCallback, useEffect, useState } from "react";
import { hub, type Person } from "@/lib/hub";

const day = (seconds: number) =>
  new Date(seconds * 1000).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });

// Owner only: who can use the hub.
export function PeopleCard() {
  const [people, setPeople] = useState<Person[] | null>(null);
  const [email, setEmail] = useState("");
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    hub.people().then(setPeople, (e: Error) => setError(e.message));
  }, []);
  useEffect(load, [load]);

  async function run(action: () => Promise<string>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      setNotice(await action());
      load();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const add = () =>
    run(async () => {
      const added = (await hub.addPerson(email)).email;
      setEmail("");
      return `Added ${added}. They can sign in with Google here. While the Google app is in testing, also add them as a test user in Google Cloud.`;
    });

  const remove = (who: string) => {
    if (!window.confirm(`Remove ${who}? This deletes their linked mailboxes from the hub and signs them out. Their mail itself is not touched.`)) return;
    run(async () => ((await hub.removePerson(who)).removed ? `Removed ${who}.` : `${who} wasn't on the hub.`));
  };

  return (
    <section className="card">
      <h2>
        People <span className="pill grey">owner only</span>
      </h2>
      <p className="muted small">People you add sign in with Google using their main Gmail and link their own mailboxes.</p>
      {notice && <p className="notice ok">{notice}</p>}
      {error && <p className="notice err">{error}</p>}
      <div className="rows">
        {people?.map((p) => (
          <div className="row" key={p.email}>
            <div className="grow">
              <div className="addr">{p.email}</div>
              <div className="muted small">{p.owner ? "Owner" : `Added ${day(p.added)}`}</div>
            </div>
            {!p.owner && (
              <button className="btn small danger" onClick={() => remove(p.email)} disabled={busy}>
                Remove
              </button>
            )}
          </div>
        ))}
        <form
          className="row"
          onSubmit={(e) => {
            e.preventDefault();
            add();
          }}
        >
          <input
            className="field grow"
            type="email"
            required
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="Friend's main Gmail"
            aria-label="Friend's main Gmail"
          />
          <button className="btn primary" disabled={busy}>
            Add person
          </button>
        </form>
      </div>
    </section>
  );
}
