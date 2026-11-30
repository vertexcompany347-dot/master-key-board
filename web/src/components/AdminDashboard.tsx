"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import {
  onAuthStateChanged,
  signInWithEmailAndPassword,
  signOut,
  type User as FirebaseUser,
} from "firebase/auth";
import {
  AlertTriangle,
  Check,
  Copy,
  History,
  KeyRound,
  LogOut,
  Plus,
  RefreshCw,
  Search,
  ShieldAlert,
  ShieldCheck,
  Smartphone,
  Trash2,
  Unlink,
  UserCheck,
  UserX,
  X,
} from "lucide-react";
import {
  getFirebaseClientAuth,
  isFirebaseClientConfigured,
} from "@/lib/client/firebase-client";
import type {
  AppSessionPublicSummary,
  AppUserPublicSummary,
  AuditLogRecord,
} from "@/lib/server/types";

type StatusFilter = "all" | "active" | "disabled";

interface OneTimeCredentialModalState {
  title: string;
  email: string;
  password: string;
  note: string;
}

interface UserHistoryModalState {
  user: AppUserPublicSummary;
  sessions: AppSessionPublicSummary[];
  auditLogs: AuditLogRecord[];
}

function formatDate(ms: number | null): string {
  if (!ms) return "—";
  return new Date(ms).toLocaleString();
}

function shortHash(hash: string | null): string {
  if (!hash) return "—";
  return `${hash.slice(0, 12)}…`;
}

