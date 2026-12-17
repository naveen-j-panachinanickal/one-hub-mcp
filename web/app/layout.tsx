import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "One For Many",
  description: "One Claude connector for all your accounts.",
  robots: { index: false, follow: false },
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
