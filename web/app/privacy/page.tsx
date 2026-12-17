import type { Metadata } from "next";
import Link from "next/link";
import { Footer } from "@/components/Footer";

export const metadata: Metadata = { title: "Privacy policy · One For Many" };

const EMAIL = "mantt327@gmail.com";

export default function Privacy() {
  return (
    <>
      <main className="wrap doc">
        <p>
          <Link href="/">← One For Many</Link>
        </p>
        <h1>Privacy policy</h1>
        <p className="muted">Last updated 17 December 2026</p>

        <p>
          One For Many (its Google sign-in is named <b>OneFromMany</b>) is a personal, non-commercial project. It lets
          its owner and people they invite use Claude, an AI assistant, with one or more of their own Gmail accounts.
          This page explains what it accesses and what it does with it.
        </p>

        <h2>What we access</h2>
        <ul>
          <li>
            <b>Your Google account email address</b>, to know who you are when you sign in.
          </li>
          <li>
            <b>Your Gmail</b>, through the Gmail API, for the mailboxes you choose to link: reading and searching
            messages and attachments, listing and changing labels, creating drafts, sending mail, and moving mail to
            the trash and back. This only happens when you ask Claude to do it.
          </li>
        </ul>

        <h2>How we use it</h2>
        <ul>
          <li>Only to carry out what you ask Claude to do with your mail.</li>
          <li>Claude shows you a message before sending it. Mail is never permanently deleted.</li>
          <li>We don&rsquo;t use your data for advertising, and don&rsquo;t use it to train AI models.</li>
        </ul>

        <h2>What we store, and where</h2>
        <ul>
          <li>
            Google sign-in tokens for your linked mailboxes, the tags you give them, and your email address. These are
            kept only on the project&rsquo;s own private server, readable only by the service.
          </li>
          <li>
            Mail content isn&rsquo;t stored. It&rsquo;s fetched from Gmail when you ask and passed to Claude to answer you.
          </li>
          <li>This website keeps only a sign-in cookie in your browser. It doesn&rsquo;t hold your mail or your tokens.</li>
        </ul>

        <h2>Sharing</h2>
        <p>
          We never sell, rent or share your data with anyone. Mail you ask about goes to Claude (by Anthropic) only to
          answer your request, under your own Claude account.
        </p>
        <p>
          Our use of information received from Google APIs follows the{" "}
          <a href="https://developers.google.com/terms/api-services-user-data-policy">Google API Services User Data Policy</a>,
          including the Limited Use requirements.
        </p>

        <h2>Deleting your data</h2>
        <ul>
          <li>
            Unlink a mailbox on the <Link href="/dashboard">dashboard</Link>: its tokens are deleted from the server.
          </li>
          <li>
            Remove access any time at <a href="https://myaccount.google.com/permissions">your Google account permissions</a>.
          </li>
          <li>
            Or email <a href={`mailto:${EMAIL}`}>{EMAIL}</a> and we&rsquo;ll delete everything we keep about you.
          </li>
        </ul>

        <h2>Contact</h2>
        <p>
          Questions about this policy: <a href={`mailto:${EMAIL}`}>{EMAIL}</a>.
        </p>
      </main>
      <Footer />
    </>
  );
}
