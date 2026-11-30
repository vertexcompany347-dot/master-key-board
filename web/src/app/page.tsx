import Link from "next/link";
import { ShieldCheck, Smartphone, LockKeyhole, ArrowRight } from "lucide-react";

export default function HomePage() {
  return (
    <main className="mx-auto flex min-h-screen max-w-5xl flex-col justify-center px-6 py-16">
      <div className="rounded-3xl border border-slate-800 bg-slate-900/70 p-8 shadow-2xl md:p-12">
        <div className="mb-6 inline-flex items-center gap-2 rounded-full border border-indigo-500/30 bg-indigo-500/10 px-3.5 py-1.5 text-xs font-semibold text-indigo-300">
          <ShieldCheck className="h-4 w-4" />
          SmartKey Keyboard — Admin & Auth Portal
        </div>

        <h1 className="text-3xl font-bold tracking-tight text-white md:text-4xl">
          Admin-Managed Access &amp; One-Device Binding
        </h1>
        <p className="mt-4 max-w-2xl text-base leading-relaxed text-slate-300">
          SmartKey is a native Android Input Method Service (IME) keyboard APK with
          local-only 4-hour clipboard retention. This portal hosts the server-side
          authentication API and the authorized administrator dashboard.
        </p>

        <div className="mt-8 grid gap-4 md:grid-cols-3">
          <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-5">
            <LockKeyhole className="mb-3 h-5 w-5 text-indigo-400" />
            <h2 className="font-semibold text-white">No Self-Signup or Reset</h2>
            <p className="mt-1.5 text-sm text-slate-400">
              Only administrator-provisioned accounts can sign in. Password resets and
              account disabling are controlled solely by admins.
            </p>
          </div>

          <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-5">
            <Smartphone className="mb-3 h-5 w-5 text-cyan-400" />
            <h2 className="font-semibold text-white">Android Keystore Binding</h2>
            <p className="mt-1.5 text-sm text-slate-400">
              First sign-in binds the account to a non-exportable per-installation
              EC P-256 key. Reinstalls or device changes require an admin reset.
            </p>
          </div>

          <div className="rounded-2xl border border-slate-800 bg-slate-950/60 p-5">
            <ShieldCheck className="mb-3 h-5 w-5 text-emerald-400" />
            <h2 className="font-semibold text-white">Local Clipboard Privacy</h2>
            <p className="mt-1.5 text-sm text-slate-400">
              Clipboard entries, copied phone numbers, and typed keystrokes stay
              strictly on the Android device and are never uploaded here.
            </p>
          </div>
        </div>

        <div className="mt-8 flex flex-wrap items-center gap-4">
          <Link
            href="/admin"
            className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-5 py-3 text-sm font-semibold text-white transition hover:bg-indigo-500"
          >
            Open Admin Dashboard
            <ArrowRight className="h-4 w-4" />
          </Link>
          <span className="text-xs text-slate-400">
            Note: Vercel hosts the admin dashboard and auth API; install the native Android APK on your phone.
          </span>
        </div>
      </div>
    </main>
  );
}
