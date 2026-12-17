import type { NextConfig } from "next";

// The hub (the Java server). Set HUB_URL in Vercel's project settings.
const hub = (process.env.HUB_URL ?? "https://140-245-212-85.sslip.io").replace(/\/+$/, "");

const config: NextConfig = {
  // The browser only talks to this site. Calls to /api/hub/* are forwarded to the
  // hub's /api/*, so the sign-in cookie belongs to this site and no CORS is needed.
  async rewrites() {
    return [{ source: "/api/hub/:path*", destination: `${hub}/api/:path*` }];
  },
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Frame-Options", value: "DENY" },
          { key: "Referrer-Policy", value: "no-referrer" },
          { key: "X-Content-Type-Options", value: "nosniff" },
        ],
      },
    ];
  },
};

export default config;
