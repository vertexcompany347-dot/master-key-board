import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "SmartKey Admin Console",
  description:
    "Admin-managed user provisioning, one-device binding management, and authentication backend for SmartKey Keyboard.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="en">
      <body className="min-h-screen antialiased">{children}</body>
    </html>
  );
}
