#!/usr/bin/env node
/**
 * Publishes an Android release for Ordin:
 * 1. Computes exact fileSizeBytes and SHA-256 checksum of the built release APK.
 * 2. Verifies APK_URL is publicly downloadable without GitHub authentication (catches private repos).
 * 3. Verifies VERSION_CODE is strictly higher than the currently published Firestore latestVersionCode.
 * 4. Updates Firestore `app_config/android` in Ordin's named database (never "(default)").
 * 5. Sends an FCM v1 high-priority data push to topic `app_updates`.
 *
 * Also supports `--print-firestore-version` to output the current published latestVersionCode
 * (or 0 if none exists yet) so GitHub Actions can guarantee a strictly higher VERSION_CODE.
 *
 * Server credentials stay strictly in GitHub Actions Secrets (`FIREBASE_SERVICE_ACCOUNT_JSON`)
 * and are never bundled into the Android app.
 */

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const EXPECTED_NAMED_DATABASE_ID =
  "ai-studio-android-classflo-ac36b2d1-5cc5-4c7f-bd18-031dbd05e4ab";

function emitError(title, message) {
  console.error(`::error title=${title}::${message}`);
}

function base64UrlEncode(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(input, "utf8");
  return buf.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function resolveFirestoreDatabaseId() {
  const fromEnv = (process.env.FIRESTORE_DATABASE_ID || "").trim();
  let databaseId = fromEnv;

  if (!databaseId) {
    const configPath = path.resolve("app/src/main/res/values/firebase_applet_config.xml");
    if (fs.existsSync(configPath)) {
      const xml = fs.readFileSync(configPath, "utf8");
      const match = xml.match(/name="firestore_database_id"[^>]*>([^<]+)</);
      if (match && match[1].trim()) {
        databaseId = match[1].trim();
      }
    }
  }

  if (!databaseId) {
    databaseId = EXPECTED_NAMED_DATABASE_ID;
  }

  if (databaseId === "(default)") {
    throw new Error(
      `Refusing to target Firestore "(default)" database. Expected named database "${EXPECTED_NAMED_DATABASE_ID}".`
    );
  }
  return databaseId;
}

function parseServiceAccount() {
  const raw = (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();
  if (!raw) {
    throw new Error(
      "Missing FIREBASE_SERVICE_ACCOUNT_JSON secret. Add your Firebase Admin service account JSON in GitHub repository secrets."
    );
  }
  let parsed;
  try {
    parsed = JSON.parse(raw);
  } catch (err) {
    throw new Error(`FIREBASE_SERVICE_ACCOUNT_JSON is not valid JSON: ${err.message}`);
  }
  if (!parsed.project_id || !parsed.client_email || !parsed.private_key) {
    throw new Error(
      "FIREBASE_SERVICE_ACCOUNT_JSON is missing required fields (project_id, client_email, private_key)."
    );
  }
  return parsed;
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
    throw new Error(`Google OAuth token exchange failed (HTTP ${res.status}): ${body}`);
  }
  const json = await res.json();
  if (!json.access_token) {
    throw new Error("Google OAuth token response did not include access_token.");
  }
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

/**
 * Verifies the GitHub Release APK URL is publicly downloadable without any login/token
 * and starts with ZIP/APK magic bytes (PK\x03\x04). Catches private repositories immediately.
 */
async function verifyApkUrlPubliclyDownloadable(apkUrl) {
  const maxAttempts = 5;
  let lastReason = "unknown error";

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    try {
      const res = await fetch(apkUrl, {
        method: "GET",
        redirect: "follow",
        headers: {
          Range: "bytes=0-3",
          Accept: "application/octet-stream",
          "User-Agent": "Ordin-Release-Verifier/1.0",
        },
      });

      if (res.status === 200 || res.status === 206) {
        const bytes = new Uint8Array(await res.arrayBuffer());
        const isZipHeader =
          bytes.length >= 4 &&
          bytes[0] === 0x50 &&
          bytes[1] === 0x4b &&
          bytes[2] === 0x03 &&
          bytes[3] === 0x04;
        if (isZipHeader) {
          console.log(
            `Verified public anonymous APK download (${res.status}, Range supported=${res.status === 206}): ${apkUrl}`
          );
          return;
        }
        lastReason =
          "URL returned non-APK content (possibly a GitHub login HTML page because the repository is private)";
      } else if (res.status === 404 || res.status === 401 || res.status === 403) {
        lastReason = `HTTP ${res.status} without GitHub credentials (check that the repository is public and the release asset exists)`;
      } else {
        lastReason = `Unexpected HTTP ${res.status}`;
      }
    } catch (err) {
      lastReason = err.message || String(err);
    }

    if (attempt < maxAttempts) {
      await new Promise((r) => setTimeout(r, 2500));
    }
  }

  throw new Error(
    `Public APK download check failed for ${apkUrl}: ${lastReason}. Ensure the GitHub repository is public so users can download updates without logging in.`
  );
}

async function fetchCurrentFirestoreVersionCode({ accessToken, projectId, databaseId }) {
  const docUrl = `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(
    projectId
  )}/databases/${encodeURIComponent(databaseId)}/documents/app_config/android`;

  const res = await fetch(docUrl, {
    method: "GET",
    headers: { Authorization: `Bearer ${accessToken}` },
  });

  if (res.status === 404) {
    return 0;
  }
  if (!res.ok) {
    const body = await res.text();
    throw new Error(
      `Failed to read current app_config/android from database "${databaseId}" (HTTP ${res.status}): ${body}`
    );
  }
  const json = await res.json();
  const field = json?.fields?.latestVersionCode;
  const raw = field?.integerValue ?? field?.doubleValue ?? 0;
  const parsed = Number.parseInt(String(raw), 10);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 0;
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
    throw new Error(
      `Firestore update to database "${databaseId}" failed (HTTP ${res.status}): ${body}`
    );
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
    throw new Error(`FCM push to /topics/app_updates failed (HTTP ${res.status}): ${body}`);
  }
  return res.json();
}

