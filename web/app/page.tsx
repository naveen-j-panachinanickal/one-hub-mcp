import Link from "next/link";
import { Footer } from "@/components/Footer";

export default function Home() {
  return (
    <>
      <section className="hero">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src="/logo.png" width={96} height={96} alt="OneFromMany logo" style={{ borderRadius: 22 }} />
        <h1>One For Many</h1>
        <p>
          One Claude connector for all your accounts. Link your work, personal and finance Gmail once, then just ask
          Claude. Its Google sign-in appears as <b>OneFromMany</b>.
        </p>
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
          <h3>Private</h3>
          <p>A personal project for its owner and invited friends. Your mail and sign-ins stay on its own server.</p>
        </div>
      </section>
      <Footer />
    </>
  );
}
