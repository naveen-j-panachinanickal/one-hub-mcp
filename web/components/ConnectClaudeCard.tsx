"use client";

import { useState } from "react";

export function ConnectClaudeCard({ mcpUrl, email }: { mcpUrl: string; email: string }) {
  const [copied, setCopied] = useState(false);

  async function copy() {
    await navigator.clipboard.writeText(mcpUrl);
    setCopied(true);
    setTimeout(() => setCopied(false), 1500);
  }

  return (
    <section className="card">
      <h2>Connect Claude</h2>
      <ol className="steps">
        <li>
          In Claude, open <b>Settings, Connectors</b> and choose <b>Add custom connector</b>.
        </li>
        <li>
          Name it <b>One For Many</b> and paste this URL:
          <div className="copy">
            <code>{mcpUrl}</code>
            <button className="btn small" onClick={copy}>
              {copied ? "Copied" : "Copy"}
            </button>
          </div>
        </li>
        <li>
          Click <b>Connect</b>, then <b>Continue with Google</b>, and pick <b>{email}</b>.
        </li>
        <li>Ask Claude, e.g. &ldquo;what&rsquo;s new in my inbox?&rdquo; or &ldquo;send this from work&rdquo;.</li>
      </ol>
    </section>
  );
}
