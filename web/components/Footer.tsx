import Link from "next/link";

export function Footer() {
  return (
    <footer className="foot">
      <Link href="/">Home</Link>
      <Link href="/privacy">Privacy policy</Link>
      <a href="mailto:mantt327@gmail.com">Contact</a>
    </footer>
  );
}
