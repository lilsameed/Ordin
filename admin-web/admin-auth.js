// Pure username-based admin authentication and authorization helpers for Ordin Admin.
// Converts usernames internally to username@admin.ordin.local for Firebase Auth (Spark plan)
// without ever exposing that internal address in the UI, and strictly blocks Google accounts.

import { ADMIN_AUTH_DOMAIN } from "./firebase-config.js";

export const LOGIN_FAILED_MESSAGE = "Wrong username or password";

const USERNAME_PATTERN = /^[a-z0-9._]{3,20}$/;

export function normalizeUsername(raw) {
  return String(raw || "").trim().toLowerCase();
}

export function validateUsername(raw) {
  const username = normalizeUsername(raw);
  if (!username) {
    return { valid: false, username: "", error: "Please enter a username." };
  }
  if (username.length < 3 || username.length > 20) {
    return {
      valid: false,
      username,
      error: "Username must be 3 to 20 characters."
    };
  }
  if (!USERNAME_PATTERN.test(username)) {
    return {
      valid: false,
      username,
      error: "Username can only contain letters, numbers, dots (.), and underscores (_)."
    };
  }
  if (username.startsWith(".") || username.endsWith(".") || username.includes("..")) {
    return {
      valid: false,
      username,
      error: "Username cannot start or end with a dot, or contain consecutive dots."
    };
  }
  return { valid: true, username, error: "" };
}

export function usernameToAuthEmail(raw) {
  const res = validateUsername(raw);
  if (!res.valid) return null;
  return `${res.username}@${ADMIN_AUTH_DOMAIN}`;
}

export function extractUsernameFromAuthEmail(authEmail) {
  const normalized = String(authEmail || "").trim().toLowerCase();
  const suffix = `@${ADMIN_AUTH_DOMAIN}`;
  if (!normalized.endsWith(suffix)) return null;
  const local = normalized.slice(0, -suffix.length);
  const res = validateUsername(local);
  return res.valid ? res.username : null;
}

export function isPasswordOnlyAdminUser(firebaseUser) {
  if (!firebaseUser) return false;
  const authUsername = extractUsernameFromAuthEmail(firebaseUser.email);
  if (!authUsername) return false;

  const providers = Array.isArray(firebaseUser.providerData)
    ? firebaseUser.providerData
        .map((p) => String(p?.providerId || "").toLowerCase())
        .filter(Boolean)
    : [];

  if (providers.length > 0) {
    if (providers.some((id) => id !== "password")) {
      return false;
    }
  }
  return true;
}

/**
 * Verifies admin authorization strictly from the Firestore `admins/{uid}` document
 * and ensures the authenticated Firebase user is a matching password account under
 * the internal admin domain (never a Google account).
 */
export function verifyAdminProfileFromDoc(firebaseUser, docData) {
  if (!firebaseUser || !docData || typeof docData !== "object") return null;
  if (!isPasswordOnlyAdminUser(firebaseUser)) return null;

  const authUsername = extractUsernameFromAuthEmail(firebaseUser.email);
  if (!authUsername) return null;

  if (docData.active !== true) return null;
  const role = String(docData.role || "").trim().toLowerCase();
  if (role !== "owner" && role !== "subadmin") return null;

  const docUsernameCheck = validateUsername(docData.username);
  if (!docUsernameCheck.valid) return null;
  if (docUsernameCheck.username !== authUsername) return null;

  return {
    uid: String(firebaseUser.uid || ""),
    username: docUsernameCheck.username,
    name: String(docData.name || "").trim(),
    role,
    active: true
  };
}

export function isOwnerProfile(profile) {
  return (
    profile?.active === true &&
    profile?.role === "owner" &&
    validateUsername(profile?.username).valid
  );
}

export function validatePasswordChange({ currentPassword, newPassword, confirmPassword }) {
  const cur = String(currentPassword || "");
  const next = String(newPassword || "");
  const confirm = String(confirmPassword || "");

  if (!cur || !next || !confirm) {
    return { valid: false, error: "Please fill in your current password and new password." };
  }
  if (next.length < 6) {
    return { valid: false, error: "New password must be at least 6 characters." };
  }
  if (next !== confirm) {
    return { valid: false, error: "New password and confirmation do not match." };
  }
  if (next === cur) {
    return { valid: false, error: "New password must be different from your current password." };
  }
  return { valid: true, error: "" };
}

