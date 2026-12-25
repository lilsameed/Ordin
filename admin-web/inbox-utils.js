// Pure Inbox, Profile Avatar, and Audit Log formatting helpers for Ordin Admin.

export function getInitials(name, username) {
  const cleanName = String(name || "").trim();
  if (cleanName) {
    const parts = cleanName.split(/\s+/).filter(Boolean);
    if (parts.length >= 2) {
      return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
    }
    return cleanName.slice(0, 2).toUpperCase();
  }
  const cleanUser = String(username || "AD").replace(/[^a-zA-Z0-9]/g, "");
  return (cleanUser.slice(0, 2) || "AD").toUpperCase();
}

export function filterInboxMessages(messages, { query = "", filter = "all" } = {}) {
  const list = Array.isArray(messages) ? messages : [];
  const q = String(query || "").trim().toLowerCase();
  const mode = filter === "unread" || filter === "read" ? filter : "all";

  return list.filter((msg) => {
    if (mode === "unread" && msg.read === true) return false;
    if (mode === "read" && msg.read !== true) return false;
    if (!q) return true;
    const haystack = [
      msg.senderName,
      msg.senderEmail,
      msg.userClass,
      msg.category,
      msg.subject,
      msg.message
    ]
      .filter(Boolean)
      .join(" ")
      .toLowerCase();
    return haystack.includes(q);
  });
}

export function countUnreadInboxMessages(messages) {
  if (!Array.isArray(messages)) return 0;
  return messages.reduce((sum, m) => sum + (m && m.read !== true ? 1 : 0), 0);
}

export function formatInboxPreview(message, maxLen = 110) {
  const singleLine = String(message || "").replace(/\s+/g, " ").trim();
  if (singleLine.length <= maxLen) return singleLine;
  return `${singleLine.slice(0, maxLen - 1).trimEnd()}…`;
}

export function formatInboxBadgeCount(count) {
  const n = Math.max(0, Number(count) || 0);
  if (n === 0) return "";
  return n > 99 ? "99+" : String(n);
}

const AUDIT_ACTION_LABELS = {
  publish: { label: "Published", tone: "pill-ok" },
  restore: { label: "Restored", tone: "pill-dark" },
  delete: { label: "Deleted", tone: "pill-warn" },
  delete_all: { label: "Deleted all", tone: "pill-err" },
  restore_trash: { label: "Recovered", tone: "pill-ok" },
  purge_trash: { label: "Purged", tone: "pill-err" },
  holiday_save: { label: "Holiday saved", tone: "pill-light" },
  holiday_delete: { label: "Holiday deleted", tone: "pill-warn" },
  notice_save: { label: "Notice published", tone: "pill-light" },
  notice_clear: { label: "Notice cleared", tone: "pill-light" },
  inbox_delete: { label: "Inbox deleted", tone: "pill-warn" },
  admin_add: { label: "Admin added", tone: "pill-dark" },
  admin_toggle: { label: "Admin updated", tone: "pill-light" },
  admin_remove: { label: "Admin removed", tone: "pill-err" }
};

export function getAuditActionMeta(action) {
  return AUDIT_ACTION_LABELS[action] || { label: String(action || "Activity"), tone: "pill-light" };
}