async function main() {
  const printVersionOnly = process.argv.includes("--print-firestore-version");
  const serviceAccount = parseServiceAccount();
  const projectId = serviceAccount.project_id;
  const databaseId = resolveFirestoreDatabaseId();
  const accessToken = await mintGoogleAccessToken(serviceAccount);

  if (printVersionOnly) {
    const current = await fetchCurrentFirestoreVersionCode({
      accessToken,
      projectId,
      databaseId,
    });
    process.stdout.write(String(current));
    return;
  }

  const apkPath = path.resolve(
    process.env.APK_PATH || "app/build/outputs/apk/release/app-release.apk"
  );
  const versionCode = Number.parseInt(process.env.VERSION_CODE || "", 10);
  const versionName = (process.env.VERSION_NAME || "").trim();
  const apkUrl = (process.env.APK_URL || "").trim();
  const notes = (process.env.RELEASE_NOTES || "").trim().slice(0, 2000);

  if (!fs.existsSync(apkPath)) {
    throw new Error(`APK not found at ${apkPath}`);
  }
  if (!Number.isInteger(versionCode) || versionCode < 1) {
    throw new Error(`Invalid VERSION_CODE: ${process.env.VERSION_CODE}`);
  }
  if (!versionName) {
    throw new Error("VERSION_NAME is required.");
  }
  if (!apkUrl.startsWith("https://")) {
    throw new Error(`APK_URL must start with https:// (got: ${apkUrl})`);
  }

  const { fileSizeBytes, sha256 } = await computeFileDigest(apkPath);
  console.log(`APK verified locally: size=${fileSizeBytes} bytes, sha256=${sha256}`);

  // 1. Verify the APK URL is publicly downloadable without GitHub login BEFORE updating Firestore/FCM.
  await verifyApkUrlPubliclyDownloadable(apkUrl);

  // 2. Verify VERSION_CODE is strictly higher than the currently published Firestore versionCode.
  const previousCode = await fetchCurrentFirestoreVersionCode({
    accessToken,
    projectId,
    databaseId,
  });
  if (versionCode <= previousCode) {
    throw new Error(
      `VERSION_CODE (${versionCode}) must be strictly higher than the currently published Firestore latestVersionCode (${previousCode}) in database "${databaseId}".`
    );
  }

  // 3. Update Firestore `app_config/android` in the named database.
  try {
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
    console.log(
      `Updated Firestore app_config/android in named database "${databaseId}" for v${versionName} (versionCode ${versionCode}, previous ${previousCode}).`
    );
  } catch (err) {
    emitError("Firestore publish failed", err.message || String(err));
    throw err;
  }

  // 4. Send FCM push to /topics/app_updates.
  try {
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
  } catch (err) {
    emitError(
      "FCM notification failed",
      `Firestore was updated to v${versionName} (${versionCode}), but FCM broadcast failed: ${err.message || String(err)}`
    );
    throw err;
  }
}

main().catch((err) => {
  emitError("Ordin release publish failed", err.message || String(err));
  process.exit(1);
});
