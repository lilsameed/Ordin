#!/usr/bin/env node
/**
 * Publishes an Android release for Ordin:
 * 1. Computes exact fileSizeBytes and SHA-256 checksum of the built release APK.
 * 2. Updates Firestore `app_config/android` in Ordin's named database via Admin service account.
 * 3. Sends an FCM v1 high-priority data push to topic `app_updates` so every installed device
 *    on an older versionCode shows "New update available" even when the app is closed.
 *
 * Server credentials stay strictly in GitHub Actions Secrets (`FIREBASE_SERVICE_ACCOUNT_JSON`)
 * and are never bundled into the Android app.
 */

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

function base64UrlEncode(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(input, "utf8");
  return buf.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function resolveFirestoreDatabaseId() {
  if (process.env.FIRESTORE_DATABASE_ID && process.env.FIRESTORE_DATABASE_ID.trim()) {
    return process.env.FIRESTORE_DATABASE_ID.trim();
  }
  const configPath = path.resolve("app/src/main/res/values/firebase_applet_config.xml");
  if (fs.existsSync(configPath)) {
    const xml = fs.readFileSync(configPath, "utf8");
    const match = xml.match(/name="firestore_database_id"[^>]*>([^<]+)</);
    if (match && match[1].trim()) {
      return match[1].trim();
    }
  }
  return "(default)";
}

async function mintGoogleAccessToken(serviceAccount) {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const payload = base64UrlEncode(
    JSON.stringify({
      iss: serviceAccount.client_email,
      scope: "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/firebase.messaging",
      aud: serviceAccount.token_uri || "https://oauth2.googleapis.com/token",
      iat: nowSec,
      exp: nowSec + 3600,
    })
  );

  const signingInput = `${header}.${payload}`;
  const signer = crypto.createSign("RSA-SHA256");
  signer.update(signingInput);
  signer.end();
  const signature = base64UrlEncode(signer.sign(serviceAccount.private_key));
  const jwt = `${signingInput}.${signature}`;

  const tokenUrl = serviceAccount.token_uri || "https://oauth2.googleapis.com/token";
  const res = await fetch(tokenUrl, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });

  if (!res.ok) {
    const body = await res.text();
    throw new Error(`OAuth token exchange failed (${res.status}): ${body}`);
  }
  const json = await res.json();
  return json.access_token;
}

async function computeFileDigest(filePath) {
  const stats = fs.statSync(filePath);
  const hash = crypto.createHash("sha256");
  await new Promise((resolve, reject) => {
    const stream = fs.createReadStream(filePath);
    stream.on("data", (chunk) => hash.update(chunk));
    stream.on("error", reject);
    stream.on("end", resolve);
  });
  return {
    fileSizeBytes: stats.size,
    sha256: hash.digest("hex").toLowerCase(),
  };
}

async function updateFirestoreReleaseRecord({
  accessToken,
  projectId,
  databaseId,
  versionCode,
  versionName,
  apkUrl,
  fileSizeBytes,
  sha256,
  notes,
}) {
  const docUrl = `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(
    projectId
  )}/databases/${encodeURIComponent(databaseId)}/documents/app_config/android`;

  const fields = {
    latestVersionCode: { integerValue: String(versionCode) },
    latestVersionName: { stringValue: versionName },
    apkUrl: { stringValue: apkUrl },
    fileSizeBytes: { integerValue: String(fileSizeBytes) },
    sha256: { stringValue: sha256 },
    notes: { stringValue: notes },
    updatedAtMillis: { integerValue: String(Date.now()) },
    updatedByUid: { stringValue: "github-actions" },
    updatedByName: { stringValue: "Ordin Release Pipeline" },
  };

  const res = await fetch(docUrl, {
    method: "PATCH",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ fields }),
  });

  if (!res.ok) {
    const body = await res.text();
    throw new Error(`Firestore update failed (${res.status}): ${body}`);
  }
}

async function sendFcmReleasePush({
  accessToken,
  projectId,
  versionCode,
  versionName,
  apkUrl,
  fileSizeBytes,
  sha256,
  notes,
}) {
  const fcmUrl = `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(
    projectId
  )}/messages:send`;

  // High-priority data-only message so OrdinMessagingService runs even when the app is closed,
  // compares versionCode locally (skipping already-updated devices), and opens the Update dialog on tap.
  const payload = {
    message: {
      topic: "app_updates",
      android: {
        priority: "HIGH",
        ttl: "86400s",
      },
      data: {
        type: "app_update",
        latestVersionCode: String(versionCode),
        latestVersionName: versionName,
        apkUrl,
        fileSizeBytes: String(fileSizeBytes),
        sha256,
        notes: notes.slice(0, 1500),
      },
    },
  };

  const res = await fetch(fcmUrl, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify(payload),
  });

  if (!res.ok) {
    const body = await res.text();
    throw new Error(`FCM topic send failed (${res.status}): ${body}`);
  }
  return res.json();
}

async function main() {
  const apkPath = path.resolve(process.env.APK_PATH || "app/build/outputs/apk/release/app-release.apk");
  const versionCode = Number.parseInt(process.env.VERSION_CODE || "", 10);
  const versionName = (process.env.VERSION_NAME || "").trim();
  const apkUrl = (process.env.APK_URL || "").trim();
  const notes = (process.env.RELEASE_NOTES || "").trim().slice(0, 2000);
  const rawServiceAccount = (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();

  if (!fs.existsSync(apkPath)) {
    throw new Error(`APK not found at ${apkPath}`);
  }
  if (!Number.isInteger(versionCode) || versionCode < 1) {
    throw new Error(`Invalid VERSION_CODE: ${process.env.VERSION_CODE}`);
  }
  if (!versionName) {
    throw new Error("VERSION_NAME is required");
  }
  if (!apkUrl.startsWith("https://")) {
    throw new Error(`APK_URL must start with https:// (got: ${apkUrl})`);
  }

  const { fileSizeBytes, sha256 } = await computeFileDigest(apkPath);
  console.log(`APK verified locally: size=${fileSizeBytes} bytes, sha256=${sha256}`);

  if (!rawServiceAccount) {
    console.warn(
      "Skipping Firestore update & FCM push because FIREBASE_SERVICE_ACCOUNT_JSON secret is not configured yet."
    );
    return;
  }

  const serviceAccount = JSON.parse(rawServiceAccount);
  const projectId = serviceAccount.project_id;
  if (!projectId || !serviceAccount.client_email || !serviceAccount.private_key) {
    throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is missing project_id, client_email, or private_key");
  }

  const databaseId = resolveFirestoreDatabaseId();
  const accessToken = await mintGoogleAccessToken(serviceAccount);

  await updateFirestoreReleaseRecord({
    accessToken,
    projectId,
    databaseId,
    versionCode,
    versionName,
    apkUrl,
    fileSizeBytes,
    sha256,
    notes,
  });
  console.log(`Updated Firestore app_config/android in database "${databaseId}" for v${versionName} (${versionCode}).`);

  const fcmResult = await sendFcmReleasePush({
    accessToken,
    projectId,
    versionCode,
    versionName,
    apkUrl,
    fileSizeBytes,
    sha256,
    notes,
  });
  console.log(`Sent FCM push to /topics/app_updates:`, fcmResult.name || fcmResult);
}

main().catch((err) => {
  console.error(err.message || err);
  process.exit(1);
});
