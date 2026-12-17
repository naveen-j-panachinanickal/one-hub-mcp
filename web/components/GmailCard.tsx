"use client";

import { useCallback, useEffect, useState } from "react";
import { hub, splitTags, type Mailbox, type Mailboxes } from "@/lib/hub";

function MailboxRow({ box, onChanged }: { box: Mailbox; onChanged: (notice: string) => void }) {
  const [editing, setEditing] = useState(false);
  const [text, setText] = useState(box.tags.join(", "));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(action: () => Promise<string>) {
    setBusy(true);
    setError("");
    try {
      onChanged(await action());
      setEditing(false);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const saveTags = () =>
    run(async () => {
      const { tags } = await hub.setTags(box.id, splitTags(text));
      return `Tags for ${box.id}: ${tags.length ? tags.join(", ") : "none"}.`;
    });

  const unlink = () => {
    if (!window.confirm(`Unlink ${box.id}? Claude won't see this mailbox until you link it again. No mail is deleted.`)) return;
    run(async () => `Unlinked ${(await hub.unlink(box.id)).unlinked}.`);
  };

  const relink = () =>
    run(async () => {
      window.location.assign((await hub.linkGmail([])).url);
      return "";
    });

  return (
    <div className="row">
      <div className="grow">
        <div className="addr">{box.id}</div>
        {editing ? (
          <div className="inline" style={{ marginTop: 6 }}>
            <input
              className="field"
              value={text}
              onChange={(e) => setText(e.target.value)}
              placeholder="e.g. work, finance"
              list="tag-ideas"
              aria-label={`Tags for ${box.id}`}
            />
            <button className="btn small primary" onClick={saveTags} disabled={busy}>
              Save
            </button>
            <button className="btn small" onClick={() => setEditing(false)} disabled={busy}>
              Cancel
            </button>
          </div>
        ) : (
          <div className="tags">
            {box.tags.length ? box.tags.map((t) => <span key={t} className="pill">{t}</span>) : <span className="muted small">no tags</span>}
          </div>
        )}
        {!box.working && <div className="small" style={{ color: "var(--err)", marginTop: 4 }}>Not working: {box.problem}</div>}
        {error && <div className="small" style={{ color: "var(--err)", marginTop: 4 }}>{error}</div>}
      </div>
      <span className={`pill ${box.working ? "ok" : "err"}`}>{box.working ? "Working" : "Needs re-link"}</span>
      {!editing && (
        <div className="inline">
          <button className="btn small" onClick={() => setEditing(true)} disabled={busy}>
            Edit tags
          </button>
          <button className="btn small" onClick={relink} disabled={busy}>
            Re-link
          </button>
          <button className="btn small danger" onClick={unlink} disabled={busy}>
            Unlink
          </button>
        </div>
      )}
    </div>
  );
}

export function GmailCard() {
  const [data, setData] = useState<Mailboxes | null>(null);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [newTags, setNewTags] = useState("");
  const [linking, setLinking] = useState(false);

  const load = useCallback(() => {
    hub.mailboxes().then(setData, (e: Error) => setError(e.message));
  }, []);
  useEffect(load, [load]);

  async function linkAnother() {
    setLinking(true);
    setError("");
    try {
      window.location.assign((await hub.linkGmail(splitTags(newTags))).url);
    } catch (e) {
      setError((e as Error).message);
      setLinking(false);
    }
  }

  return (
    <section className="card">
      <h2>
        Gmail {data?.readOnly && <span className="pill grey">read-only</span>}
      </h2>
      <p className="muted small">
        Tags let you say &ldquo;send from work&rdquo;. The <b>primary</b> mailbox sends when you don&rsquo;t say which.
      </p>
      {notice && <p className="notice ok">{notice}</p>}
      {error && <p className="notice err">{error}</p>}
      {!data && !error && <p className="muted">Checking your mailboxes…</p>}
      {data && (
        <div className="rows">
          {data.mailboxes.length === 0 && <p className="muted">No mailbox linked yet.</p>}
          {data.mailboxes.map((b) => (
            <MailboxRow
              key={b.id}
              box={b}
              onChanged={(n) => {
                if (n) setNotice(n);
                load();
              }}
            />
          ))}
          <datalist id="tag-ideas">
            {data.suggestedTags.map((t) => (
              <option key={t} value={t} />
            ))}
          </datalist>
          {data.canLink && (
            <div className="row">
              <input
                className="field grow"
                value={newTags}
                onChange={(e) => setNewTags(e.target.value)}
                placeholder="Tags for the new mailbox, e.g. work"
                list="tag-ideas"
                aria-label="Tags for the new mailbox"
              />
              <button className="btn primary" onClick={linkAnother} disabled={linking}>
                {linking ? "Opening Google…" : "Link another Gmail"}
              </button>
            </div>
          )}
        </div>
      )}
    </section>
  );
}
