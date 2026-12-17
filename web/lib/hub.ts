// Calls to the hub's JSON API. Everything goes through /api/hub/* on this site,
// which next.config.ts forwards to the hub.

export type App = { id: string; name: string; permissions: string[] };

export type Me = {
  email: string;
  owner: boolean;
  csrf: string;
  mcpUrl: string;
  version: string;
  apps: App[];
};

export type Mailbox = { id: string; email: string | null; tags: string[]; working: boolean; problem: string | null };

export type Mailboxes = { mailboxes: Mailbox[]; suggestedTags: string[]; canLink: boolean; readOnly: boolean };

export type Person = { email: string; owner: boolean; added: number };

export type People = { people: Person[]; joinPasswordSet: boolean };

export type ConnectRequest = {
  client: string;
  returnsTo: string;
  approveUrl: string;
  joinPasswordSet: boolean;
  apps: App[];
};

/** An error the hub explained, e.g. "Please sign in again." */
export class HubError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

let csrf = "";

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (method !== "GET" && csrf) headers["X-CSRF-Token"] = csrf;
  let res: Response;
  try {
    res = await fetch(`/api/hub${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      credentials: "same-origin",
      cache: "no-store",
    });
  } catch {
    throw new HubError(0, "Can't reach the hub right now. Is the server running?");
  }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new HubError(res.status, data.error ?? `The hub answered ${res.status}.`);
  return data as T;
}

export const hub = {
  /** Who is signed in. Throws a 401 HubError when nobody is. */
  async me(): Promise<Me> {
    const me = await call<Me>("GET", "/me");
    csrf = me.csrf;
    return me;
  },
  /** Someone new passes the shared hub password the owner gave them. */
  googleSignIn: (password?: string) => call<{ url: string }>("POST", "/session/google", { password: password ?? "" }),
  claim: (ticket: string) => call<{ ok: boolean }>("POST", "/session/claim", { ticket }),
  logout: () => call<{ ok: boolean }>("POST", "/session/logout"),

  people: () => call<People>("GET", "/users"),
  setJoinPassword: (password: string) =>
    call<{ joinPasswordSet: boolean }>("POST", "/users/password", { password }),
  addPerson: (email: string) => call<{ email: string }>("POST", "/users", { email }),
  removePerson: (email: string) => call<{ removed: boolean }>("DELETE", `/users/${encodeURIComponent(email)}`),

  mailboxes: () => call<Mailboxes>("GET", "/gmail/mailboxes"),
  linkGmail: (tags: string[]) => call<{ url: string }>("POST", "/gmail/link", { tags }),
  setTags: (id: string, tags: string[]) =>
    call<{ tags: string[] }>("PUT", `/gmail/mailboxes/${encodeURIComponent(id)}/tags`, { tags }),
  unlink: (id: string) => call<{ unlinked: string }>("DELETE", `/gmail/mailboxes/${encodeURIComponent(id)}`),

  connectRequest: (id: string) => call<ConnectRequest>("GET", `/connect/${encodeURIComponent(id)}`),
};

/** "work, finance" -> ["work", "finance"] */
export function splitTags(text: string): string[] {
  return text
    .split(/[,\s]+/)
    .map((t) => t.trim().toLowerCase())
    .filter(Boolean);
}
