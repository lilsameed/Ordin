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
