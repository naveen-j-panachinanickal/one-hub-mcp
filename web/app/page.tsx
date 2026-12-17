import Link from "next/link";
import { Logo } from "@/components/Logo";

export default function Home() {
  return (
    <>
      <section className="hero">
        <Logo size={64} />
        <h1>One For Many</h1>
        <p>One Claude connector for all your accounts. Link your work, personal and finance Gmail once, then just ask Claude.</p>
        <p style={{ marginTop: 28 }}>
          <Link className="btn primary" href="/dashboard">
            Open your dashboard
          </Link>
        </p>
      </section>
      <section className="features">
        <div className="card">
          <h3>Many mailboxes</h3>
          <p>Search every linked inbox at once, or say &ldquo;send this from work&rdquo;.</p>
        </div>
        <div className="card">
          <h3>Safe by default</h3>
          <p>Claude shows you a mail before sending, and nothing is ever deleted for good.</p>
        </div>
        <div className="card">
          <h3>Yours</h3>
          <p>Runs on your own server. Your sign-ins never leave it.</p>
        </div>
      </section>
    </>
  );
}
