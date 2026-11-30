import { cert, getApps, initializeApp, type App } from "firebase-admin/app";
import { getAuth, type Auth } from "firebase-admin/auth";
import { getFirestore, type Firestore } from "firebase-admin/firestore";
import type { AdminActor } from "./types";

let cachedApp: App | null = null;

function getServiceAccountCredential() {
  const rawJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON;
  if (rawJson && rawJson.trim().startsWith("{")) {
    const parsed = JSON.parse(rawJson) as {
      project_id?: string;
      client_email?: string;
      private_key?: string;
    };
    if (!parsed.project_id || !parsed.client_email || !parsed.private_key) {
      throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is missing required fields.");
    }
    return cert({
      projectId: parsed.project_id,
      clientEmail: parsed.client_email,
      privateKey: parsed.private_key.replace(/\\n/g, "\n"),
    });
  }

  const projectId = process.env.FIREBASE_PROJECT_ID || process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID;
  const clientEmail = process.env.FIREBASE_CLIENT_EMAIL;
  let privateKey = process.env.FIREBASE_PRIVATE_KEY;

  if (!projectId || !clientEmail || !privateKey) {
    const missing = [];
    if (!projectId) missing.push("FIREBASE_PROJECT_ID");
    if (!clientEmail) missing.push("FIREBASE_CLIENT_EMAIL");
    if (!privateKey) missing.push("FIREBASE_PRIVATE_KEY");
    throw new Error(`Firebase Admin SDK credentials are missing: ${missing.join(", ")}.`);
  }

  // Handle accidental quotes around the private key in Vercel
  if (privateKey.startsWith('"') && privateKey.endsWith('"')) {
    privateKey = privateKey.slice(1, -1);
  }

  return cert({
    projectId,
    clientEmail,
    privateKey: privateKey.replace(/\\n/g, "\n"),
  });
}

export function getFirebaseAdminApp(): App {
  if (cachedApp) return cachedApp;
  const existing = getApps();
  if (existing.length > 0) {
    cachedApp = existing[0]!;
    return cachedApp;
  }
  cachedApp = initializeApp({
    credential: getServiceAccountCredential(),
  });
  return cachedApp;
}

export function getAdminAuth(): Auth {
  return getAuth(getFirebaseAdminApp());
}

export function getAdminFirestore(): Firestore {
  return getFirestore(getFirebaseAdminApp());
}

export async function verifyAdminBearerToken(
  authorizationHeader: string | null
): Promise<
  | { ok: true; admin: AdminActor }
  | { ok: false; status: number; code: string; message: string }
> {
  if (!authorizationHeader || !authorizationHeader.startsWith("Bearer ")) {
    return {
      ok: false,
      status: 401,
      code: "MISSING_ADMIN_TOKEN",
      message: "Admin authentication is required.",
    };
  }

  const idToken = authorizationHeader.slice("Bearer ".length).trim();
  if (!idToken) {
    return {
      ok: false,
      status: 401,
      code: "MISSING_ADMIN_TOKEN",
      message: "Admin authentication token is empty.",
    };
  }

  try {
    const auth = getAdminAuth();
    // checkRevoked = true ensures disabled/revoked admin sessions are rejected immediately
    const decoded = await auth.verifyIdToken(idToken, true);
    if (decoded.admin !== true) {
      return {
        ok: false,
        status: 403,
        code: "ADMIN_ROLE_REQUIRED",
        message: "Access denied. This Firebase account does not have the server-assigned admin role.",
      };
    }

    return {
      ok: true,
      admin: {
        uid: decoded.uid,
        email: decoded.email ?? decoded.uid,
      },
    };
  } catch (err) {
    console.error("verifyAdminBearerToken error:", err);
    const message =
      err instanceof Error
        ? err.message
        : "Invalid or expired admin session token.";
    return {
      ok: false,
      status: 401,
      code: "INVALID_ADMIN_TOKEN",
      message,
    };
  }
}