export default function AdminDashboard() {
  const firebaseReady = isFirebaseClientConfigured();

  const [authLoading, setAuthLoading] = useState(true);
  const [firebaseUser, setFirebaseUser] = useState<FirebaseUser | null>(null);
  const [adminVerified, setAdminVerified] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);

  const [loginEmail, setLoginEmail] = useState("");
  const [loginPassword, setLoginPassword] = useState("");
  const [signingIn, setSigningIn] = useState(false);

  const [users, setUsers] = useState<AppUserPublicSummary[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogRecord[]>([]);
  const [activeTab, setActiveTab] = useState<"users" | "audit">("users");
  const [loadingData, setLoadingData] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [actionSuccess, setActionSuccess] = useState<string | null>(null);

  const [searchQuery, setSearchQuery] = useState("");
  const [statusFilter, setStatusFilter] = useState<StatusFilter>("all");

  // Create user modal
  const [showCreateModal, setShowCreateModal] = useState(false);
  const [createEmail, setCreateEmail] = useState("");
  const [createDisplayName, setCreateDisplayName] = useState("");
  const [createGeneratePw, setCreateGeneratePw] = useState(true);
  const [createManualPw, setCreateManualPw] = useState("");
  const [submittingCreate, setSubmittingCreate] = useState(false);

  // Reset password modal
  const [resetPwUser, setResetPwUser] = useState<AppUserPublicSummary | null>(null);
  const [resetGeneratePw, setResetGeneratePw] = useState(true);
  const [resetManualPw, setResetManualPw] = useState("");
  const [submittingResetPw, setSubmittingResetPw] = useState(false);

  // One-time credential modal
  const [credentialModal, setCredentialModal] =
    useState<OneTimeCredentialModalState | null>(null);
  const [copiedCreds, setCopiedCreds] = useState(false);

  // History modal
  const [historyModal, setHistoryModal] = useState<UserHistoryModalState | null>(null);
  const [loadingHistory, setLoadingHistory] = useState(false);

  // Busy user row ID
  const [busyUserId, setBusyUserId] = useState<string | null>(null);

  const apiFetch = useCallback(
    async <T,>(path: string, init?: RequestInit): Promise<T> => {
      if (!firebaseUser) {
        throw new Error("Not signed in.");
      }
      const token = await firebaseUser.getIdToken();
      const res = await fetch(path, {
        ...init,
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${token}`,
          ...(init?.headers ?? {}),
        },
      });
      const json = (await res.json().catch(() => ({}))) as T & {
        error?: string;
        message?: string;
      };
      if (!res.ok) {
        throw new Error(json.message || `Request failed (${res.status})`);
      }
      return json;
    },
    [firebaseUser]
  );

  const loadDashboardData = useCallback(async () => {
    if (!firebaseUser || !adminVerified) return;
    setLoadingData(true);
    setActionError(null);
    try {
      const [usersRes, auditRes] = await Promise.all([
        apiFetch<{ users: AppUserPublicSummary[] }>("/api/admin/users"),
        apiFetch<{ logs: AuditLogRecord[] }>("/api/admin/audit?limit=80"),
      ]);
      setUsers(usersRes.users);
      setAuditLogs(auditRes.logs);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to load data.");
    } finally {
      setLoadingData(false);
    }
  }, [adminVerified, apiFetch, firebaseUser]);

  useEffect(() => {
    if (!firebaseReady) {
      setAuthLoading(false);
      return;
    }
    const auth = getFirebaseClientAuth();
    const unsub = onAuthStateChanged(auth, async (user) => {
      setFirebaseUser(user);
      setAdminVerified(false);
      setAuthError(null);
      if (!user) {
        setAuthLoading(false);
        return;
      }
      try {
        const token = await user.getIdToken();
        const res = await fetch("/api/admin/me", {
          headers: { Authorization: `Bearer ${token}` },
        });
        if (!res.ok) {
          const body = (await res.json().catch(() => ({}))) as { message?: string };
          await signOut(auth);
          setFirebaseUser(null);
          setAdminVerified(false);
          setAuthError(
            body.message ||
              "This Firebase account does not have server-assigned admin privileges."
          );
        } else {
          setAdminVerified(true);
        }
      } catch {
        setAuthError("Unable to verify admin privileges with server.");
      } finally {
        setAuthLoading(false);
      }
    });
    return () => unsub();
  }, [firebaseReady]);

  useEffect(() => {
    if (adminVerified) {
      void loadDashboardData();
    }
  }, [adminVerified, loadDashboardData]);

  const handleAdminSignIn = async (e: React.FormEvent) => {
    e.preventDefault();
    setAuthError(null);
    setSigningIn(true);
    try {
      const auth = getFirebaseClientAuth();
      await signInWithEmailAndPassword(auth, loginEmail.trim(), loginPassword);
      setLoginPassword("");
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : "Admin sign-in failed.");
    } finally {
      setSigningIn(false);
    }
  };

  const handleAdminSignOut = async () => {
    const auth = getFirebaseClientAuth();
    await signOut(auth);
    setUsers([]);
    setAuditLogs([]);
    setAdminVerified(false);
  };

  const handleCreateUser = async (e: React.FormEvent) => {
    e.preventDefault();
    setActionError(null);
    setSubmittingCreate(true);
    try {
      const res = await apiFetch<{
        user: AppUserPublicSummary;
        issuedPassword: string;
      }>("/api/admin/users", {
        method: "POST",
        body: JSON.stringify({
          email: createEmail.trim(),
          displayName: createDisplayName.trim(),
          generatePassword: createGeneratePw,
          password: createGeneratePw ? undefined : createManualPw,
        }),
      });
      setShowCreateModal(false);
      setCreateEmail("");
      setCreateDisplayName("");
      setCreateManualPw("");
      setCopiedCreds(false);
      setCredentialModal({
        title: "Account Created — Save Credentials Now",
        email: res.user.email,
        password: res.issuedPassword,
        note: "This password is shown once only and cannot be retrieved later. Share it securely with the user.",
      });
      await loadDashboardData();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to create user.");
    } finally {
      setSubmittingCreate(false);
    }
  };

  const handleResetPassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!resetPwUser) return;
    setActionError(null);
    setSubmittingResetPw(true);
    try {
      const res = await apiFetch<{
        user: AppUserPublicSummary;
        issuedPassword: string;
        revokedSessions: number;
      }>(`/api/admin/users/${resetPwUser.id}/reset-password`, {
        method: "POST",
        body: JSON.stringify({
          generatePassword: resetGeneratePw,
          password: resetGeneratePw ? undefined : resetManualPw,
        }),
      });
      setResetPwUser(null);
      setResetManualPw("");
      setCopiedCreds(false);
      setCredentialModal({
        title: "Password Reset — Share New Password",
        email: res.user.email,
        password: res.issuedPassword,
        note: `Revoked ${res.revokedSessions} active session(s). This new password is shown once only.`,
      });
      await loadDashboardData();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to reset password.");
    } finally {
      setSubmittingResetPw(false);
    }
  };

  const handleToggleStatus = async (user: AppUserPublicSummary) => {
    const nextStatus = user.status === "active" ? "disabled" : "active";
    if (
      nextStatus === "disabled" &&
      !window.confirm(
        `Disable ${user.email}? Active sessions will be revoked and online checks will lock the keyboard.`
      )
    ) {
      return;
    }
    setBusyUserId(user.id);
    setActionError(null);
    setActionSuccess(null);
    try {
      await apiFetch(`/api/admin/users/${user.id}`, {
        method: "PATCH",
        body: JSON.stringify({ status: nextStatus }),
      });
      setActionSuccess(
        nextStatus === "disabled"
          ? `Disabled ${user.email} and revoked active sessions.`
          : `Re-enabled ${user.email}.`
      );
      await loadDashboardData();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Status update failed.");
    } finally {
      setBusyUserId(null);
    }
  };

  const handleResetDeviceBinding = async (user: AppUserPublicSummary) => {
    if (
      !window.confirm(
        `Release device binding for ${user.email}? Their current installation session will be revoked and the next sign-in will bind a new Android installation.`
      )
    ) {
      return;
    }
    setBusyUserId(user.id);
    setActionError(null);
    setActionSuccess(null);
    try {
      const res = await apiFetch<{ revokedSessions: number }>(
        `/api/admin/users/${user.id}/reset-device`,
        { method: "POST" }
      );
      setActionSuccess(
        `Released device binding for ${user.email} (revoked ${res.revokedSessions} session(s)).`
      );
      await loadDashboardData();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to reset device binding.");
    } finally {
      setBusyUserId(null);
    }
  };

  const handleDeleteUser = async (user: AppUserPublicSummary) => {
    if (
      !window.confirm(
        `Permanently delete ${user.email}? This deletes the account and all sessions.`
      )
    ) {
      return;
    }
    setBusyUserId(user.id);
    setActionError(null);
    setActionSuccess(null);
    try {
      await apiFetch(`/api/admin/users/${user.id}`, { method: "DELETE" });
      setActionSuccess(`Deleted user ${user.email}.`);
      await loadDashboardData();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to delete user.");
    } finally {
      setBusyUserId(null);
    }
  };

  const handleOpenHistory = async (user: AppUserPublicSummary) => {
    setLoadingHistory(true);
    setActionError(null);
    try {
      const res = await apiFetch<UserHistoryModalState>(
        `/api/admin/users/${user.id}/history`
      );
      setHistoryModal(res);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to load user history.");
    } finally {
      setLoadingHistory(false);
    }
  };

  const filteredUsers = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return users.filter((u) => {
      if (statusFilter !== "all" && u.status !== statusFilter) return false;
      if (!q) return true;
      return (
        u.email.toLowerCase().includes(q) ||
        u.displayName.toLowerCase().includes(q) ||
        (u.boundDeviceLabel?.toLowerCase().includes(q) ?? false) ||
        (u.boundDeviceKeyHash?.toLowerCase().includes(q) ?? false)
      );
    });
  }, [searchQuery, statusFilter, users]);

  const stats = useMemo(() => {
    return {
      total: users.length,
      active: users.filter((u) => u.status === "active").length,
      disabled: users.filter((u) => u.status === "disabled").length,
      bound: users.filter((u) => u.isDeviceBound).length,
    };
  }, [users]);

  if (!firebaseReady) {
    return (
      <div className="mx-auto max-w-2xl px-6 py-16">
        <div className="rounded-2xl border border-amber-500/40 bg-amber-500/10 p-6 text-amber-200">
          <div className="flex items-center gap-2 font-semibold">
            <AlertTriangle className="h-5 w-5" />
            Firebase Configuration Required
          </div>
          <p className="mt-2 text-sm text-amber-100/90">
            Configure <code className="rounded bg-black/40 px-1.5 py-0.5">NEXT_PUBLIC_FIREBASE_*</code>{" "}
            and server-side Firebase Admin environment variables in Vercel or{" "}
            <code className="rounded bg-black/40 px-1.5 py-0.5">web/.env.local</code>{" "}
            using <code className="rounded bg-black/40 px-1.5 py-0.5">web/.env.example</code>{" "}
            as a template.
          </p>
        </div>
      </div>
    );
  }

  if (authLoading) {
    return (
      <div className="flex min-h-screen items-center justify-center text-slate-400">
        Verifying administrator session…
      </div>
    );
  }

  if (!firebaseUser || !adminVerified) {
    return (
      <div className="mx-auto flex min-h-screen max-w-md flex-col justify-center px-6 py-12">
        <div className="rounded-2xl border border-slate-800 bg-slate-900/90 p-7 shadow-xl">
          <div className="mb-4 flex items-center gap-2.5">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-600/20 text-indigo-400">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-lg font-bold text-white">SmartKey Admin Login</h1>
              <p className="text-xs text-slate-400">
                Authorized administrators only (Firebase Auth)
              </p>
            </div>
          </div>

          {authError && (
            <div className="mb-4 rounded-xl border border-rose-500/40 bg-rose-500/10 p-3 text-sm text-rose-200">
              {authError}
            </div>
          )}

          <form onSubmit={handleAdminSignIn} className="space-y-4">
            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Admin Email
              </label>
              <input
                type="email"
                required
                value={loginEmail}
                onChange={(e) => setLoginEmail(e.target.value)}
                placeholder="admin@company.com"
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white outline-none focus:border-indigo-500"
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Password
              </label>
              <input
                type="password"
                required
                value={loginPassword}
                onChange={(e) => setLoginPassword(e.target.value)}
                placeholder="••••••••••••"
                className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-sm text-white outline-none focus:border-indigo-500"
              />
            </div>

            <button
              type="submit"
              disabled={signingIn}
              className="w-full rounded-xl bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-indigo-500 disabled:opacity-60"
            >
              {signingIn ? "Signing in…" : "Sign In as Admin"}
            </button>
          </form>

          <p className="mt-5 text-xs leading-relaxed text-slate-500">
            Admin accounts cannot be created via public signup. Use{" "}
            <code className="text-slate-400">npm run bootstrap:admin</code> with server
            credentials to assign the <code className="text-slate-400">admin: true</code>{" "}
            custom claim.
          </p>
        </div>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:px-8">
      {/* Header */}
      <header className="mb-6 flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-slate-800 bg-slate-900/80 px-5 py-4">
        <div className="flex items-center gap-3">
          <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-600/20 text-indigo-400">
            <ShieldCheck className="h-5 w-5" />
          </div>
          <div>
            <h1 className="text-lg font-bold text-white">SmartKey Admin Console</h1>
            <p className="text-xs text-slate-400">
              Signed in as <span className="text-slate-200">{firebaseUser.email}</span> • Local
              clipboard &amp; keystrokes are never stored here
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={() => void loadDashboardData()}
            disabled={loadingData}
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loadingData ? "animate-spin" : ""}`} />
            Refresh
          </button>

          <button
            type="button"
            onClick={() => {
              setActionError(null);
              setShowCreateModal(true);
            }}
            className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-indigo-500"
          >
            <Plus className="h-4 w-4" />
            Create User
          </button>

          <button
            type="button"
            onClick={() => void handleAdminSignOut()}
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
          >
            <LogOut className="h-3.5 w-3.5" />
            Sign Out
          </button>
        </div>
      </header>

      {/* Summary Cards */}
      <section className="mb-6 grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Total Users</div>
          <div className="mt-1 text-2xl font-bold text-white">{stats.total}</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Active</div>
          <div className="mt-1 text-2xl font-bold text-emerald-400">{stats.active}</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Disabled</div>
          <div className="mt-1 text-2xl font-bold text-rose-400">{stats.disabled}</div>
        </div>
        <div className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4">
          <div className="text-xs text-slate-400">Bound Devices</div>
          <div className="mt-1 text-2xl font-bold text-cyan-400">{stats.bound}</div>
        </div>
      </section>

      {/* Alerts */}
      {actionError && (
        <div className="mb-4 flex items-center justify-between rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-sm text-rose-200">
          <span className="flex items-center gap-2">
            <ShieldAlert className="h-4 w-4 shrink-0" />
            {actionError}
          </span>
          <button onClick={() => setActionError(null)} className="text-rose-300 hover:text-white">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {actionSuccess && (
        <div className="mb-4 flex items-center justify-between rounded-xl border border-emerald-500/40 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-200">
          <span className="flex items-center gap-2">
            <Check className="h-4 w-4 shrink-0" />
            {actionSuccess}
          </span>
          <button
            onClick={() => setActionSuccess(null)}
            className="text-emerald-300 hover:text-white"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* Navigation Tabs */}
      <div className="mb-4 flex items-center gap-2">
        <button
          type="button"
          onClick={() => setActiveTab("users")}
          className={`rounded-xl px-4 py-2 text-xs font-semibold transition ${
            activeTab === "users"
              ? "bg-indigo-600 text-white"
              : "border border-slate-800 bg-slate-900 text-slate-400 hover:text-white"
          }`}
        >
          User Accounts ({users.length})
        </button>
        <button
          type="button"
          onClick={() => setActiveTab("audit")}
          className={`rounded-xl px-4 py-2 text-xs font-semibold transition ${
            activeTab === "audit"
              ? "bg-indigo-600 text-white"
              : "border border-slate-800 bg-slate-900 text-slate-400 hover:text-white"
          }`}
        >
          Management &amp; Auth Audit Log ({auditLogs.length})
        </button>
      </div>

      {activeTab === "users" ? (
        <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 sm:p-5">
          {/* Search + Status Filter */}
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <div className="relative min-w-[240px] flex-1">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Search by email, name, device model, or key hash…"
                className="w-full rounded-xl border border-slate-700 bg-slate-950 py-2 pl-9 pr-3 text-sm text-white outline-none focus:border-indigo-500"
              />
            </div>

            <div className="flex items-center gap-1.5 rounded-xl border border-slate-800 bg-slate-950 p-1">
              {(["all", "active", "disabled"] as const).map((status) => (
                <button
                  key={status}
                  type="button"
                  onClick={() => setStatusFilter(status)}
                  className={`rounded-lg px-3 py-1.5 text-xs font-medium capitalize transition ${
                    statusFilter === status
                      ? "bg-slate-800 text-white"
                      : "text-slate-400 hover:text-white"
                  }`}
                >
                  {status}
                </button>
              ))}
            </div>
          </div>

          {filteredUsers.length === 0 ? (
            <div className="rounded-xl border border-dashed border-slate-800 py-12 text-center text-sm text-slate-400">
              {users.length === 0
                ? "No app users yet. Click “Create User” to issue the first account."
                : "No users match the current search/filter."}
            </div>
          ) : (
            <div className="space-y-3">
              {filteredUsers.map((user) => {
                const isBusy = busyUserId === user.id;
                return (
                  <div
                    key={user.id}
                    className="flex flex-col justify-between gap-4 rounded-xl border border-slate-800 bg-slate-950/70 p-4 lg:flex-row lg:items-center"
                  >
                    <div className="space-y-1.5">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-semibold text-white">{user.email}</span>
                        <span className="text-xs text-slate-400">({user.displayName})</span>
                        <span
                          className={`rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                            user.status === "active"
                              ? "bg-emerald-500/15 text-emerald-300"
                              : "bg-rose-500/15 text-rose-300"
                          }`}
                        >
                          {user.status === "active" ? "Active" : "Disabled"}
                        </span>
                        {user.activeSessionCount > 0 && (
                          <span className="rounded-full bg-indigo-500/15 px-2.5 py-0.5 text-[11px] font-medium text-indigo-300">
                            {user.activeSessionCount} active session
                          </span>
                        )}
                      </div>

                      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-400">
                        <span className="inline-flex items-center gap-1">
                          <Smartphone className="h-3.5 w-3.5 text-cyan-400" />
                          {user.isDeviceBound ? (
                            <>
                              <span className="text-cyan-300">Bound</span>
                              <span>• {user.boundDeviceLabel || "Android device"}</span>
                              <code className="rounded bg-slate-900 px-1.5 py-0.5 text-[11px] text-slate-300">
                                {shortHash(user.boundDeviceKeyHash)}
                              </code>
                            </>
                          ) : (
                            <span className="text-amber-300">Unbound (binds on first sign-in)</span>
                          )}
                        </span>
                        <span>Last login: {formatDate(user.lastLoginAtMs)}</span>
                        <span>Last online check: {formatDate(user.lastSeenAtMs)}</span>
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => {
                          setResetPwUser(user);
                          setResetGeneratePw(true);
                          setResetManualPw("");
                        }}
                        className="inline-flex items-center gap-1 rounded-lg border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-50"
                      >
                        <KeyRound className="h-3.5 w-3.5 text-amber-400" />
                        Reset Password
                      </button>

                      {user.isDeviceBound && (
                        <button
                          type="button"
                          disabled={isBusy}
                          onClick={() => void handleResetDeviceBinding(user)}
                          className="inline-flex items-center gap-1 rounded-lg border border-cyan-500/30 bg-cyan-500/10 px-2.5 py-1.5 text-xs font-medium text-cyan-200 hover:bg-cyan-500/20 disabled:opacity-50"
                        >
                          <Unlink className="h-3.5 w-3.5" />
                          Reset Device
                        </button>
                      )}

                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => void handleToggleStatus(user)}
                        className={`inline-flex items-center gap-1 rounded-lg border px-2.5 py-1.5 text-xs font-medium disabled:opacity-50 ${
                          user.status === "active"
                            ? "border-rose-500/30 bg-rose-500/10 text-rose-200 hover:bg-rose-500/20"
                            : "border-emerald-500/30 bg-emerald-500/10 text-emerald-200 hover:bg-emerald-500/20"
                        }`}
                      >
                        {user.status === "active" ? (
                          <>
                            <UserX className="h-3.5 w-3.5" />
                            Disable
                          </>
                        ) : (
                          <>
                            <UserCheck className="h-3.5 w-3.5" />
                            Enable
                          </>
                        )}
                      </button>

                      <button
                        type="button"
                        disabled={isBusy || loadingHistory}
                        onClick={() => void handleOpenHistory(user)}
                        className="inline-flex items-center gap-1 rounded-lg border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-50"
                      >
                        <History className="h-3.5 w-3.5 text-indigo-400" />
                        History
                      </button>

                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => void handleDeleteUser(user)}
                        title="Delete user"
                        className="inline-flex items-center gap-1 rounded-lg border border-slate-800 bg-slate-900 px-2.5 py-1.5 text-xs font-medium text-rose-400 hover:border-rose-500/40 hover:bg-rose-500/10 disabled:opacity-50"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      ) : (
        <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 sm:p-5">
          {auditLogs.length === 0 ? (
            <div className="py-10 text-center text-sm text-slate-400">
              No audit events recorded yet.
            </div>
          ) : (
            <div className="space-y-2">
              {auditLogs.map((log) => (
                <div
                  key={log.id}
                  className="flex flex-col justify-between gap-2 rounded-xl border border-slate-800 bg-slate-950/70 px-4 py-3 text-xs sm:flex-row sm:items-center"
                >
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="rounded bg-slate-800 px-2 py-0.5 font-mono text-[11px] font-semibold text-indigo-300">
                        {log.eventType}
                      </span>
                      {log.targetEmail && (
                        <span className="font-medium text-white">{log.targetEmail}</span>
                      )}
                      {log.deviceKeyHash && (
                        <code className="rounded bg-slate-900 px-1.5 py-0.5 text-[11px] text-cyan-300">
                          key:{shortHash(log.deviceKeyHash)}
                        </code>
                      )}
                    </div>
                    <p className="mt-1 text-slate-400">{log.details}</p>
                  </div>
                  <div className="shrink-0 text-right text-slate-500">
                    <div>{formatDate(log.createdAtMs)}</div>
                    <div>Actor: {log.actorId || log.actorType}</div>
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Create User Modal */}
      {showCreateModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-700 bg-slate-900 p-6 shadow-2xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-base font-bold text-white">Create App User Account</h2>
              <button
                onClick={() => setShowCreateModal(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <form onSubmit={handleCreateUser} className="space-y-4">
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-300">
                  Login ID / Email *
                </label>
                <input
                  type="email"
                  required
                  value={createEmail}
                  onChange={(e) => setCreateEmail(e.target.value)}
                  placeholder="agent01@yourteam.com"
                  className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white outline-none focus:border-indigo-500"
                />
              </div>

              <div>
                <label className="mb-1 block text-xs font-medium text-slate-300">
                  Display Name (optional)
                </label>
                <input
                  type="text"
                  value={createDisplayName}
                  onChange={(e) => setCreateDisplayName(e.target.value)}
                  placeholder="Agent 01"
                  className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white outline-none focus:border-indigo-500"
                />
              </div>

              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <label className="flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-200">
                  <input
                    type="checkbox"
                    checked={createGeneratePw}
                    onChange={(e) => setCreateGeneratePw(e.target.checked)}
                    className="rounded border-slate-600"
                  />
                  Generate secure random password automatically (recommended)
                </label>

                {!createGeneratePw && (
                  <div className="mt-3">
                    <label className="mb-1 block text-xs text-slate-400">
                      Password (min 8 characters)
                    </label>
                    <input
                      type="text"
                      required
                      minLength={8}
                      value={createManualPw}
                      onChange={(e) => setCreateManualPw(e.target.value)}
                      placeholder="Enter initial password"
                      className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-white outline-none focus:border-indigo-500"
                    />
                  </div>
                )}
              </div>

              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setShowCreateModal(false)}
                  className="rounded-xl border border-slate-700 px-4 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={submittingCreate}
                  className="rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white hover:bg-indigo-500 disabled:opacity-60"
                >
                  {submittingCreate ? "Creating…" : "Create User"}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Reset Password Modal */}
      {resetPwUser && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-700 bg-slate-900 p-6 shadow-2xl">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-base font-bold text-white">
                Reset Password: {resetPwUser.email}
              </h2>
              <button
                onClick={() => setResetPwUser(null)}
                className="text-slate-400 hover:text-white"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <form onSubmit={handleResetPassword} className="space-y-4">
              <p className="text-xs text-slate-400">
                Existing active sessions for this user will be revoked immediately. Device
                binding remains intact unless separately reset.
              </p>

              <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-3">
                <label className="flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-200">
                  <input
                    type="checkbox"
                    checked={resetGeneratePw}
                    onChange={(e) => setResetGeneratePw(e.target.checked)}
                    className="rounded border-slate-600"
                  />
                  Generate secure random password
                </label>

                {!resetGeneratePw && (
                  <div className="mt-3">
                    <label className="mb-1 block text-xs text-slate-400">
                      New Password (min 8 characters)
                    </label>
                    <input
                      type="text"
                      required
                      minLength={8}
                      value={resetManualPw}
                      onChange={(e) => setResetManualPw(e.target.value)}
                      placeholder="Enter new password"
                      className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-white outline-none focus:border-indigo-500"
                    />
                  </div>
                )}
              </div>

              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setResetPwUser(null)}
                  className="rounded-xl border border-slate-700 px-4 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={submittingResetPw}
                  className="rounded-xl bg-amber-600 px-4 py-2 text-xs font-semibold text-white hover:bg-amber-500 disabled:opacity-60"
                >
                  {submittingResetPw ? "Resetting…" : "Set New Password"}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* One-Time Password Display Modal */}
      {credentialModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4">
          <div className="w-full max-w-md rounded-2xl border border-emerald-500/40 bg-slate-900 p-6 shadow-2xl">
            <h2 className="text-base font-bold text-white">{credentialModal.title}</h2>
            <p className="mt-2 text-xs leading-relaxed text-amber-300">
              {credentialModal.note}
            </p>

            <div className="mt-4 space-y-2.5 rounded-xl border border-slate-800 bg-slate-950 p-4 text-sm">
              <div>
                <div className="text-[11px] uppercase tracking-wide text-slate-400">
                  Login ID
                </div>
                <div className="font-mono text-white">{credentialModal.email}</div>
              </div>
              <div>
                <div className="text-[11px] uppercase tracking-wide text-slate-400">
                  One-Time Password
                </div>
                <div className="select-all font-mono text-base font-bold text-emerald-400">
                  {credentialModal.password}
                </div>
              </div>
            </div>

            <div className="mt-5 flex items-center justify-between gap-2">
              <button
                type="button"
                onClick={async () => {
                  await navigator.clipboard.writeText(
                    `Login ID: ${credentialModal.email}\nPassword: ${credentialModal.password}`
                  );
                  setCopiedCreds(true);
                }}
                className="inline-flex items-center gap-1.5 rounded-xl border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-white hover:bg-slate-700"
              >
                {copiedCreds ? (
                  <>
                    <Check className="h-4 w-4 text-emerald-400" />
                    Copied!
                  </>
                ) : (
                  <>
                    <Copy className="h-4 w-4" />
                    Copy Credentials
                  </>
                )}
              </button>

              <button
                type="button"
                onClick={() => setCredentialModal(null)}
                className="rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white hover:bg-indigo-500"
              >
                Done (Close)
              </button>
            </div>
          </div>
        </div>
      )}

      {/* User History Modal */}
      {historyModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4">
          <div className="max-h-[85vh] w-full max-w-2xl overflow-y-auto rounded-2xl border border-slate-700 bg-slate-900 p-6 shadow-2xl">
            <div className="mb-4 flex items-center justify-between">
              <div>
                <h2 className="text-base font-bold text-white">
                  Account &amp; Device History: {historyModal.user.email}
                </h2>
                <p className="text-xs text-slate-400">
                  Bound key: {historyModal.user.boundDeviceKeyHash ?? "Unbound"}
                </p>
              </div>
              <button
                onClick={() => setHistoryModal(null)}
                className="text-slate-400 hover:text-white"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-400">
              Sessions ({historyModal.sessions.length})
            </h3>
            <div className="mb-5 space-y-2">
              {historyModal.sessions.length === 0 ? (
                <div className="text-xs text-slate-500">No sessions recorded.</div>
              ) : (
                historyModal.sessions.map((s) => (
                  <div
                    key={s.id}
                    className="rounded-xl border border-slate-800 bg-slate-950 p-3 text-xs"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-mono text-cyan-300">
                        {shortHash(s.deviceKeyHash)} ({s.deviceLabel || "Android"})
                      </span>
                      <span
                        className={
                          s.revoked ? "text-rose-400" : "text-emerald-400"
                        }
                      >
                        {s.revoked
                          ? `Revoked (${s.revokedReason || "revoked"})`
                          : "Active"}
                      </span>
                    </div>
                    <div className="mt-1 text-slate-500">
                      Created: {formatDate(s.createdAtMs)} • Last used:{" "}
                      {formatDate(s.lastUsedAtMs)}
                    </div>
                  </div>
                ))
              )}
            </div>

            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-400">
              Audit Events ({historyModal.auditLogs.length})
            </h3>
            <div className="space-y-2">
              {historyModal.auditLogs.map((log) => (
                <div
                  key={log.id}
                  className="rounded-xl border border-slate-800 bg-slate-950 p-3 text-xs"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-mono font-semibold text-indigo-300">
                      {log.eventType}
                    </span>
                    <span className="text-slate-500">{formatDate(log.createdAtMs)}</span>
                  </div>
                  <div className="mt-1 text-slate-300">{log.details}</div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