// --- Failed login rate limiting (progressive cooldown after repeated failures) ---
export const MAX_FAILED_LOGIN_ATTEMPTS = 5;
export const BASE_LOGIN_LOCKOUT_MS = 60 * 1000;
export const MAX_LOGIN_LOCKOUT_MS = 5 * 60 * 1000;

export function createLoginAttemptTracker(options = {}) {
  const maxAttempts = Number(options.maxAttempts) || MAX_FAILED_LOGIN_ATTEMPTS;
  const baseLockoutMs = Number(options.baseLockoutMs) || BASE_LOGIN_LOCKOUT_MS;
  const maxLockoutMs = Number(options.maxLockoutMs) || MAX_LOGIN_LOCKOUT_MS;
  let failedCount = 0;
  let lockoutCount = 0;
  let lockedUntilMs = 0;

  return {
    getLockoutRemainingMs(now = Date.now()) {
      return Math.max(0, lockedUntilMs - now);
    },
    isLocked(now = Date.now()) {
      return now < lockedUntilMs;
    },
    getFailedCount() {
      return failedCount;
    },
    recordFailure(now = Date.now()) {
      if (now < lockedUntilMs) {
        return { locked: true, remainingMs: lockedUntilMs - now, failedCount };
      }
      failedCount += 1;
      if (failedCount >= maxAttempts) {
        lockoutCount += 1;
        const duration = Math.min(maxLockoutMs, baseLockoutMs * Math.pow(2, lockoutCount - 1));
        lockedUntilMs = now + duration;
        failedCount = 0;
        return { locked: true, remainingMs: duration, failedCount: maxAttempts };
      }
      return {
        locked: false,
        remainingMs: 0,
        failedCount,
        remainingAttempts: maxAttempts - failedCount
      };
    },
    recordSuccess() {
      failedCount = 0;
      lockoutCount = 0;
      lockedUntilMs = 0;
    }
  };
}

// --- Upload file validation (extension, size, MIME type, filename safety) ---
const ALLOWED_UPLOAD_EXTENSIONS = [".xlsx", ".csv"];
const BLOCKED_MIME_PREFIXES = ["text/html", "application/javascript", "text/javascript", "image/", "video/", "audio/", "application/x-msdownload", "application/x-sh"];

export function validateUploadFileMeta(file, maxBytes = 10 * 1024 * 1024) {
  if (!file || typeof file !== "object") {
    return { valid: false, error: "Please select a valid .xlsx or .csv file." };
  }
  const name = String(file.name || "").trim();
  if (!name || name.length > 240 || /[\u0000-\u001f<>:"|?*]/.test(name)) {
    return { valid: false, error: "Invalid file name. Please rename the file and try again." };
  }
  const lower = name.toLowerCase();
  const hasAllowedExt = ALLOWED_UPLOAD_EXTENSIONS.some((ext) => lower.endsWith(ext));
  if (!hasAllowedExt) {
    return { valid: false, error: `Unsupported file "${name}". Only .xlsx and .csv files are allowed.` };
  }
  const size = Number(file.size ?? 0);
  if (!Number.isFinite(size) || size <= 0) {
    return { valid: false, error: "This file is empty. Please upload a valid spreadsheet with rows." };
  }
  if (size > maxBytes) {
    const mb = Math.round(maxBytes / (1024 * 1024));
    return { valid: false, error: `File is too large (max ${mb} MB allowed).` };
  }
  const mime = String(file.type || "").trim().toLowerCase();
  if (mime && BLOCKED_MIME_PREFIXES.some((prefix) => mime.startsWith(prefix))) {
    return { valid: false, error: "Unsupported file type detected. Please upload a real .xlsx or .csv file." };
  }
  return { valid: true, error: "" };
}

// --- 30-day Trash retention helpers ---
export function isTrashItemRecoverable(item, now = Date.now()) {
  if (!item || typeof item !== "object") return false;
  const exp = Number(item.expiresAtMillis || 0);
  return Number.isFinite(exp) && exp > now;
}

export function formatTrashDaysLeft(expiresAtMillis, now = Date.now()) {
  const diff = Number(expiresAtMillis || 0) - now;
  if (!Number.isFinite(diff) || diff <= 0) return "Expired";
  const days = Math.ceil(diff / (24 * 60 * 60 * 1000));
  if (days <= 1) return "1 day left";
  return `${days} days left`;
}

