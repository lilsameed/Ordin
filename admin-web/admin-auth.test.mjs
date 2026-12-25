import test from "node:test";
import assert from "node:assert/strict";
import {
  LOGIN_FAILED_MESSAGE,
  normalizeUsername,
  validateUsername,
  usernameToAuthEmail,
  extractUsernameFromAuthEmail,
  verifyAdminProfileFromDoc,
  isOwnerProfile,
  validatePasswordChange
} from "./admin-auth.js";

test("1. Username validation enforces 3-20 chars, case-insensitive letters/numbers/dot/underscore only", () => {
  assert.equal(normalizeUsername("  Sameed.Admin_01 "), "sameed.admin_01");
  assert.deepEqual(validateUsername("Sameed.Admin_01"), {
    valid: true,
    username: "sameed.admin_01",
    error: ""
  });
  assert.equal(validateUsername("abc").valid, true);
  assert.equal(validateUsername("a1234567890123456789").valid, true); // 20 chars

  // Invalid cases
  assert.equal(validateUsername("ab").valid, false); // too short
  assert.equal(validateUsername("a12345678901234567890").valid, false); // 21 chars
  assert.equal(validateUsername("admin@gmail.com").valid, false); // @ symbol
  assert.equal(validateUsername("sameed-admin").valid, false); // hyphen not allowed
  assert.equal(validateUsername("sameed admin").valid, false); // space not allowed
  assert.equal(validateUsername(".sameed").valid, false); // leading dot
  assert.equal(validateUsername("sameed.").valid, false); // trailing dot
  assert.equal(validateUsername("sameed..admin").valid, false); // consecutive dots
});

test("2. Internal email conversion maps case-insensitively to username@admin.ordin.local", () => {
  assert.equal(usernameToAuthEmail("Sameed.Owner"), "sameed.owner@admin.ordin.local");
  assert.equal(usernameToAuthEmail("bad user!"), null);
  assert.equal(extractUsernameFromAuthEmail("SAMEED.OWNER@admin.ordin.local"), "sameed.owner");
  assert.equal(extractUsernameFromAuthEmail("sameedjaved86@gmail.com"), null);
  assert.equal(LOGIN_FAILED_MESSAGE, "Wrong username or password");
});

test("3. Permissions depend strictly on admins document; Google accounts NEVER get admin access", () => {
  const validOwnerUser = {
    uid: "uid_owner",
    email: "sameed.owner@admin.ordin.local",
    providerData: [{ providerId: "password" }]
  };
  const ownerDoc = {
    username: "sameed.owner",
    name: "Sameed Javed",
    role: "owner",
    active: true
  };
  const ownerProfile = verifyAdminProfileFromDoc(validOwnerUser, ownerDoc);
  assert.deepEqual(ownerProfile, {
    uid: "uid_owner",
    username: "sameed.owner",
    name: "Sameed Javed",
    role: "owner",
    active: true
  });
  assert.equal(isOwnerProfile(ownerProfile), true);

  // Subadmin verified cleanly
  const subUser = {
    uid: "uid_sub",
    email: "ayesha_cs@admin.ordin.local",
    providerData: [{ providerId: "password" }]
  };
  const subProfile = verifyAdminProfileFromDoc(subUser, {
    username: "ayesha_cs",
    name: "Ayesha Khan",
    role: "subadmin",
    active: true
  });
  assert.equal(subProfile?.role, "subadmin");
  assert.equal(isOwnerProfile(subProfile), false);

  // Google account is ALWAYS rejected, even if an admins doc exists with role='owner'
  const googleUser = {
    uid: "uid_google",
    email: "sameedjaved86@gmail.com",
    providerData: [{ providerId: "google.com" }]
  };
  assert.equal(verifyAdminProfileFromDoc(googleUser, ownerDoc), null);

  // Even a Google provider claiming the internal domain is rejected
  const spoofedGoogle = {
    uid: "uid_owner",
    email: "sameed.owner@admin.ordin.local",
    providerData: [{ providerId: "google.com" }]
  };
  assert.equal(verifyAdminProfileFromDoc(spoofedGoogle, ownerDoc), null);

  // Disabled, mismatched username, or legacy 'admin' role are rejected
  assert.equal(verifyAdminProfileFromDoc(validOwnerUser, { ...ownerDoc, active: false }), null);
  assert.equal(verifyAdminProfileFromDoc(validOwnerUser, { ...ownerDoc, username: "other_user" }), null);
  assert.equal(verifyAdminProfileFromDoc(validOwnerUser, { ...ownerDoc, role: "admin" }), null);
});

test("4. Owner password change validation checks current, length, confirmation, and difference", () => {
  assert.equal(
    validatePasswordChange({ currentPassword: "", newPassword: "newpass1", confirmPassword: "newpass1" }).valid,
    false
  );
  assert.equal(
    validatePasswordChange({ currentPassword: "oldpass1", newPassword: "123", confirmPassword: "123" }).valid,
    false
  );
  assert.equal(
    validatePasswordChange({ currentPassword: "oldpass1", newPassword: "newpass1", confirmPassword: "newpass2" }).valid,
    false
  );
  assert.equal(
    validatePasswordChange({ currentPassword: "samepass", newPassword: "samepass", confirmPassword: "samepass" }).valid,
    false
  );
  assert.equal(
    validatePasswordChange({ currentPassword: "oldpass1", newPassword: "newpass1", confirmPassword: "newpass1" }).valid,
    true
  );
});
