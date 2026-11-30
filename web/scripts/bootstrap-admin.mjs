#!/usr/bin/env node
/**
 * Trusted server-side Admin Bootstrap Script.
 * Creates (or updates) a Firebase Authentication admin account and sets the
 * custom claim `{ admin: true }` via Firebase Admin SDK.
 *
 * Usage:
 *   node scripts/bootstrap-admin.mjs --email admin@example.com --password "YourStrongPassword123!"
 */

import fs from "node:fs";
import path from "node:path";
import { cert, getApps, initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";

function loadDotEnvIfPresent() {
  const candidates = [".env.local", ".env"];
  for (const file of candidates) {
    const full = path.resolve(process.cwd(), file);
    if (!fs.existsSync(full)) continue;
    const content = fs.readFileSync(full, "utf8");
    for (const line of content.split(/\r?\n/)) {
      const trimmed = line.trim();
      if (!trimmed || trimmed.startsWith("#")) continue;
      const eq = trimmed.indexOf("=");
      if (eq === -1) continue;
      const key = trimmed.slice(0, eq).trim();
      let val = trimmed.slice(eq + 1).trim();
      if (
        (val.startsWith('"') && val.endsWith('"')) ||
        (val.startsWith("'") && val.endsWith("'"))
      ) {
        val = val.slice(1, -1);
      }
      if (!process.env[key]) {
        process.env[key] = val;
      }
    }
  }
}

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--email" && argv[i + 1]) {
      args.email = argv[++i];
    } else if (arg === "--password" && argv[i + 1]) {
      args.password = argv[++i];
    }
  }
  return args;
}

loadDotEnvIfPresent();
const { email, password } = parseArgs(process.argv.slice(2));

if (!email) {
  console.error(
    "Usage: node scripts/bootstrap-admin.mjs --email <admin-email> [--password <initial-password>]"
  );
  process.exit(1);
}

const projectId = process.env.FIREBASE_PROJECT_ID;
const clientEmail = process.env.FIREBASE_CLIENT_EMAIL;
const privateKey = process.env.FIREBASE_PRIVATE_KEY;
const rawJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON;

let credential;
if (rawJson && rawJson.trim().startsWith("{")) {
  const parsed = JSON.parse(rawJson);
  credential = cert({
    projectId: parsed.project_id,
    clientEmail: parsed.client_email,
    privateKey: parsed.private_key.replace(/\\n/g, "\n"),
  });
} else if (projectId && clientEmail && privateKey) {
  credential = cert({
    projectId,
    clientEmail,
    privateKey: privateKey.replace(/\\n/g, "\n"),
  });
} else {
  console.error(
    "Missing Firebase Admin credentials. Set FIREBASE_PROJECT_ID, FIREBASE_CLIENT_EMAIL, FIREBASE_PRIVATE_KEY (or FIREBASE_SERVICE_ACCOUNT_JSON) in web/.env.local or env."
  );
  process.exit(1);
}

if (getApps().length === 0) {
  initializeApp({ credential });
}

const auth = getAuth();
const normalizedEmail = email.trim().toLowerCase();

let userRecord;
try {
  userRecord = await auth.getUserByEmail(normalizedEmail);
  console.log(`Found existing Firebase Auth user: ${userRecord.uid} (${normalizedEmail})`);
  if (password) {
    await auth.updateUser(userRecord.uid, { password });
    console.log("Updated admin password.");
  }
} catch (err) {
  if (err && err.code === "auth/user-not-found") {
    if (!password || password.length < 8) {
      console.error(
        "User does not exist yet. Provide --password with at least 8 characters to create the admin account."
      );
      process.exit(1);
    }
    userRecord = await auth.createUser({
      email: normalizedEmail,
      password,
      emailVerified: true,
    });
    console.log(`Created new Firebase Auth user: ${userRecord.uid} (${normalizedEmail})`);
  } else {
    throw err;
  }
}

await auth.setCustomUserClaims(userRecord.uid, { admin: true });
console.log(`Assigned custom claim { admin: true } to ${normalizedEmail} (uid=${userRecord.uid}).`);
console.log("Done! You can now sign in at /admin.");
