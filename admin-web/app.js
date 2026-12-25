// Ordin Admin Portal — Pure client-side Excel/CSV publisher, Inbox, 30-day Trash & Audit Log.
// Uses Firebase 11.10.0 Auth (in-memory persistence only) & Firestore (enforced by security rules).

import { initializeApp, deleteApp } from "https://www.gstatic.com/firebasejs/11.10.0/firebase-app.js";
import {
  getAuth,
  setPersistence,
  inMemoryPersistence,
  signInWithEmailAndPassword,
  createUserWithEmailAndPassword,
  EmailAuthProvider,
  reauthenticateWithCredential,
  updatePassword,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  deleteDoc,
  writeBatch,
  query,
  orderBy,
  limit
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-firestore.js";

import {
  FIREBASE_CONFIG,
  FIRESTORE_DATABASE_ID,
  ADMINS_COLLECTION,
  HOLIDAYS_COLLECTION,
  CAMPUS_NOTICES_COLLECTION,
  CAMPUS_NOTICE_DOC_ID,
  INBOX_COLLECTION,
  DELETED_ITEMS_COLLECTION,
  AUDIT_LOGS_COLLECTION,
  TIMETABLE_FACULTIES_COLLECTION,
  EXAM_FACULTIES_COLLECTION,
  VERSIONS_SUBCOLLECTION,
  LEGACY_TIMETABLE_COLLECTION,
  LEGACY_EXAM_COLLECTION,
  LEGACY_LATEST_DOC_ID,
  MAX_HISTORY_VERSIONS,
  TRASH_RETENTION_MS,
  SESSION_IDLE_TIMEOUT_MS,
  SESSION_WARNING_BEFORE_MS,
  NOTIFICATION_AUTO_DISMISS_MS,
  MAX_UPLOAD_FILE_BYTES
} from "./firebase-config.js?v=20261225b";

import {
  LOGIN_FAILED_MESSAGE,
  validateUsername,
  usernameToAuthEmail,
  verifyAdminProfileFromDoc,
  isOwnerProfile as checkOwnerProfile,
  validatePasswordChange,
  createLoginAttemptTracker,
  validateUploadFileMeta,
  isTrashItemRecoverable,
  formatTrashDaysLeft
} from "./admin-auth.js?v=20261225b";

import {
  getInitials,
  filterInboxMessages,
  countUnreadInboxMessages,
  formatInboxPreview,
  formatInboxBadgeCount,
  getAuditActionMeta
} from "./inbox-utils.js?v=20261225b";

import {
  HEADER_SUBTITLE,
  FACULTIES,
  TIMETABLE_COLUMNS,
  EXAM_COLUMNS,
  TIMETABLE_SHEET_NAME,
  EXAM_SHEET_NAME,
  VALID_DAYS,
  VALID_TYPES,
  VALID_FREQUENCIES,
  getFacultyById,
  buildTimetablePrompt,
  buildExamPrompt
} from "./faculties.js?v=20261225b";

import { buildXlsxBytes, readSpreadsheetInput } from "./spreadsheet.js?v=20261225b";

import {
  extractRowsFromSheet,
  validateFacultyRows,
  buildFacultyTimetablePayload,
  buildFacultyExamPayload,
  nextVersionString,
  nextNumericVersion,
  ordinal,
  wrapLegacyTimetableAsComputing,
  wrapLegacyExamAsComputing,
  listPublishedClasses,
  deleteClassesFromTimetableDoc,
  deleteClassesFromExamDoc,
  restoreDeletedClassesToTimetableDoc,
  restoreDeletedClassesToExamDoc
} from "./faculty-engine.js?v=20261225b";

import {
  validateHolidayInput,
  findOverlappingExamPapers,
  splitUpcomingAndPastHolidays,
  collectProgramsForFaculty,
  formatHolidayDateSummary,
  formatHolidayScopeLabel,
  formatShortDateKey,
  getKarachiTodayDateKey,
  makeHolidayDocId
} from "./holidays.js?v=20261225b";

import {
  CAMPUS_NOTICE_MAX_LENGTH,
  validateCampusNoticeInput,
  formatCampusNoticeScope,
  listPreviewClassesForFaculty,
  buildAdminWidgetPreviewModel
} from "./campus-notice.js?v=20261225b";

// --- Initialize Firebase (inMemoryPersistence so refresh/close ALWAYS requires fresh login) ---
const app = initializeApp(FIREBASE_CONFIG);
const auth = getAuth(app);
const db = getFirestore(app, FIRESTORE_DATABASE_ID);

// --- Failed login rate limiter ---
const loginTracker = createLoginAttemptTracker();
let lockoutIntervalId = null;

// --- Session inactivity timeout (5 min idle, 30s warning) ---
let idleWarningTimerId = null;
let idleCountdownIntervalId = null;
let idleWarningActive = false;
let lastActivityRecordedAt = 0;

// --- Banner auto-dismiss timer map (every error/success disappears after 3 seconds) ---
const bannerTimers = new WeakMap();

// --- State ---
const state = {
  user: null,
  adminProfile: null,
  adminUsers: [],
  lastAuthError: "",
  route: { view: "home", kind: "timetable", facultyId: null },
  timetableDocs: {},
  examDocs: {},
  legacyTimetableDoc: null,
  legacyExamDoc: null,
  holidays: [],
  campusNotice: null,
  inboxMessages: [],
  inboxFilter: "all",
  inboxSearch: "",
  selectedInboxIds: new Set(),
  activeInboxMessageId: null,
  deletedItems: [],
  auditLogs: [],
  widgetPreviewFacultyId: "computing",
  widgetPreviewClassKey: "",
  widgetPreviewSize: "compact",
  widgetPreviewTheme: "dark",
  editingHolidayId: null,
  holidayDateMode: "single",
  publishedFilter: "",
  selectedPublishedClassKeys: new Set(),
  uploadedFileName: "",
  editableRows: [],
  skippedEmptyRows: 0,
  validation: null,
  removedClassKeys: new Set(),
  editingRowIndex: null,
  confirmAction: null,
  confirmRequiredText: ""
};

function clearSensitiveState() {
  state.adminUsers = [];
  state.timetableDocs = {};
  state.examDocs = {};
  state.legacyTimetableDoc = null;
  state.legacyExamDoc = null;
  state.holidays = [];
  state.campusNotice = null;
  state.inboxMessages = [];
  state.selectedInboxIds = new Set();
  state.activeInboxMessageId = null;
  state.deletedItems = [];
  state.auditLogs = [];
  state.selectedPublishedClassKeys = new Set();
  state.editableRows = [];
  state.validation = null;
}

function isOwnerProfile(profile = state.adminProfile) {
  return checkOwnerProfile(profile);
}

function getActorDisplayName() {
  return state.adminProfile?.name || state.adminProfile?.username || "Admin";
}

function ensureActiveAdminSession() {
  if (!state.user || !state.adminProfile || state.adminProfile.active !== true) {
    showToast("Your admin session is no longer active. Please sign in again.", "error");
    signOut(auth).catch(() => {});
    return false;
  }
  return true;
}

// --- Safe DOM helpers (createElement / textContent only — zero raw innerHTML) ---
const $ = (id) => document.getElementById(id);

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

function clear(node) {
  if (!node) return;
  while (node.firstChild) node.removeChild(node.firstChild);
}

function formatDate(millis) {
  if (!millis || typeof millis !== "number") return "Not published yet";
  try {
    return new Intl.DateTimeFormat("en-GB", {
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit"
    }).format(new Date(millis));
  } catch {
    return new Date(millis).toLocaleString();
  }
}

function formatShortDateTime(millis) {
  if (!millis || typeof millis !== "number") return "";
  try {
    return new Intl.DateTimeFormat("en-GB", {
      day: "2-digit",
      month: "short",
      hour: "2-digit",
      minute: "2-digit"
    }).format(new Date(millis));
  } catch {
    return new Date(millis).toLocaleString();
  }
}

// --- Notifications (EVERY success & error disappears automatically after 3 seconds) ---
function showToast(message, type = "success") {
  const stack = $("toastStack");
  if (!stack || !message) return;
  const item = el("div", `toast-item toast-${type}`, message);
  item.setAttribute("role", type === "error" ? "alert" : "status");
  stack.appendChild(item);
  window.setTimeout(() => {
    item.remove();
  }, NOTIFICATION_AUTO_DISMISS_MS);
}

function setBanner(node, message, show = true, options = {}) {
  if (!node) return;
  const prevTimer = bannerTimers.get(node);
  if (prevTimer) {
    window.clearTimeout(prevTimer);
    bannerTimers.delete(node);
  }
  if (!show || !message) {
    node.classList.add("hidden");
    node.textContent = "";
    return;
  }
  node.textContent = message;
  node.classList.remove("hidden");

  if (!options.persist) {
    const t = window.setTimeout(() => {
      node.classList.add("hidden");
      node.textContent = "";
      bannerTimers.delete(node);
    }, NOTIFICATION_AUTO_DISMISS_MS);
    bannerTimers.set(node, t);
  }

  if (options.toast) {
    const isErr = node.classList.contains("callout-error");
    const isWarn = node.classList.contains("callout-warn");
    showToast(message, isErr ? "error" : isWarn ? "warn" : "success");
  }
}

// --- Theme & Sidebar State (UI preferences only) ---
function getCurrentTheme() {
  return document.documentElement.getAttribute("data-theme") === "dark" ? "dark" : "light";
}

function applyTheme(theme) {
  const next = theme === "dark" ? "dark" : "light";
  document.documentElement.setAttribute("data-theme", next);
  try {
    localStorage.setItem("ordin_admin_theme", next);
  } catch {
    // ignore storage restriction
  }
}

function toggleTheme() {
  applyTheme(getCurrentTheme() === "dark" ? "light" : "dark");
}

function applySidebarCollapsed(collapsed) {
  const isCollapsed = Boolean(collapsed);
  $("sidebar")?.classList.toggle("collapsed", isCollapsed);
  $("appShell")?.classList.toggle("sidebar-collapsed", isCollapsed);
  const btn = $("sidebarCollapseBtn");
  if (btn) {
    btn.setAttribute("aria-label", isCollapsed ? "Expand sidebar" : "Collapse sidebar");
    btn.setAttribute("title", isCollapsed ? "Expand sidebar" : "Collapse sidebar");
  }
  try {
    localStorage.setItem("ordin_admin_sidebar_collapsed", isCollapsed ? "1" : "0");
  } catch {
    // ignore
  }
}

function openMobileSidebar() {
  $("sidebar")?.classList.add("mobile-open");
  $("sidebarBackdrop")?.classList.remove("hidden");
  $("mobileMenuBtn")?.setAttribute("aria-expanded", "true");
}

function closeMobileSidebar() {
  $("sidebar")?.classList.remove("mobile-open");
  $("sidebarBackdrop")?.classList.add("hidden");
  $("mobileMenuBtn")?.setAttribute("aria-expanded", "false");
}

// --- Session Inactivity Monitor (5 min auto sign-out + 30s warning modal) ---
function stopSessionIdleMonitor() {
  if (idleWarningTimerId) {
    window.clearTimeout(idleWarningTimerId);
    idleWarningTimerId = null;
  }
  if (idleCountdownIntervalId) {
    window.clearInterval(idleCountdownIntervalId);
    idleCountdownIntervalId = null;
  }
  idleWarningActive = false;
  $("sessionWarningBackdrop")?.classList.add("hidden");
}

function triggerIdleWarning() {
  if (!state.user || !state.adminProfile) return;
  idleWarningActive = true;
  let secondsLeft = Math.max(1, Math.round(SESSION_WARNING_BEFORE_MS / 1000));
  $("sessionCountdownText").textContent = `${secondsLeft} seconds`;
  $("sessionWarningBackdrop").classList.remove("hidden");

  if (idleCountdownIntervalId) window.clearInterval(idleCountdownIntervalId);
  idleCountdownIntervalId = window.setInterval(async () => {
    secondsLeft -= 1;
    if (secondsLeft <= 0) {
      stopSessionIdleMonitor();
      state.lastAuthError = "You were signed out after 5 minutes of inactivity.";
      await signOut(auth).catch(() => {});
      return;
    }
    $("sessionCountdownText").textContent = `${secondsLeft} second${secondsLeft === 1 ? "" : "s"}`;
  }, 1000);
}

function resetSessionIdleTimer() {
  if (!state.user || !state.adminProfile) return;
  if (idleWarningActive) return;
  if (idleWarningTimerId) window.clearTimeout(idleWarningTimerId);
  const warningDelay = Math.max(1000, SESSION_IDLE_TIMEOUT_MS - SESSION_WARNING_BEFORE_MS);
  idleWarningTimerId = window.setTimeout(triggerIdleWarning, warningDelay);
}

function handleUserActivityEvent() {
  if (!state.user || idleWarningActive) return;
  const now = Date.now();
  if (now - lastActivityRecordedAt < 1000) return;
  lastActivityRecordedAt = now;
  resetSessionIdleTimer();
}

function startSessionIdleMonitor() {
  stopSessionIdleMonitor();
  lastActivityRecordedAt = Date.now();
  resetSessionIdleTimer();
}

// --- Audit Log Writer (append-only, enforced by Firestore rules) ---
async function recordAuditLog({ action, targetType, targetSummary, facultyId = null, itemCount = null }) {
  if (!state.user || !state.adminProfile) return;
  try {
    const now = Date.now();
    const rand = Math.random().toString(36).slice(2, 8);
    const logId = `log_${now}_${rand}`;
    const entry = {
      action,
      targetType,
      targetSummary: String(targetSummary || "").slice(0, 300),
      facultyId: facultyId || null,
      itemCount: typeof itemCount === "number" ? itemCount : null,
      actorUid: state.user.uid,
      actorName: getActorDisplayName().slice(0, 120),
      actorUsername: state.adminProfile.username,
      actorRole: state.adminProfile.role,
      createdAtMillis: now
    };
    await setDoc(doc(db, AUDIT_LOGS_COLLECTION, logId), entry);
    state.auditLogs.unshift({ id: logId, ...entry });
    if (state.auditLogs.length > 50) state.auditLogs.length = 50;
    if (state.route.view === "home" && state.route.kind === "settings") {
      renderAuditLogs();
    }
  } catch {
    // Non-blocking: never break primary action if audit write fails
  }
}

// --- Helpers for Faculty Data ---
function getEffectiveDoc(kind, facultyId) {
  if (kind === "exams") {
    if (state.examDocs[facultyId]) {
      return { doc: state.examDocs[facultyId], isLegacy: false };
    }
    if (facultyId === "computing" && state.legacyExamDoc) {
      return { doc: wrapLegacyExamAsComputing(state.legacyExamDoc), isLegacy: true };
    }
    return { doc: null, isLegacy: false };
  }
  if (state.timetableDocs[facultyId]) {
    return { doc: state.timetableDocs[facultyId], isLegacy: false };
  }
  if (facultyId === "computing" && state.legacyTimetableDoc) {
    return { doc: wrapLegacyTimetableAsComputing(state.legacyTimetableDoc), isLegacy: true };
  }
  return { doc: null, isLegacy: false };
}

function makeVersionDocId(versionStr) {
  const safe = String(versionStr || "v").replace(/[^a-zA-Z0-9_-]+/g, "_").slice(0, 48);
  return `${Date.now()}_${safe}`;
}

function makeSafeDocId(prefix) {
  const rand = Math.random().toString(36).slice(2, 10);
  return `${prefix}_${Date.now()}_${rand}`;
}

// --- Firestore Loading ---
async function loadAllFacultyDocs() {
  const nextTT = {};
  const nextEx = {};
  const tasks = [];

  for (const fac of FACULTIES) {
    tasks.push(
      getDoc(doc(db, TIMETABLE_FACULTIES_COLLECTION, fac.id))
        .then((snap) => {
          if (snap.exists()) nextTT[fac.id] = snap.data();
        })
        .catch(() => {})
    );
    tasks.push(
      getDoc(doc(db, EXAM_FACULTIES_COLLECTION, fac.id))
        .then((snap) => {
          if (snap.exists()) nextEx[fac.id] = snap.data();
        })
        .catch(() => {})
    );
  }

  tasks.push(
    getDoc(doc(db, LEGACY_TIMETABLE_COLLECTION, LEGACY_LATEST_DOC_ID))
      .then((snap) => {
        state.legacyTimetableDoc = snap.exists() ? snap.data() : null;
      })
      .catch(() => {
        state.legacyTimetableDoc = null;
      })
  );
  tasks.push(
    getDoc(doc(db, LEGACY_EXAM_COLLECTION, LEGACY_LATEST_DOC_ID))
      .then((snap) => {
        state.legacyExamDoc = snap.exists() ? snap.data() : null;
      })
      .catch(() => {
        state.legacyExamDoc = null;
      })
  );

  await Promise.all(tasks);
  state.timetableDocs = nextTT;
  state.examDocs = nextEx;
}

async function loadHolidays() {
  try {
    const snap = await getDocs(collection(db, HOLIDAYS_COLLECTION));
    const list = [];
    snap.forEach((d) => {
      const data = d.data() || {};
      if (data.title && data.startDate && data.endDate && data.scopeType) {
        list.push({ id: d.id, ...data });
      }
    });
    state.holidays = list;
  } catch (err) {
    state.holidays = [];
    setBanner($("holidaysError"), `Could not load holidays: ${err?.message || err}`, true);
  }
}

async function loadCampusNotice() {
  try {
    const snap = await getDoc(doc(db, CAMPUS_NOTICES_COLLECTION, CAMPUS_NOTICE_DOC_ID));
    if (snap.exists()) {
      const data = snap.data() || {};
      state.campusNotice = data.active && data.text ? data : null;
    } else {
      state.campusNotice = null;
    }
  } catch (err) {
    state.campusNotice = null;
    setBanner($("noticeError"), `Could not load campus notice: ${err?.message || err}`, true);
  }
}

async function loadInboxMessages() {
  if (!state.user || !state.adminProfile) return;
  try {
    const snap = await getDocs(
      query(collection(db, INBOX_COLLECTION), orderBy("createdAtMillis", "desc"), limit(200))
    );
    const list = [];
    snap.forEach((d) => {
      const data = d.data() || {};
      list.push({ id: d.id, ...data });
    });
    state.inboxMessages = list;
    updateInboxUnreadBadge();
  } catch (err) {
    state.inboxMessages = [];
    updateInboxUnreadBadge();
    if (state.route.view === "inbox") {
      setBanner($("inboxError"), `Could not load inbox: ${err?.message || err}`, true);
    }
  }
}

async function loadDeletedItems() {
  if (!state.user || !state.adminProfile) return;
  try {
    const snap = await getDocs(
      query(collection(db, DELETED_ITEMS_COLLECTION), orderBy("deletedAtMillis", "desc"), limit(150))
    );
    const now = Date.now();
    const active = [];
    const expiredIds = [];
    snap.forEach((d) => {
      const item = { id: d.id, ...(d.data() || {}) };
      if (isTrashItemRecoverable(item, now)) {
        active.push(item);
      } else {
        expiredIds.push(d.id);
      }
    });
    state.deletedItems = active;

    // Auto-purge items older than 30 days in background
    if (expiredIds.length > 0) {
      Promise.all(expiredIds.map((id) => deleteDoc(doc(db, DELETED_ITEMS_COLLECTION, id)).catch(() => {})));
    }
    updateTrashButtonCounts();
  } catch {
    state.deletedItems = [];
    updateTrashButtonCounts();
  }
}

async function loadAuditLogs() {
  if (!state.user || !state.adminProfile) return;
  try {
    const snap = await getDocs(
      query(collection(db, AUDIT_LOGS_COLLECTION), orderBy("createdAtMillis", "desc"), limit(40))
    );
    const list = [];
    snap.forEach((d) => list.push({ id: d.id, ...(d.data() || {}) }));
    state.auditLogs = list;
  } catch {
    state.auditLogs = [];
  }
}

function updateInboxUnreadBadge() {
  const unread = countUnreadInboxMessages(state.inboxMessages);
  const badge = $("inboxUnreadBadge");
  if (!badge) return;
  if (unread > 0) {
    badge.textContent = formatInboxBadgeCount(unread);
    badge.classList.remove("hidden");
  } else {
    badge.textContent = "0";
    badge.classList.add("hidden");
  }
}

function getTrashCountForContext(kind, facultyId = null) {
  const now = Date.now();
  return state.deletedItems.filter((item) => {
    if (!isTrashItemRecoverable(item, now)) return false;
    if (kind && item.kind !== kind) return false;
    if (facultyId && item.facultyId !== facultyId) return false;
    return true;
  }).length;
}

function updateTrashButtonCounts() {
  const { view, kind, facultyId } = state.route;
  if (view === "faculty" && facultyId) {
    const count = getTrashCountForContext(kind, facultyId);
    if ($("openTrashBtn")) $("openTrashBtn").textContent = `Recently deleted (${count})`;
  } else if (view === "home" && (kind === "timetable" || kind === "exams")) {
    const count = getTrashCountForContext(kind, null);
    if ($("homeOpenTrashBtn")) $("homeOpenTrashBtn").textContent = `Recently deleted (${count})`;
  }
}

// --- Routing ---
function parseHashRoute() {
  const raw = window.location.hash.replace(/^#\/?/, "").trim();
  if (!raw) return { view: "home", kind: "timetable", facultyId: null };
  const parts = raw.split("/").filter(Boolean);
  if (parts.length === 1 && parts[0] === "inbox") {
    return { view: "inbox", kind: "inbox", facultyId: null };
  }
  if (parts.length === 1 && parts[0] === "admins") {
    return { view: "admins", kind: "admins", facultyId: null };
  }
  if (parts.length === 1 && parts[0] === "settings") {
    return { view: "home", kind: "settings", facultyId: null };
  }
  if (parts.length === 1 && parts[0] === "exams") {
    return { view: "home", kind: "exams", facultyId: null };
  }
  if (parts.length === 1 && parts[0] === "timetable") {
    return { view: "home", kind: "timetable", facultyId: null };
  }
  if (parts.length === 2 && (parts[0] === "timetable" || parts[0] === "exams")) {
    const fac = getFacultyById(parts[1]);
    if (fac) return { view: "faculty", kind: parts[0], facultyId: fac.id };
  }
  return { view: "home", kind: "timetable", facultyId: null };
}

function navigateTo(hash) {
  closeMobileSidebar();
  if (window.location.hash !== hash) {
    window.location.hash = hash;
  } else {
    handleRouteChange();
  }
}

function handleRouteChange() {
  const next = parseHashRoute();
  const changedPage =
    next.view !== state.route.view ||
    next.kind !== state.route.kind ||
    next.facultyId !== state.route.facultyId;

  state.route = next;
  if (changedPage) {
    state.publishedFilter = "";
    state.selectedPublishedClassKeys = new Set();
    if ($("publishedClassesSearch")) $("publishedClassesSearch").value = "";
    resetUploadWorkspace();
  }
  renderCurrentRoute();
}

function updateSidebarActiveState() {
  const { view, kind } = state.route;
  $("navInbox")?.classList.toggle("active", view === "inbox");
  $("navTimetable")?.classList.toggle("active", (view === "home" || view === "faculty") && kind === "timetable");
  $("navExams")?.classList.toggle("active", (view === "home" || view === "faculty") && kind === "exams");
  $("navSettings")?.classList.toggle("active", view === "home" && kind === "settings");
  $("sidebarProfileBtn")?.classList.toggle("active", view === "admins");

  const mobileTitle = $("mobilePageTitle");
  if (mobileTitle) {
    if (view === "inbox") mobileTitle.textContent = "Inbox";
    else if (view === "admins") mobileTitle.textContent = "Admin management";
    else if (view === "faculty") {
      const fac = getFacultyById(state.route.facultyId);
      mobileTitle.textContent = fac ? fac.name : "Faculty";
    } else if (kind === "exams") mobileTitle.textContent = "Exam Date Sheet";
    else if (kind === "settings") mobileTitle.textContent = "Settings";
    else mobileTitle.textContent = "Timetable";
  }
}

function renderCurrentRoute() {
  if (!state.user || !state.adminProfile) return;
  if ($("headerSubtitle")) $("headerSubtitle").textContent = HEADER_SUBTITLE;

  updateSidebarActiveState();
  updateInboxUnreadBadge();

  $("inboxView").classList.add("hidden");
  $("homeView").classList.add("hidden");
  $("facultyView").classList.add("hidden");
  $("adminsView").classList.add("hidden");

  if (state.route.view === "inbox") {
    $("inboxView").classList.remove("hidden");
    renderInboxView();
    return;
  }

  if (state.route.view === "admins") {
    $("adminsView").classList.remove("hidden");
    renderAdminsAccountView();
    return;
  }

  if (state.route.view === "faculty" && state.route.facultyId) {
    $("facultyView").classList.remove("hidden");
    renderFacultyPage();
    return;
  }

  $("homeView").classList.remove("hidden");
  renderHomeView();
}

// --- INBOX VIEW ---
function renderInboxView() {
  const filtered = filterInboxMessages(state.inboxMessages, {
    query: state.inboxSearch,
    filter: state.inboxFilter
  });
  const total = state.inboxMessages.length;
  const unread = countUnreadInboxMessages(state.inboxMessages);

  $("inboxSubtitle").textContent =
    total === 0
      ? "No suggestions or feedback received yet."
      : `${total} message${total === 1 ? "" : "s"} · ${unread} unread`;

  $("inboxFilterAll").classList.toggle("active", state.inboxFilter === "all");
  $("inboxFilterAll").setAttribute("aria-checked", String(state.inboxFilter === "all"));
  $("inboxFilterUnread").classList.toggle("active", state.inboxFilter === "unread");
  $("inboxFilterUnread").setAttribute("aria-checked", String(state.inboxFilter === "unread"));
  $("inboxFilterRead").classList.toggle("active", state.inboxFilter === "read");
  $("inboxFilterRead").setAttribute("aria-checked", String(state.inboxFilter === "read"));

  // Drop selected IDs that are no longer in the dataset
  const validIds = new Set(state.inboxMessages.map((m) => m.id));
  for (const id of Array.from(state.selectedInboxIds)) {
    if (!validIds.has(id)) state.selectedInboxIds.delete(id);
  }

  const visibleSelectedCount = filtered.filter((m) => state.selectedInboxIds.has(m.id)).length;
  $("inboxSelectAll").checked = filtered.length > 0 && visibleSelectedCount === filtered.length;
  $("inboxSelectAll").indeterminate = visibleSelectedCount > 0 && visibleSelectedCount < filtered.length;
  $("inboxSelectedCount").textContent = `${state.selectedInboxIds.size} selected`;

  const hasSel = state.selectedInboxIds.size > 0;
  $("inboxMarkReadBtn").disabled = !hasSel;
  $("inboxMarkUnreadBtn").disabled = !hasSel;
  $("inboxDeleteSelectedBtn").disabled = !hasSel;
  $("inboxDeleteAllBtn").disabled = total === 0;

  const list = $("inboxList");
  clear(list);

  if (filtered.length === 0) {
    list.appendChild(
      el(
        "div",
        "inbox-empty",
        total === 0
          ? "Inbox is empty. Suggestions sent from the Ordin app will appear here."
          : "No messages match this search or filter."
      )
    );
    return;
  }

  for (const msg of filtered) {
    const isUnread = msg.read !== true;
    const row = el("div", `inbox-row${isUnread ? " is-unread" : ""}`);
    row.setAttribute("role", "listitem");

    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.className = "row-checkbox";
    cb.checked = state.selectedInboxIds.has(msg.id);
    cb.setAttribute("aria-label", `Select message from ${msg.senderName || "user"}`);
    cb.addEventListener("click", (e) => e.stopPropagation());
    cb.addEventListener("change", () => {
      if (cb.checked) state.selectedInboxIds.add(msg.id);
      else state.selectedInboxIds.delete(msg.id);
      renderInboxView();
    });
    row.appendChild(cb);

    const dot = el("span", `inbox-unread-dot${isUnread ? "" : " is-read"}`);
    dot.setAttribute("aria-hidden", "true");
    row.appendChild(dot);

    const main = el("div", "inbox-row-main");
    const top = el("div", "inbox-row-top");
    const senderGroup = el("div", "inbox-row-sender-group");
    senderGroup.appendChild(el("span", "inbox-sender", msg.senderName || msg.senderEmail || "Ordin user"));
    if (msg.userClass) {
      senderGroup.appendChild(el("span", "pill pill-light pill-sm", msg.userClass));
    }
    if (msg.category) {
      senderGroup.appendChild(el("span", "pill pill-light pill-sm", msg.category));
    }
    top.appendChild(senderGroup);
    top.appendChild(el("span", "inbox-date", formatShortDateTime(msg.createdAtMillis)));
    main.appendChild(top);

    const bottom = el("div", "inbox-row-bottom");
    bottom.appendChild(el("span", "inbox-subject", msg.subject || msg.category || "Feedback"));
    bottom.appendChild(el("span", "inbox-preview", formatInboxPreview(msg.message)));
    main.appendChild(bottom);

    row.appendChild(main);

    const actions = el("div", "inbox-row-actions");
    const delBtn = el("button", "btn btn-danger-outline btn-sm", "Delete");
    delBtn.type = "button";
    delBtn.addEventListener("click", (e) => {
      e.stopPropagation();
      confirmDeleteInboxMessages([msg], false);
    });
    actions.appendChild(delBtn);
    row.appendChild(actions);

    row.addEventListener("click", () => openInboxMessage(msg));
    list.appendChild(row);
  }
}

async function openInboxMessage(msg) {
  if (!ensureActiveAdminSession()) return;
  state.activeInboxMessageId = msg.id;

  $("inboxDetailSubject").textContent = msg.subject || msg.category || "Suggestion";
  $("inboxDetailCategory").textContent = msg.category || "Feedback";
  $("inboxDetailClass").textContent = msg.userClass || "No class selected";
  $("inboxDetailDate").textContent = formatDate(msg.createdAtMillis);
  $("inboxDetailSender").textContent = msg.senderName || "Ordin user";
  $("inboxDetailEmail").textContent = msg.senderEmail || "";
  const deviceParts = [];
  if (msg.appVersion) deviceParts.push(`App v${msg.appVersion}`);
  if (msg.deviceInfo) deviceParts.push(msg.deviceInfo);
  $("inboxDetailDevice").textContent = deviceParts.join(" · ");
  $("inboxDetailBody").textContent = msg.message || "";

  $("inboxDetailBackdrop").classList.remove("hidden");

  if (msg.read !== true) {
    await setInboxMessagesReadState([msg.id], true, true);
  }
  syncInboxDetailReadButton();
}

function syncInboxDetailReadButton() {
  const msg = state.inboxMessages.find((m) => m.id === state.activeInboxMessageId);
  if (!msg) return;
  $("inboxDetailToggleReadBtn").textContent = msg.read === true ? "Mark unread" : "Mark read";
}

function closeInboxDetailModal() {
  $("inboxDetailBackdrop").classList.add("hidden");
  state.activeInboxMessageId = null;
}

async function setInboxMessagesReadState(ids, isRead, silent = false) {
  if (!ensureActiveAdminSession() || ids.length === 0) return;
  try {
    const now = Date.now();
    const batch = writeBatch(db);
    for (const id of ids) {
      batch.update(doc(db, INBOX_COLLECTION, id), {
        read: Boolean(isRead),
        readAtMillis: isRead ? now : null,
        readByUid: isRead ? state.user.uid : null
      });
    }
    await batch.commit();

    const idSet = new Set(ids);
    for (const msg of state.inboxMessages) {
      if (idSet.has(msg.id)) {
        msg.read = Boolean(isRead);
        msg.readAtMillis = isRead ? now : null;
      }
    }
    updateInboxUnreadBadge();
    renderInboxView();
    syncInboxDetailReadButton();

    if (!silent) {
      showToast(
        `Marked ${ids.length} message${ids.length === 1 ? "" : "s"} as ${isRead ? "read" : "unread"}.`,
        "success"
      );
    }
  } catch (err) {
    setBanner($("inboxError"), `Could not update messages: ${err?.message || err}`, true, { toast: true });
  }
}

function confirmDeleteInboxMessages(messages, isDeleteAll = false) {
  if (!messages || messages.length === 0) return;
  const count = messages.length;
  openConfirmDialog({
    title: isDeleteAll
      ? `Delete all ${count} inbox message${count === 1 ? "" : "s"}?`
      : `Delete ${count} inbox message${count === 1 ? "" : "s"}?`,
    text: isDeleteAll
      ? `This will permanently delete all ${count} message${count === 1 ? "" : "s"} from the Admin Inbox.`
      : `You are about to delete ${count} selected message${count === 1 ? "" : "s"} from the Admin Inbox.`,
    details: messages
      .slice(0, 5)
      .map((m) => `${m.senderName || "User"} (${m.userClass || "No class"}): ${m.subject || m.category || "Feedback"}`)
      .concat(count > 5 ? [`…and ${count - 5} more message${count - 5 === 1 ? "" : "s"}.`] : []),
    confirmLabel: isDeleteAll ? `Delete all (${count})` : `Delete (${count})`,
    danger: true,
    requireTypedText: isDeleteAll ? "DELETE" : "",
    onConfirm: async () => {
      if (!ensureActiveAdminSession()) return;
      $("confirmProceedBtn").disabled = true;
      $("confirmProceedBtn").textContent = "Deleting…";
      try {
        // Chunk batches in groups of 400 to respect Firestore 500-op batch limit
        for (let i = 0; i < messages.length; i += 400) {
          const chunk = messages.slice(i, i + 400);
          const batch = writeBatch(db);
          for (const m of chunk) {
            batch.delete(doc(db, INBOX_COLLECTION, m.id));
          }
          await batch.commit();
        }

        const removedSet = new Set(messages.map((m) => m.id));
        state.inboxMessages = state.inboxMessages.filter((m) => !removedSet.has(m.id));
        for (const id of removedSet) state.selectedInboxIds.delete(id);
        if (state.activeInboxMessageId && removedSet.has(state.activeInboxMessageId)) {
          closeInboxDetailModal();
        }

        closeConfirmDialog();
        updateInboxUnreadBadge();
        renderInboxView();

        await recordAuditLog({
          action: "inbox_delete",
          targetType: "inbox",
          targetSummary: isDeleteAll
            ? `Deleted all ${count} inbox messages`
            : `Deleted ${count} inbox message${count === 1 ? "" : "s"}`,
          itemCount: count
        });

        setBanner(
          $("inboxToast"),
          `Deleted ${count} message${count === 1 ? "" : "s"}.`,
          true,
          { toast: true }
        );
      } catch (err) {
        closeConfirmDialog();
        setBanner($("inboxError"), `Delete failed: ${err?.message || err}`, true, { toast: true });
      }
    }
  });
}

// --- HOME VIEW (Timetable Faculties, Exam Date Sheet Faculties, or Settings) ---
function renderHomeView() {
  const kind =
    state.route.kind === "exams"
      ? "exams"
      : state.route.kind === "settings"
      ? "settings"
      : "timetable";
  const isExam = kind === "exams";
  const isSettings = kind === "settings";

  if (isSettings) {
    $("homeTitle").textContent = "Settings";
    $("homeLead").textContent = "Manage campus notice banner, live Android widget preview, holidays, and audit activity.";
    $("homeOpenTrashBtn").classList.add("hidden");
    $("facultyCardsGrid").classList.add("hidden");
    $("settingsPanel").classList.remove("hidden");
    renderCampusNoticeForm();
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
    renderSettingsHolidays();
    renderAuditLogs();
    return;
  }

  $("homeTitle").textContent = isExam ? "Exam Date Sheet" : "Timetable";
  $("homeLead").textContent = isExam
    ? "Choose a faculty to upload, preview, bulk delete, or restore exam date sheets."
    : "Choose a faculty to upload, preview, bulk delete, or restore class timetables.";
  $("homeOpenTrashBtn").classList.remove("hidden");
  updateTrashButtonCounts();
  $("settingsPanel").classList.add("hidden");
  $("facultyCardsGrid").classList.remove("hidden");

  const grid = $("facultyCardsGrid");
  clear(grid);

  for (const fac of FACULTIES) {
    const { doc: liveDoc, isLegacy } = getEffectiveDoc(kind, fac.id);
    const card = el("button", "faculty-card");
    card.type = "button";
    card.setAttribute("data-faculty-id", fac.id);
    card.addEventListener("click", () => navigateTo(`#/${kind}/${fac.id}`));

    const top = el("div", "faculty-card-top");
    const head = el("div", "faculty-card-head");
    head.appendChild(el("h2", "faculty-card-name", fac.name));

    if (liveDoc) {
      head.appendChild(el("span", isLegacy ? "pill pill-light" : "pill pill-dark", liveDoc.version || "Live"));
    } else {
      head.appendChild(el("span", "pill pill-light", "Not published yet"));
    }
    top.appendChild(head);
    top.appendChild(el("p", "faculty-card-depts", fac.departments.join(" · ")));

    const meta = el("div", "faculty-card-meta");
    if (liveDoc) {
      const classCount = liveDoc.totalClasses ?? 0;
      const itemCount = isExam ? liveDoc.totalPapers ?? 0 : liveDoc.totalLectures ?? 0;
      const itemLabel = isExam ? "papers" : "lectures";
      meta.appendChild(el("span", "faculty-card-counts", `${classCount} classes · ${itemCount} ${itemLabel}`));
      meta.appendChild(el("span", "faculty-card-date", formatDate(liveDoc.updatedAtMillis)));
    } else {
      meta.appendChild(el("span", "faculty-card-counts", "0 classes"));
      meta.appendChild(el("span", "faculty-card-date", "Not published yet"));
    }

    card.appendChild(top);

    if (liveDoc) {
      const liveData = isExam ? liveDoc.examData : liveDoc.timetableData;
      const liveDepts = [...new Set((liveData?.classes || []).map((c) => c.department).filter(Boolean))];
      if (liveDepts.length > 0 && fac.departments.length > 1) {
        card.appendChild(
          el(
            "p",
            "faculty-card-date",
            `Live departments (${liveDepts.length}/${fac.departments.length}): ${liveDepts.join(", ")}`
          )
        );
      }
    }

    card.appendChild(meta);
    grid.appendChild(card);
  }
}

// --- Audit Log Renderer ---
function renderAuditLogs() {
  const list = $("auditLogList");
  if (!list) return;
  clear(list);

  const logs = state.auditLogs || [];
  $("auditLogCount").textContent =
    logs.length === 0
      ? "No recorded activity yet."
      : `Showing ${logs.length} most recent admin action${logs.length === 1 ? "" : "s"} (append-only).`;

  if (logs.length === 0) {
    list.appendChild(el("div", "inbox-empty", "Publishes, restores, and deletions will be recorded here."));
    return;
  }

  for (const log of logs) {
    const row = el("div", "audit-row");
    const main = el("div", "audit-row-main");
    const head = el("div", "audit-row-head");
    const meta = getAuditActionMeta(log.action);
    head.appendChild(el("span", `pill ${meta.tone} pill-sm`, meta.label));
    head.appendChild(el("span", "audit-summary", log.targetSummary || ""));
    main.appendChild(head);

    const roleText = log.actorRole === "owner" ? "Owner" : "Sub admin";
    main.appendChild(
      el("span", "audit-actor", `${log.actorName || "Admin"} (@${log.actorUsername || "unknown"} · ${roleText})`)
    );
    row.appendChild(main);
    row.appendChild(el("span", "audit-time", formatShortDateTime(log.createdAtMillis)));
    list.appendChild(row);
  }
}

// --- FACULTY PAGE ---
function renderFacultyPage() {
  const { kind, facultyId } = state.route;
  const fac = getFacultyById(facultyId);
  if (!fac) {
    navigateTo("#/timetable");
    return;
  }
  const isExam = kind === "exams";
  const columns = isExam ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  const examples = isExam ? fac.examExamples : fac.timetableExamples;
  const rules = isExam ? fac.examRules : fac.timetableRules;
  const sheetName = isExam ? EXAM_SHEET_NAME : TIMETABLE_SHEET_NAME;
  const { doc: liveDoc, isLegacy } = getEffectiveDoc(kind, fac.id);

  updateTrashButtonCounts();

  $("facultyKindPill").textContent = isExam ? "Exam Date Sheet" : "Timetable";
  $("facultyPageTitle").textContent = fac.name;
  if (liveDoc && fac.departments.length > 1) {
    const liveData = isExam ? liveDoc.examData : liveDoc.timetableData;
    const liveDepts = new Set((liveData?.classes || []).map((c) => String(c.department || "").toLowerCase()));
    const summaryParts = fac.departments.map((d) =>
      liveDepts.has(d.toLowerCase()) ? `${d} (Live)` : `${d} (Pending)`
    );
    $("facultyPageDepts").textContent = summaryParts.join(" · ");
  } else {
    $("facultyPageDepts").textContent = fac.departments.join(" · ");
  }

  const stats = $("facultyLiveStats");
  clear(stats);
  const addHeroStat = (label, value) => {
    const box = el("div", "hero-stat");
    box.appendChild(el("span", "hero-stat-label", label));
    box.appendChild(el("span", "hero-stat-value", value));
    stats.appendChild(box);
  };
  if (liveDoc) {
    addHeroStat("Live version", liveDoc.version || "Live");
    addHeroStat("Classes", String(liveDoc.totalClasses ?? 0));
    addHeroStat(isExam ? "Papers" : "Lectures", String(isExam ? liveDoc.totalPapers ?? 0 : liveDoc.totalLectures ?? 0));
    addHeroStat("Last published", formatDate(liveDoc.updatedAtMillis));
  } else {
    addHeroStat("Status", "Not published yet");
    addHeroStat("Classes", "0");
  }

  if (isLegacy && liveDoc) {
    const itemCount = isExam ? liveDoc.totalPapers ?? 0 : liveDoc.totalLectures ?? 0;
    const itemLabel = isExam ? "papers" : "lectures";
    $("migrationText").textContent =
      `${liveDoc.version} (${liveDoc.totalClasses} classes, ${itemCount} ${itemLabel}) is safe and visible here. Click below to save it into separate Computing storage.`;
    $("migrationBanner").classList.remove("hidden");
  } else {
    $("migrationBanner").classList.add("hidden");
  }

  $("step1Desc").textContent = `Sheet name "${sheetName}" with these ${columns.length} columns (matched regardless of order, letter case, or extra spaces). Showing 2 example rows for ${fac.name}.`;

  const tbl = $("exampleTable");
  clear(tbl);
  const thead = document.createElement("thead");
  const hr = document.createElement("tr");
  for (const col of columns) hr.appendChild(el("th", "", col));
  thead.appendChild(hr);
  tbl.appendChild(thead);

  const tbody = document.createElement("tbody");
  for (const row of examples) {
    const tr = document.createElement("tr");
    for (const val of row) tr.appendChild(el("td", "", val));
    tbody.appendChild(tr);
  }
  tbl.appendChild(tbody);

  const rulesList = $("step1Rules");
  clear(rulesList);
  for (const r of rules) rulesList.appendChild(el("li", "", r));

  $("promptPreview").textContent = isExam ? buildExamPrompt(fac) : buildTimetablePrompt(fac);
  $("copyPromptBtn").textContent = "Copy prompt";

  if (isExam) {
    $("examTitleRow").classList.remove("hidden");
    if (!$("examTitleInput").value.trim()) {
      $("examTitleInput").value = liveDoc?.examData?.title || `${fac.name} Exam Date Sheet`;
    }
  } else {
    $("examTitleRow").classList.add("hidden");
  }

  renderPublishedClasses(kind, fac, liveDoc);
  renderPreviewAndPublish();
}

// --- Published Classes with Bulk Select, Select All, Delete Selected & Delete All ---
function renderPublishedClasses(kind, fac, liveDoc) {
  const card = $("publishedClassesCard");
  const list = $("publishedClassesList");
  if (!card || !list) return;

  const isExam = kind === "exams";
  const allClasses = listPublishedClasses(fac.id, kind, liveDoc);
  clear(list);

  if (allClasses.length === 0) {
    state.selectedPublishedClassKeys.clear();
    card.classList.add("hidden");
    return;
  }

  // Prune stale selections
  const validKeys = new Set(allClasses.map((c) => c.key));
  for (const k of Array.from(state.selectedPublishedClassKeys)) {
    if (!validKeys.has(k)) state.selectedPublishedClassKeys.delete(k);
  }

  card.classList.remove("hidden");
  const kindWord = isExam ? "exam date sheets" : "timetables";
  $("publishedClassesTitle").textContent = `Published ${kindWord} (${allClasses.length} ${allClasses.length === 1 ? "class" : "classes"})`;
  $("publishedClassesSubtitle").textContent =
    "Select individual classes, select all, or delete all. Deleted classes remain recoverable for 30 days.";

  const q = state.publishedFilter.trim().toLowerCase();
  const filtered = q
    ? allClasses.filter((cls) =>
        `${cls.department} ${cls.program} ${cls.semester} ${ordinal(cls.semester)} ${cls.section}`
          .toLowerCase()
          .includes(q)
      )
    : allClasses;

  const visibleSelectedCount = filtered.filter((c) => state.selectedPublishedClassKeys.has(c.key)).length;
  $("publishedSelectAll").checked = filtered.length > 0 && visibleSelectedCount === filtered.length;
  $("publishedSelectAll").indeterminate = visibleSelectedCount > 0 && visibleSelectedCount < filtered.length;
  $("publishedSelectedCount").textContent = `${state.selectedPublishedClassKeys.size} selected`;

  const selCount = state.selectedPublishedClassKeys.size;
  $("deleteSelectedClassesBtn").disabled = selCount === 0;
  $("deleteSelectedClassesBtn").textContent = selCount > 0 ? `Delete selected (${selCount})` : "Delete selected";
  $("deleteAllClassesBtn").disabled = allClasses.length === 0;
  $("deleteAllClassesBtn").textContent = `Delete all (${allClasses.length})`;

  if (filtered.length === 0) {
    list.appendChild(el("div", "inbox-empty", "No published classes match this filter."));
    return;
  }

  for (const cls of filtered) {
    const isChecked = state.selectedPublishedClassKeys.has(cls.key);
    const row = el("div", `published-class-row${isChecked ? " is-selected" : ""}`);

    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.className = "row-checkbox";
    cb.checked = isChecked;
    cb.setAttribute("aria-label", `Select ${cls.program} ${ordinal(cls.semester)} ${cls.section}`);
    cb.addEventListener("change", () => {
      if (cb.checked) state.selectedPublishedClassKeys.add(cls.key);
      else state.selectedPublishedClassKeys.delete(cls.key);
      renderPublishedClasses(kind, fac, liveDoc);
    });
    row.appendChild(cb);

    const info = el("div", "published-class-info");
    const title = el("div", "published-class-title");
    title.appendChild(el("span", "", `${cls.program} · ${ordinal(cls.semester)} Semester · Section ${cls.section}`));
    title.appendChild(el("span", "pill pill-light pill-sm", `${cls.entryCount} ${cls.entryUnit}`));
    info.appendChild(title);
    info.appendChild(el("span", "published-class-sub", `${cls.facultyName} · ${cls.department}`));
    row.appendChild(info);

    const delBtn = el("button", "btn btn-danger-outline btn-sm", "Delete");
    delBtn.type = "button";
    delBtn.addEventListener("click", () => {
      promptBulkDeleteClasses(kind, fac, [cls], false);
    });
    row.appendChild(delBtn);
    list.appendChild(row);
  }
}

function promptBulkDeleteClasses(kind, fac, classesToDelete, isDeleteAll = false) {
  if (!classesToDelete || classesToDelete.length === 0) return;
  const isExam = kind === "exams";
  const count = classesToDelete.length;
  const totalEntries = classesToDelete.reduce((sum, c) => sum + (c.entryCount || 0), 0);
  const entryUnit = isExam ? "papers" : "lectures";
  const kindLabel = isExam ? "exam date sheet" : "timetable";

  const previewDetails = classesToDelete
    .slice(0, 6)
    .map((c) => `${c.program} ${ordinal(c.semester)} ${c.section} (${c.entryCount} ${c.entryUnit})`);
  if (count > 6) {
    previewDetails.push(`…and ${count - 6} more class${count - 6 === 1 ? "" : "es"}.`);
  }
  previewDetails.push(`Total to delete: ${count} class${count === 1 ? "" : "es"} (${totalEntries} ${entryUnit}).`);
  previewDetails.push("Recoverable from Recently deleted for 30 days.");

  openConfirmDialog({
    title: isDeleteAll
      ? `Delete all ${count} classes from ${fac.name}?`
      : `Delete ${count} class${count === 1 ? "" : "es"}?`,
    text: isDeleteAll
      ? `You are about to delete all ${count} published ${kindLabel} class${count === 1 ? "" : "es"} in ${fac.name}. Other faculties stay unchanged.`
      : `You are about to delete ${count} selected ${kindLabel} class${count === 1 ? "" : "es"} from ${fac.name}. Deleted items stay recoverable for 30 days.`,
    details: previewDetails,
    confirmLabel: isDeleteAll ? `Delete all (${count})` : `Delete (${count})`,
    danger: true,
    requireTypedText: isDeleteAll ? "DELETE" : "",
    onConfirm: () =>
      handleConfirmDeletePublishedClasses(
        kind,
        fac.id,
        classesToDelete.map((c) => c.key),
        isDeleteAll
      )
  });
}

async function handleConfirmDeletePublishedClasses(kind, facultyId, targetKeys, isDeleteAll = false) {
  if (!ensureActiveAdminSession()) {
    closeConfirmDialog();
    return;
  }
  const isExam = kind === "exams";
  const fac = getFacultyById(facultyId);
  const { doc: liveDoc } = getEffectiveDoc(kind, facultyId);
  if (!liveDoc || !fac) {
    closeConfirmDialog();
    return;
  }

  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Deleting…";

  try {
    const now = Date.now();
    const publishedBy = getActorDisplayName();
    const result = isExam
      ? deleteClassesFromExamDoc(facultyId, liveDoc, targetKeys, { publishedBy, updatedAtMillis: now })
      : deleteClassesFromTimetableDoc(facultyId, liveDoc, targetKeys, { publishedBy, updatedAtMillis: now });

    // Save 30-day recoverable backup BEFORE removing from live
    const trashId = makeSafeDocId(`trash_${kind}_${facultyId}`);
    const summaryLabels = result.deletedClasses
      .slice(0, 4)
      .map((c) => `${c.program} ${ordinal(c.semester)} ${c.section}`);
    const extraCount = result.deletedClasses.length - summaryLabels.length;
    const summaryText =
      extraCount > 0 ? `${summaryLabels.join(", ")} (+${extraCount} more)` : summaryLabels.join(", ");

    const trashDoc = {
      kind,
      facultyId,
      facultyName: fac.name,
      itemCount: result.deletedClasses.length,
      summary: summaryText.slice(0, 300),
      deletedAtMillis: now,
      expiresAtMillis: now + TRASH_RETENTION_MS,
      deletedByUid: state.user.uid,
      deletedByName: publishedBy.slice(0, 120),
      deletedByUsername: state.adminProfile.username,
      sourceVersion: String(liveDoc.version || "").slice(0, 120),
      classes: result.deletedSnapshots
    };

    await setDoc(doc(db, DELETED_ITEMS_COLLECTION, trashId), trashDoc);
    state.deletedItems.unshift({ id: trashId, ...trashDoc });

    if (result.deletedAll) {
      await deleteFacultySnapshot(kind, facultyId);
    } else {
      await writeFacultySnapshot(kind, facultyId, result.nextPayload);
    }

    for (const k of targetKeys) state.selectedPublishedClassKeys.delete(k);

    await recordAuditLog({
      action: isDeleteAll || result.deletedAll ? "delete_all" : "delete",
      targetType: kind,
      targetSummary: `Deleted ${result.deletedClasses.length} ${isExam ? "exam" : "timetable"} class${result.deletedClasses.length === 1 ? "" : "es"} from ${fac.name}: ${summaryText}`,
      facultyId,
      itemCount: result.deletedClasses.length
    });

    closeConfirmDialog();
    if (state.editableRows.length > 0) runValidationAndRender();
    renderFacultyPage();

    setBanner(
      $("pageToast"),
      `Deleted ${result.deletedClasses.length} class${result.deletedClasses.length === 1 ? "" : "es"} from ${fac.name}. Recoverable for 30 days.`,
      true,
      { toast: true }
    );
  } catch (err) {
    $("confirmProceedBtn").disabled = false;
    $("confirmProceedBtn").textContent = "Delete";
    closeConfirmDialog();
    setBanner($("uploadErrorBox"), `Delete failed: ${err?.message || err}`, true, { toast: true });
  }
}

// --- 30-Day Recently Deleted Modal ---
async function openTrashModal(kind, facultyId = null) {
  if (!ensureActiveAdminSession()) return;
  const fac = facultyId ? getFacultyById(facultyId) : null;
  const isExam = kind === "exams";

  $("trashModalTitle").textContent = fac
    ? `${fac.name} · Recently deleted (30 days)`
    : `${isExam ? "Exam Date Sheet" : "Timetable"} · Recently deleted (30 days)`;
  $("trashModalSubtitle").textContent =
    "Deleted classes remain recoverable here for 30 days before automatic removal.";

  const list = $("trashList");
  clear(list);
  list.appendChild(el("p", "boot-text", "Loading recently deleted items…"));
  $("trashModalBackdrop").classList.remove("hidden");

  await loadDeletedItems();

  const now = Date.now();
  const items = state.deletedItems.filter((item) => {
    if (!isTrashItemRecoverable(item, now)) return false;
    if (kind && item.kind !== kind) return false;
    if (facultyId && item.facultyId !== facultyId) return false;
    return true;
  });

  clear(list);
  if (items.length === 0) {
    list.appendChild(el("p", "step-subtitle", "No deleted items in the last 30 days."));
    return;
  }

  for (const item of items) {
    const row = el("div", "history-item");
    const meta = el("div", "history-item-meta");
    const head = el("div", "admin-user-head");
    head.appendChild(
      el(
        "strong",
        "",
        `${item.facultyName} · ${item.itemCount} class${item.itemCount === 1 ? "" : "es"}`
      )
    );
    head.appendChild(el("span", "pill pill-warn pill-sm", formatTrashDaysLeft(item.expiresAtMillis, now)));
    meta.appendChild(head);
    meta.appendChild(el("span", "", item.summary || ""));
    meta.appendChild(
      el(
        "span",
        "",
        `Deleted by ${item.deletedByName || item.deletedByUsername || "Admin"} · ${formatDate(item.deletedAtMillis)}`
      )
    );
    row.appendChild(meta);

    const actions = el("div", "history-item-actions");
    const restoreBtn = el("button", "btn btn-primary btn-sm", "Restore");
    restoreBtn.type = "button";
    restoreBtn.addEventListener("click", () => handleRestoreTrashItem(item));
    actions.appendChild(restoreBtn);

    const purgeBtn = el("button", "btn btn-danger-outline btn-sm", "Remove");
    purgeBtn.type = "button";
    purgeBtn.addEventListener("click", () => {
      $("trashModalBackdrop").classList.add("hidden");
      openConfirmDialog({
        title: "Permanently remove deleted backup?",
        text: `This permanently deletes the 30-day backup for ${item.itemCount} class${item.itemCount === 1 ? "" : "es"} in ${item.facultyName}. This cannot be undone.`,
        details: [item.summary || ""],
        confirmLabel: "Remove permanently",
        danger: true,
        onConfirm: async () => {
          if (!ensureActiveAdminSession()) return;
          $("confirmProceedBtn").disabled = true;
          try {
            await deleteDoc(doc(db, DELETED_ITEMS_COLLECTION, item.id));
            state.deletedItems = state.deletedItems.filter((x) => x.id !== item.id);
            updateTrashButtonCounts();
            await recordAuditLog({
              action: "purge_trash",
              targetType: item.kind,
              targetSummary: `Permanently removed trash backup (${item.itemCount} classes) for ${item.facultyName}`,
              facultyId: item.facultyId,
              itemCount: item.itemCount
            });
            closeConfirmDialog();
            showToast("Removed deleted backup permanently.", "success");
          } catch (err) {
            closeConfirmDialog();
            showToast(`Could not remove backup: ${err?.message || err}`, "error");
          }
        }
      });
    });
    actions.appendChild(purgeBtn);
    row.appendChild(actions);
    list.appendChild(row);
  }
}

async function handleRestoreTrashItem(item) {
  if (!ensureActiveAdminSession()) return;
  const isExam = item.kind === "exams";
  const { doc: liveDoc } = getEffectiveDoc(item.kind, item.facultyId);

  try {
    const publishedBy = getActorDisplayName();
    const nextPayload = isExam
      ? restoreDeletedClassesToExamDoc(item.facultyId, liveDoc, item.classes, { publishedBy })
      : restoreDeletedClassesToTimetableDoc(item.facultyId, liveDoc, item.classes, { publishedBy });

    await writeFacultySnapshot(item.kind, item.facultyId, nextPayload);
    await deleteDoc(doc(db, DELETED_ITEMS_COLLECTION, item.id));
    state.deletedItems = state.deletedItems.filter((x) => x.id !== item.id);
    updateTrashButtonCounts();

    await recordAuditLog({
      action: "restore_trash",
      targetType: item.kind,
      targetSummary: `Recovered ${item.itemCount} deleted class${item.itemCount === 1 ? "" : "es"} to ${item.facultyName}: ${item.summary}`,
      facultyId: item.facultyId,
      itemCount: item.itemCount
    });

    $("trashModalBackdrop").classList.add("hidden");
    renderCurrentRoute();
    showToast(
      `Restored ${item.itemCount} class${item.itemCount === 1 ? "" : "es"} to ${item.facultyName}.`,
      "success"
    );
  } catch (err) {
    showToast(`Restore failed: ${err?.message || err}`, "error");
  }
}

// --- Upload Workspace ---
function resetUploadWorkspace() {
  state.uploadedFileName = "";
  state.editableRows = [];
  state.skippedEmptyRows = 0;
  state.validation = null;
  state.removedClassKeys = new Set();
  state.editingRowIndex = null;

  if ($("fileInput")) $("fileInput").value = "";
  $("selectedFileLabel")?.classList.add("hidden");
  if ($("selectedFileLabel")) $("selectedFileLabel").textContent = "";
  $("clearUploadBtn")?.classList.add("hidden");
  setBanner($("uploadErrorBox"), "", false);
  setBanner($("uploadNoticeBox"), "", false);
  $("step4Card")?.classList.add("hidden");
  $("step5Card")?.classList.add("hidden");
  $("step2Card")?.classList.add("hidden");
  $("choiceReadyBtn")?.classList.remove("selected");
  $("choiceHelpBtn")?.classList.remove("selected");
  if ($("publishBtn")) $("publishBtn").disabled = true;
}

async function handleFileSelected(fileList) {
  if (!ensureActiveAdminSession()) return;
  if (!fileList || fileList.length === 0) return;
  if (fileList.length > 1) {
    setBanner($("uploadErrorBox"), "Please upload only ONE .xlsx or .csv file at a time.", true, { toast: true });
    return;
  }
  const file = fileList[0];

  // Security validation: extension, filename, non-empty, max size, MIME type
  const fileCheck = validateUploadFileMeta(file, MAX_UPLOAD_FILE_BYTES);
  if (!fileCheck.valid) {
    if ($("fileInput")) $("fileInput").value = "";
    setBanner($("uploadErrorBox"), fileCheck.error, true, { toast: true });
    return;
  }

  const { kind } = state.route;
  const preferredSheet = kind === "exams" ? EXAM_SHEET_NAME : TIMETABLE_SHEET_NAME;

  setBanner($("uploadErrorBox"), "", false);
  setBanner($("uploadNoticeBox"), "", false);
  setBanner($("pageToast"), "", false);

  try {
    const buffer = await file.arrayBuffer();
    const parsed = await readSpreadsheetInput(buffer, file.name, preferredSheet);
    if (parsed.sheetWarning) {
      setBanner($("uploadNoticeBox"), parsed.sheetWarning, true);
    }

    const extracted = extractRowsFromSheet(parsed.rows, kind);
    if (!extracted.ok) {
      resetUploadWorkspace();
      setBanner($("uploadErrorBox"), extracted.errors.join("\n"), true, { toast: true });
      return;
    }

    state.uploadedFileName = file.name;
    state.editableRows = extracted.rows;
    state.skippedEmptyRows = extracted.skippedEmptyRows || 0;
    state.removedClassKeys = new Set();

    const skipSuffix = state.skippedEmptyRows > 0 ? `, ${state.skippedEmptyRows} empty skipped` : "";
    $("selectedFileLabel").textContent = `${file.name} (${extracted.rows.length} rows${skipSuffix})`;
    $("selectedFileLabel").classList.remove("hidden");
    $("clearUploadBtn").classList.remove("hidden");

    runValidationAndRender();
    $("step4Card").scrollIntoView({ behavior: "smooth", block: "start" });
  } catch (err) {
    resetUploadWorkspace();
    setBanner($("uploadErrorBox"), err?.message || "Could not read this file.", true, { toast: true });
  } finally {
    if ($("fileInput")) $("fileInput").value = "";
  }
}

function runValidationAndRender() {
  const { kind, facultyId } = state.route;
  const { doc: liveDoc } = getEffectiveDoc(kind, facultyId);
  const liveData = kind === "exams" ? liveDoc?.examData || null : liveDoc?.timetableData || null;
  state.validation = validateFacultyRows(state.editableRows, facultyId, kind, liveData, {
    skippedEmptyRows: state.skippedEmptyRows
  });
  renderPreviewAndPublish();
}

function renderPreviewAndPublish() {
  const val = state.validation;
  if (!val) {
    $("step4Card")?.classList.add("hidden");
    $("step5Card")?.classList.add("hidden");
    return;
  }

  $("step4Card").classList.remove("hidden");
  $("step5Card").classList.remove("hidden");

  const isExam = val.kind === "exams";
  const columns = isExam ? EXAM_COLUMNS : TIMETABLE_COLUMNS;

  const stats = $("previewStats");
  clear(stats);
  const addStat = (label, value, extraClass = "") => {
    const c = el("div", extraClass ? `stat-card ${extraClass}` : "stat-card");
    c.appendChild(el("span", "stat-label", label));
    c.appendChild(el("span", "stat-value", value));
    stats.appendChild(c);
  };
  addStat("Rows read", val.summary.totalRowsRead);
  addStat("Accepted", val.summary.acceptedRows, val.summary.acceptedRows > 0 ? "stat-card-ok" : "");
  addStat("Rejected", val.summary.rejectedRows, val.summary.rejectedRows > 0 ? "stat-card-err" : "");
  addStat("Classes", val.totalClasses);
  addStat("Added", val.diff.added.length);
  addStat("Changed", val.diff.changed.length);
  addStat("Unchanged", val.diff.unchanged.length);
  addStat("Warnings", val.warnings.length);

  const deptRow = $("deptCountsRow");
  clear(deptRow);
  for (const d of val.departmentTotals) {
    deptRow.appendChild(
      el("span", "pill pill-light", `${d.department}: ${d.classes} classes, ${d.entries} ${isExam ? "papers" : "lectures"}`)
    );
  }

  const breakdownWrap = $("previewBreakdown");
  if (breakdownWrap) {
    clear(breakdownWrap);
    const hasBreakdown =
      val.summary.byProgram.length > 0 ||
      val.summary.bySemester.length > 0 ||
      val.summary.bySection.length > 0;
    if (hasBreakdown) {
      const addBreakdownCard = (title, items, formatItem) => {
        const card = el("div", "breakdown-card");
        card.appendChild(el("h3", "breakdown-title", title));
        const pills = el("div", "breakdown-pills");
        if (items.length === 0) {
          pills.appendChild(el("span", "pill pill-light pill-sm", "None"));
        } else {
          for (const item of items) pills.appendChild(el("span", "pill pill-light pill-sm", formatItem(item)));
        }
        card.appendChild(pills);
        breakdownWrap.appendChild(card);
      };
      const itemUnit = isExam ? "papers" : "lectures";
      addBreakdownCard("By Program", val.summary.byProgram, (p) => `${p.program}: ${p.count} ${itemUnit}`);
      addBreakdownCard("By Semester", val.summary.bySemester, (s) => `${s.label}: ${s.count}`);
      addBreakdownCard("By Section", val.summary.bySection, (s) => `${s.section}: ${s.count}`);
      breakdownWrap.classList.remove("hidden");
    } else {
      breakdownWrap.classList.add("hidden");
    }
  }

  const errPanel = $("errorsPanel");
  const errList = $("errorsList");
  clear(errList);
  if (val.groupedErrors.length > 0) {
    const groupCount = val.groupedErrors.length;
    const rejCount = val.summary.rejectedRows;
    $("errorsTitle").textContent = `${groupCount} error group${groupCount > 1 ? "s" : ""} across ${rejCount} rejected row${rejCount === 1 ? "" : "s"} (must be fixed before publishing)`;
    for (const g of val.groupedErrors) errList.appendChild(el("li", "", g.message));
    errPanel.classList.remove("hidden");
  } else {
    errPanel.classList.add("hidden");
  }

  const warnPanel = $("warningsPanel");
  const warnList = $("warningsList");
  clear(warnList);
  const displayWarnings = val.warnings.filter((w) => w.type !== "missing_live_class");
  if (displayWarnings.length > 0) {
    $("warningsTitle").textContent = `${displayWarnings.length} warning${displayWarnings.length > 1 ? "s" : ""} (please review)`;
    for (const w of displayWarnings) warnList.appendChild(el("li", "", w.message));
    warnPanel.classList.remove("hidden");
  } else {
    warnPanel.classList.add("hidden");
  }

  const preservedBox = $("preservedDeptsPanel");
  if (val.diff.preservedDepartments.length > 0) {
    const keptText = val.diff.preservedDepartments
      .map((d) => `${d.department} (${d.classes} classes, ${d.entries} ${isExam ? "papers" : "lectures"})`)
      .join(", ");
    setBanner(
      preservedBox,
      `Preserved in ${val.faculty.name} (not in this file, will stay live unchanged): ${keptText}.`,
      true,
      { persist: true }
    );
  } else {
    setBanner(preservedBox, "", false);
  }

  const missingPanel = $("missingClassesPanel");
  const missingList = $("missingClassesList");
  clear(missingList);
  if (val.diff.missingFromUpload.length > 0) {
    for (const mc of val.diff.missingFromUpload) {
      const lbl = el("label", "missing-item");
      const cb = document.createElement("input");
      cb.type = "checkbox";
      cb.checked = state.removedClassKeys.has(mc.key);
      cb.addEventListener("change", () => {
        if (cb.checked) state.removedClassKeys.add(mc.key);
        else state.removedClassKeys.delete(mc.key);
        updatePublishBar();
      });
      lbl.appendChild(cb);
      lbl.appendChild(
        el(
          "span",
          "",
          `Delete "${mc.department} / ${mc.program} Sem ${mc.semester} ${mc.section}" (${mc.liveCount} live ${isExam ? "papers" : "lectures"})`
        )
      );
      missingList.appendChild(lbl);
    }
    missingPanel.classList.remove("hidden");
  } else {
    missingPanel.classList.add("hidden");
  }

  const treeWrap = $("previewTree");
  clear(treeWrap);
  for (const [deptName, progMap] of val.tree.entries()) {
    const deptCard = el("div", "tree-dept");
    deptCard.appendChild(el("h3", "tree-dept-title", deptName));

    for (const [progName, semMap] of progMap.entries()) {
      const progBlock = el("div", "tree-program");
      progBlock.appendChild(el("h4", "tree-program-title", progName));

      const sortedSems = [...semMap.keys()].sort((a, b) => a - b);
      for (const semNum of sortedSems) {
        for (const cls of semMap.get(semNum)) {
          const details = document.createElement("details");
          details.className = "tree-class-details";
          const hasRowIssue = cls.rows.some(
            (r) => val.rowErrors.has(r._rowIndex) || val.rowWarnings.has(r._rowIndex)
          );
          if (hasRowIssue || val.totalClasses <= 6) details.open = true;

          const summary = document.createElement("summary");
          summary.className = "tree-class-summary";

          const left = el("span", "tree-class-summary-left");
          left.appendChild(el("span", "", `Semester ${cls.semester} · Section ${cls.section}`));
          left.appendChild(el("span", "pill pill-light pill-sm", `${cls.rows.length} ${isExam ? "papers" : "lectures"}`));
          if (cls.status === "added") left.appendChild(el("span", "pill pill-ok pill-sm", "Added"));
          else if (cls.status === "changed") left.appendChild(el("span", "pill pill-warn pill-sm", "Changed"));
          else left.appendChild(el("span", "pill pill-light pill-sm", "Unchanged"));
          summary.appendChild(left);

          const classErrCount = cls.rows.filter((r) => val.rowErrors.has(r._rowIndex)).length;
          if (classErrCount > 0) summary.appendChild(el("span", "pill pill-err pill-sm", `${classErrCount} error rows`));
          details.appendChild(summary);

          const body = el("div", "tree-class-body");
          const scroll = el("div", "table-scroll");
          const table = el("table", "data-table");

          const thead = document.createElement("thead");
          const hRow = document.createElement("tr");
          const showCols = columns.slice(5);
          for (const c of showCols) hRow.appendChild(el("th", "", c));
          hRow.appendChild(el("th", "", "Actions"));
          thead.appendChild(hRow);
          table.appendChild(thead);

          const tbody = document.createElement("tbody");
          for (const r of cls.rows) {
            const tr = document.createElement("tr");
            if (val.rowErrors.has(r._rowIndex)) tr.classList.add("row-has-error");
            else if (val.rowWarnings.has(r._rowIndex)) tr.classList.add("row-has-warn");

            for (const c of showCols) tr.appendChild(el("td", "", r[c] || ""));

            const actTd = el("td", "row-actions-cell");
            const editBtn = el("button", "btn btn-outline btn-sm", "Edit");
            editBtn.type = "button";
            editBtn.addEventListener("click", () => openRowModal(r._rowIndex));
            const delBtn = el("button", "btn btn-danger-outline btn-sm", "Delete");
            delBtn.type = "button";
            delBtn.addEventListener("click", () => {
              state.editableRows.splice(r._rowIndex, 1);
              runValidationAndRender();
            });
            actTd.appendChild(editBtn);
            actTd.appendChild(delBtn);
            tr.appendChild(actTd);
            tbody.appendChild(tr);
          }

          table.appendChild(tbody);
          scroll.appendChild(table);
          body.appendChild(scroll);
          details.appendChild(body);
          progBlock.appendChild(details);
        }
      }
      deptCard.appendChild(progBlock);
    }
    treeWrap.appendChild(deptCard);
  }

  const rejPanel = $("rejectedRowsPanel");
  const rejTable = $("rejectedRowsTable");
  if (rejPanel && rejTable) {
    clear(rejTable);
    if (val.ungroupedRejectedRows.length > 0) {
      $("rejectedRowsTitle").textContent = `${val.ungroupedRejectedRows.length} rejected row${val.ungroupedRejectedRows.length === 1 ? "" : "s"} with invalid class fields (edit or delete below)`;
      const rHead = document.createElement("thead");
      const rHr = document.createElement("tr");
      rHr.appendChild(el("th", "", "Row #"));
      const previewCols = columns.slice(1, 9);
      for (const c of previewCols) rHr.appendChild(el("th", "", c));
      rHr.appendChild(el("th", "", "Actions"));
      rHead.appendChild(rHr);
      rejTable.appendChild(rHead);

      const rBody = document.createElement("tbody");
      for (const r of val.ungroupedRejectedRows) {
        const tr = document.createElement("tr");
        tr.classList.add("row-has-error");
        tr.appendChild(el("td", "", String(r._rowNumber)));
        for (const c of previewCols) tr.appendChild(el("td", "", r[c] || ""));
        const actTd = el("td", "row-actions-cell");
        const editBtn = el("button", "btn btn-outline btn-sm", "Edit");
        editBtn.type = "button";
        editBtn.addEventListener("click", () => openRowModal(r._rowIndex));
        const delBtn = el("button", "btn btn-danger-outline btn-sm", "Delete");
        delBtn.type = "button";
        delBtn.addEventListener("click", () => {
          state.editableRows.splice(r._rowIndex, 1);
          runValidationAndRender();
        });
        actTd.appendChild(editBtn);
        actTd.appendChild(delBtn);
        tr.appendChild(actTd);
        rBody.appendChild(tr);
      }
      rejTable.appendChild(rBody);
      rejPanel.classList.remove("hidden");
    } else {
      rejPanel.classList.add("hidden");
    }
  }

  updatePublishBar();
}

function updatePublishBar() {
  const val = state.validation;
  const btn = $("publishBtn");
  const note = $("publishStatusText");
  if (!val) {
    btn.disabled = true;
    note.textContent = "";
    return;
  }
  if (!val.isValid) {
    btn.disabled = true;
    const rejCount = val.summary.rejectedRows;
    const groupCount = val.groupedErrors.length;
    note.textContent = `Publish is disabled until ${groupCount} error group${groupCount > 1 ? "s" : ""} (${rejCount} rejected row${rejCount === 1 ? "" : "s"}) ${groupCount > 1 ? "are" : "is"} fixed.`;
    return;
  }
  const deleteCount = state.removedClassKeys.size;
  const keptDeptsCount = val.diff.preservedDepartments.length;
  btn.disabled = false;
  if (deleteCount > 0) {
    note.textContent = `Ready to publish ${val.uploadedDepartments.join(", ")} (${val.totalClasses} classes) and delete ${deleteCount} ticked class${deleteCount > 1 ? "es" : ""}.`;
  } else if (keptDeptsCount > 0) {
    note.textContent = `Ready to publish ${val.uploadedDepartments.join(", ")} (${val.totalClasses} classes). ${keptDeptsCount} other department${keptDeptsCount > 1 ? "s" : ""} in ${val.faculty.name} will stay live unchanged.`;
  } else {
    note.textContent = `Ready to publish ${val.uploadedDepartments.join(", ")} (${val.totalClasses} classes, ${val.summary.acceptedRows} rows) to ${val.faculty.name}.`;
  }
}

// --- Inline Edit / Add Row Modal ---
function openRowModal(rowIndex = null) {
  const { kind, facultyId } = state.route;
  const fac = getFacultyById(facultyId);
  const isExam = kind === "exams";
  const columns = isExam ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  state.editingRowIndex = rowIndex;

  $("rowModalTitle").textContent = rowIndex === null ? "Add row" : "Edit row";
  const fieldsWrap = $("rowModalFields");
  clear(fieldsWrap);

  const existing = rowIndex !== null ? state.editableRows[rowIndex] : null;
  for (const col of columns) {
    const wrap = el("div", "form-row");
    const label = el("label", "field-label", col);
    label.setAttribute("for", `field_${col.replace(/\s+/g, "_")}`);
    wrap.appendChild(label);

    let defaultVal = existing ? existing[col] || "" : "";
    if (!existing && col === "Faculty") defaultVal = fac.name;
    if (!existing && col === "Department") defaultVal = fac.departments[0];
    if (!existing && col === "Frequency") defaultVal = "Weekly";
    if (!existing && col === "Starred") defaultVal = "No";

    let input;
    if (col === "Day") {
      input = document.createElement("select");
      input.className = "text-select";
      for (const d of ["", ...VALID_DAYS]) {
        const opt = document.createElement("option");
        opt.value = d;
        opt.textContent = d || "Select day";
        if (d.toLowerCase() === defaultVal.toLowerCase()) opt.selected = true;
        input.appendChild(opt);
      }
    } else if (col === "Type") {
      input = document.createElement("select");
      input.className = "text-select";
      for (const t of ["", ...VALID_TYPES]) {
        const opt = document.createElement("option");
        opt.value = t;
        opt.textContent = t || "(Blank)";
        if (t.toLowerCase() === defaultVal.toLowerCase()) opt.selected = true;
        input.appendChild(opt);
      }
    } else if (col === "Frequency") {
      input = document.createElement("select");
      input.className = "text-select";
      for (const f of VALID_FREQUENCIES) {
        const opt = document.createElement("option");
        opt.value = f;
        opt.textContent = f;
        if (f.toLowerCase() === defaultVal.toLowerCase()) opt.selected = true;
        input.appendChild(opt);
      }
    } else if (col === "Starred") {
      input = document.createElement("select");
      input.className = "text-select";
      for (const s of ["No", "Yes"]) {
        const opt = document.createElement("option");
        opt.value = s;
        opt.textContent = s;
        if (s.toLowerCase() === defaultVal.toLowerCase()) opt.selected = true;
        input.appendChild(opt);
      }
    } else {
      input = document.createElement("input");
      input.type = "text";
      input.className = "text-input";
      input.value = defaultVal;
    }

    input.id = `field_${col.replace(/\s+/g, "_")}`;
    input.name = col;
    wrap.appendChild(input);
    fieldsWrap.appendChild(wrap);
  }
  $("rowModalBackdrop").classList.remove("hidden");
}

function closeRowModal() {
  $("rowModalBackdrop")?.classList.add("hidden");
  state.editingRowIndex = null;
}

function handleSaveRow(e) {
  e.preventDefault();
  const { kind } = state.route;
  const columns = kind === "exams" ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  const form = $("rowModalForm");
  const nextObj = {};
  for (const col of columns) {
    const input = form.querySelector(`[name="${col}"]`);
    nextObj[col] = input ? input.value.trim() : "";
  }
  if (state.editingRowIndex === null) {
    nextObj._rowNumber = state.editableRows.length + 2;
    state.editableRows.push(nextObj);
  } else {
    nextObj._rowNumber = state.editableRows[state.editingRowIndex]?._rowNumber || state.editingRowIndex + 2;
    state.editableRows[state.editingRowIndex] = nextObj;
  }
  closeRowModal();
  runValidationAndRender();
}

// --- Confirm Dialog (supports typed DELETE guard) ---
function syncConfirmTypedButton() {
  const btn = $("confirmProceedBtn");
  if (!state.confirmRequiredText) {
    btn.disabled = false;
    return;
  }
  const typed = ($("confirmTypedInput").value || "").trim();
  btn.disabled = typed !== state.confirmRequiredText;
}

function openConfirmDialog({
  title,
  text,
  warning = "",
  details,
  confirmLabel,
  danger = false,
  requireTypedText = "",
  onConfirm
}) {
  $("confirmModalTitle").textContent = title;
  $("confirmModalText").textContent = text;
  setBanner($("confirmModalWarning"), warning, Boolean(warning), { persist: true });

  const ul = $("confirmModalDetails");
  clear(ul);
  for (const d of details || []) ul.appendChild(el("li", "", d));

  state.confirmRequiredText = requireTypedText || "";
  const typedWrap = $("confirmTypedWrap");
  const typedInput = $("confirmTypedInput");
  if (state.confirmRequiredText) {
    $("confirmTypedPrompt").textContent = `Type ${state.confirmRequiredText} to confirm`;
    typedInput.value = "";
    typedInput.placeholder = state.confirmRequiredText;
    typedWrap.classList.remove("hidden");
  } else {
    typedInput.value = "";
    typedWrap.classList.add("hidden");
  }

  const btn = $("confirmProceedBtn");
  btn.textContent = confirmLabel || "Confirm";
  btn.classList.toggle("btn-danger", Boolean(danger));
  btn.classList.toggle("btn-primary", !danger);
  syncConfirmTypedButton();

  state.confirmAction = onConfirm;
  $("confirmModalBackdrop").classList.remove("hidden");
  if (state.confirmRequiredText) {
    window.setTimeout(() => typedInput.focus(), 50);
  }
}

function closeConfirmDialog() {
  $("confirmModalBackdrop")?.classList.add("hidden");
  setBanner($("confirmModalWarning"), "", false);
  $("confirmTypedWrap")?.classList.add("hidden");
  if ($("confirmTypedInput")) $("confirmTypedInput").value = "";
  state.confirmRequiredText = "";
  state.confirmAction = null;
}

// --- Atomic Firestore Write & Delete ---
async function writeFacultySnapshot(kind, facultyId, payload) {
  const rootCol = kind === "exams" ? EXAM_FACULTIES_COLLECTION : TIMETABLE_FACULTIES_COLLECTION;
  const facRef = doc(db, rootCol, facultyId);
  const verCol = collection(db, rootCol, facultyId, VERSIONS_SUBCOLLECTION);
  const verRef = doc(verCol, makeVersionDocId(payload.version));

  let oldVersionRefs = [];
  try {
    const snap = await getDocs(query(verCol, orderBy("updatedAtMillis", "desc"), limit(20)));
    if (snap.docs.length >= MAX_HISTORY_VERSIONS) {
      oldVersionRefs = snap.docs.slice(MAX_HISTORY_VERSIONS - 1).map((d) => d.ref);
    }
  } catch {
    oldVersionRefs = [];
  }

  const batch = writeBatch(db);
  batch.set(facRef, payload);
  batch.set(verRef, payload);
  for (const ref of oldVersionRefs) batch.delete(ref);
  await batch.commit();

  if (kind === "exams") state.examDocs[facultyId] = payload;
  else state.timetableDocs[facultyId] = payload;
}

async function deleteFacultySnapshot(kind, facultyId) {
  const isExam = kind === "exams";
  const rootCol = isExam ? EXAM_FACULTIES_COLLECTION : TIMETABLE_FACULTIES_COLLECTION;
  const batch = writeBatch(db);
  batch.delete(doc(db, rootCol, facultyId));

  if (facultyId === "computing") {
    const legacyCol = isExam ? LEGACY_EXAM_COLLECTION : LEGACY_TIMETABLE_COLLECTION;
    batch.delete(doc(db, legacyCol, LEGACY_LATEST_DOC_ID));
  }
  await batch.commit();

  if (isExam) {
    delete state.examDocs[facultyId];
    if (facultyId === "computing") state.legacyExamDoc = null;
  } else {
    delete state.timetableDocs[facultyId];
    if (facultyId === "computing") state.legacyTimetableDoc = null;
  }
}

async function handleConfirmPublish() {
  if (!ensureActiveAdminSession()) {
    closeConfirmDialog();
    return;
  }
  const { kind, facultyId } = state.route;
  const { doc: liveDoc } = getEffectiveDoc(kind, facultyId);
  const isExam = kind === "exams";
  const liveData = isExam ? liveDoc?.examData || null : liveDoc?.timetableData || null;

  const val = validateFacultyRows(state.editableRows, facultyId, kind, liveData, {
    skippedEmptyRows: state.skippedEmptyRows
  });
  state.validation = val;
  if (!val || !val.isValid) {
    closeConfirmDialog();
    renderPreviewAndPublish();
    setBanner($("uploadErrorBox"), "Publish blocked: fix the validation errors shown below before publishing.", true, { toast: true });
    return;
  }

  const removedKeys = Array.from(state.removedClassKeys);
  const publisherName = getActorDisplayName();

  const payload = isExam
    ? buildFacultyExamPayload(facultyId, val.classes, liveDoc?.examData || null, {
        removedClassKeys: removedKeys,
        nextVersion: `Exam V${nextNumericVersion(liveDoc?.examData)}.0`,
        numericVersion: nextNumericVersion(liveDoc?.examData),
        examTitle: $("examTitleInput").value.trim() || `${val.faculty.name} Exam Date Sheet`,
        sourceFileName: state.uploadedFileName,
        publishedBy: publisherName
      })
    : buildFacultyTimetablePayload(facultyId, val.classes, liveDoc?.timetableData || null, {
        removedClassKeys: removedKeys,
        nextVersion: nextVersionString(liveDoc?.version, false),
        sourceFileName: state.uploadedFileName,
        publishedBy: publisherName
      });

  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Publishing…";

  try {
    await writeFacultySnapshot(kind, facultyId, payload);
    await recordAuditLog({
      action: "publish",
      targetType: kind,
      targetSummary: `Published ${val.faculty.name} ${payload.version} (${payload.totalClasses} classes, ${isExam ? payload.totalPapers + " papers" : payload.totalLectures + " lectures"})`,
      facultyId,
      itemCount: payload.totalClasses
    });
    closeConfirmDialog();
    resetUploadWorkspace();
    renderFacultyPage();
    setBanner(
      $("pageToast"),
      `Published ${val.faculty.name} ${payload.version} (${payload.totalClasses} classes).`,
      true,
      { toast: true }
    );
  } catch (err) {
    $("confirmProceedBtn").disabled = false;
    $("confirmProceedBtn").textContent = "Confirm & publish";
    closeConfirmDialog();
    setBanner($("uploadErrorBox"), `Publish failed: ${err?.message || err}`, true, { toast: true });
  }
}

async function handleMigrateLegacy() {
  if (!ensureActiveAdminSession()) return;
  const { kind, facultyId } = state.route;
  if (facultyId !== "computing") return;
  const { doc: liveDoc, isLegacy } = getEffectiveDoc(kind, facultyId);
  if (!isLegacy || !liveDoc) return;

  const btn = $("migrateBtn");
  btn.disabled = true;
  btn.textContent = "Moving…";
  try {
    await writeFacultySnapshot(kind, "computing", liveDoc);
    await recordAuditLog({
      action: "publish",
      targetType: kind,
      targetSummary: `Migrated legacy Computing ${liveDoc.version} (${liveDoc.totalClasses} classes)`,
      facultyId: "computing",
      itemCount: liveDoc.totalClasses
    });
    renderFacultyPage();
    setBanner(
      $("pageToast"),
      `Computing live data (${liveDoc.version}, ${liveDoc.totalClasses} classes) is now stored separately.`,
      true,
      { toast: true }
    );
  } catch (err) {
    setBanner($("uploadErrorBox"), `Move failed: ${err?.message || err}`, true, { toast: true });
  } finally {
    btn.disabled = false;
    btn.textContent = "Move to Computing";
  }
}

// --- Version History & Restore ---
async function openHistoryModal() {
  if (!ensureActiveAdminSession()) return;
  const { kind, facultyId } = state.route;
  const fac = getFacultyById(facultyId);
  if (!fac) return;
  const isExam = kind === "exams";
  const rootCol = isExam ? EXAM_FACULTIES_COLLECTION : TIMETABLE_FACULTIES_COLLECTION;
  const list = $("historyList");
  clear(list);

  $("historyModalTitle").textContent = `${fac.name} · History & Restore`;
  $("historyModalSubtitle").textContent = isExam
    ? "Saved exam date sheet versions for this faculty (up to 5 kept)."
    : "Saved timetable versions for this faculty (up to 5 kept).";

  list.appendChild(el("p", "boot-text", "Loading versions…"));
  $("historyModalBackdrop").classList.remove("hidden");

  const items = [];
  try {
    const snap = await getDocs(
      query(collection(db, rootCol, facultyId, VERSIONS_SUBCOLLECTION), orderBy("updatedAtMillis", "desc"), limit(MAX_HISTORY_VERSIONS))
    );
    snap.forEach((d) => items.push({ id: d.id, data: d.data(), source: "faculty" }));
  } catch {
    // ignore if empty
  }

  if (facultyId === "computing") {
    try {
      const legacyCol = isExam ? LEGACY_EXAM_COLLECTION : LEGACY_TIMETABLE_COLLECTION;
      const lSnap = await getDocs(query(collection(db, legacyCol), orderBy("updatedAtMillis", "desc"), limit(5)));
      lSnap.forEach((d) => {
        if (d.id === LEGACY_LATEST_DOC_ID) return;
        const wrapped = isExam ? wrapLegacyExamAsComputing(d.data()) : wrapLegacyTimetableAsComputing(d.data());
        if (wrapped && !items.some((x) => x.data.version === wrapped.version && x.data.updatedAtMillis === wrapped.updatedAtMillis)) {
          items.push({ id: d.id, data: wrapped, source: "legacy" });
        }
      });
    } catch {
      // ignore
    }
  }

  clear(list);
  if (items.length === 0) {
    list.appendChild(el("p", "step-subtitle", "No previous versions saved for this faculty yet."));
    return;
  }

  items.sort((a, b) => (b.data.updatedAtMillis || 0) - (a.data.updatedAtMillis || 0));
  for (const item of items.slice(0, MAX_HISTORY_VERSIONS)) {
    const d = item.data;
    const row = el("div", "history-item");
    const meta = el("div", "history-item-meta");
    const countText = isExam
      ? `${d.totalClasses ?? 0} classes · ${d.totalPapers ?? 0} papers`
      : `${d.totalClasses ?? 0} classes · ${d.totalLectures ?? 0} lectures`;
    meta.appendChild(el("strong", "", `${d.version || "Version"} (${countText})`));
    meta.appendChild(el("span", "", `${formatDate(d.updatedAtMillis)}${d.sourceFileName ? " · " + d.sourceFileName : ""}`));
    row.appendChild(meta);

    const restoreBtn = el("button", "btn btn-outline btn-sm", "Restore");
    restoreBtn.type = "button";
    restoreBtn.addEventListener("click", () => {
      $("historyModalBackdrop").classList.add("hidden");
      openConfirmDialog({
        title: `Restore ${d.version}?`,
        text: `This will restore ${fac.name} to ${d.version}. Other faculties will not be changed.`,
        details: [
          `Classes: ${d.totalClasses ?? 0}`,
          `${isExam ? "Papers" : "Lectures"}: ${isExam ? d.totalPapers ?? 0 : d.totalLectures ?? 0}`,
          `Original publish date: ${formatDate(d.updatedAtMillis)}`
        ],
        confirmLabel: `Restore ${d.version}`,
        onConfirm: async () => {
          if (!ensureActiveAdminSession()) return;
          $("confirmProceedBtn").disabled = true;
          $("confirmProceedBtn").textContent = "Restoring…";
          try {
            const restored = {
              ...d,
              facultyId,
              facultyName: fac.name,
              updatedAtMillis: Date.now(),
              publishedBy: getActorDisplayName()
            };
            await writeFacultySnapshot(kind, facultyId, restored);
            await recordAuditLog({
              action: "restore",
              targetType: kind,
              targetSummary: `Restored ${fac.name} to ${restored.version} (${restored.totalClasses ?? 0} classes)`,
              facultyId,
              itemCount: restored.totalClasses ?? 0
            });
            closeConfirmDialog();
            renderFacultyPage();
            setBanner($("pageToast"), `Restored ${fac.name} to ${restored.version}.`, true, { toast: true });
          } catch (err) {
            closeConfirmDialog();
            setBanner($("uploadErrorBox"), `Restore failed: ${err?.message || err}`, true, { toast: true });
          }
        }
      });
    });
    row.appendChild(restoreBtn);
    list.appendChild(row);
  }
}

// --- Template Download & Copy Prompt ---
function handleDownloadTemplate() {
  const { kind, facultyId } = state.route;
  const fac = getFacultyById(facultyId);
  if (!fac) return;
  const isExam = kind === "exams";
  const sheetName = isExam ? EXAM_SHEET_NAME : TIMETABLE_SHEET_NAME;
  const cols = isExam ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  const bytes = buildXlsxBytes(sheetName, cols, []);
  const blob = new Blob([bytes], {
    type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
  });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = `ordin_${fac.id}_${isExam ? "exams" : "timetable"}_template.xlsx`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

async function handleCopyPrompt() {
  const text = $("promptPreview").textContent;
  const btn = $("copyPromptBtn");
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    const ta = document.createElement("textarea");
    ta.value = text;
    ta.style.position = "fixed";
    ta.style.opacity = "0";
    document.body.appendChild(ta);
    ta.select();
    document.execCommand("copy");
    ta.remove();
  }
  btn.textContent = "Copied";
  showToast("Prompt copied to clipboard.", "success");
  setTimeout(() => {
    if (btn.textContent === "Copied") btn.textContent = "Copy prompt";
  }, 2500);
}

// --- Settings: Holidays ---
function populateHolidayFacultySelect(selectedFacultyId = "") {
  const sel = $("holidayFacultySelect");
  clear(sel);
  const ph = document.createElement("option");
  ph.value = "";
  ph.textContent = "Choose faculty…";
  sel.appendChild(ph);
  for (const fac of FACULTIES) {
    const opt = document.createElement("option");
    opt.value = fac.id;
    opt.textContent = fac.name;
    if (fac.id === selectedFacultyId) opt.selected = true;
    sel.appendChild(opt);
  }
}

function populateHolidayDeptSelect(facultyId, selectedDept = "") {
  const sel = $("holidayDeptSelect");
  clear(sel);
  const ph = document.createElement("option");
  ph.value = "";
  ph.textContent = "Choose department…";
  sel.appendChild(ph);
  const fac = getFacultyById(facultyId);
  if (!fac) return;
  for (const dept of fac.departments) {
    const opt = document.createElement("option");
    opt.value = dept;
    opt.textContent = dept;
    if (dept.toLowerCase() === String(selectedDept || "").toLowerCase()) opt.selected = true;
    sel.appendChild(opt);
  }
}

function populateHolidayProgramSelect(facultyId, selectedProgram = "") {
  const sel = $("holidayProgramSelect");
  clear(sel);
  const ph = document.createElement("option");
  ph.value = "";
  ph.textContent = "Choose program…";
  sel.appendChild(ph);
  const programs = collectProgramsForFaculty(
    facultyId,
    "",
    state.timetableDocs,
    state.examDocs,
    state.legacyTimetableDoc,
    state.legacyExamDoc
  );
  let matched = false;
  for (const prog of programs) {
    const opt = document.createElement("option");
    opt.value = prog.code;
    opt.textContent = prog.label;
    opt.dataset.department = prog.department || "";
    if (selectedProgram && prog.code.toLowerCase() === selectedProgram.toLowerCase()) {
      opt.selected = true;
      matched = true;
    }
    sel.appendChild(opt);
  }
  const customOpt = document.createElement("option");
  customOpt.value = "__custom__";
  customOpt.textContent = "Other program (enter manually)…";
  if (selectedProgram && !matched) customOpt.selected = true;
  sel.appendChild(customOpt);

  const useCustom = sel.value === "__custom__";
  $("holidayProgramCustomWrap").classList.toggle("hidden", !useCustom);
  $("holidayProgramCustomInput").value = useCustom && selectedProgram ? selectedProgram : "";
}

function setHolidayDateMode(mode) {
  const next = mode === "range" ? "range" : "single";
  state.holidayDateMode = next;
  const isRange = next === "range";
  $("holidayModeSingle").classList.toggle("active", !isRange);
  $("holidayModeSingle").setAttribute("aria-checked", String(!isRange));
  $("holidayModeRange").classList.toggle("active", isRange);
  $("holidayModeRange").setAttribute("aria-checked", String(isRange));
  $("holidayStartLabel").textContent = isRange ? "From" : "Date";
  $("holidayEndDateWrap").classList.toggle("hidden", !isRange);
  if (isRange && !$("holidayEndDate").value && $("holidayStartDate").value) {
    $("holidayEndDate").value = $("holidayStartDate").value;
  }
}

function syncHolidayScopeFields(preserve = {}) {
  const scope = $("holidayScopeSelect").value;
  const needFaculty = scope === "faculty" || scope === "department" || scope === "program";
  const needDept = scope === "department";
  const needProgram = scope === "program";

  $("holidayFacultyWrap").classList.toggle("hidden", !needFaculty);
  $("holidayDeptWrap").classList.toggle("hidden", !needDept);
  $("holidayProgramWrap").classList.toggle("hidden", !needProgram);
  if (!needProgram) $("holidayProgramCustomWrap").classList.add("hidden");

  if (needFaculty) {
    const currentFac = preserve.facultyId !== undefined ? preserve.facultyId : $("holidayFacultySelect").value;
    populateHolidayFacultySelect(currentFac);
    const chosenFac = $("holidayFacultySelect").value;
    if (needDept) {
      populateHolidayDeptSelect(chosenFac, preserve.department !== undefined ? preserve.department : $("holidayDeptSelect").value);
    }
    if (needProgram) {
      populateHolidayProgramSelect(chosenFac, preserve.program !== undefined ? preserve.program : "");
    }
  }
}

function resetHolidayForm() {
  state.editingHolidayId = null;
  $("holidayFormTitle").textContent = "Add holiday";
  $("holidaySubmitBtn").textContent = "Review & save holiday";
  $("cancelHolidayEditBtn").classList.add("hidden");
  $("holidayForm").reset();
  setHolidayDateMode("single");
  $("holidayScopeSelect").value = "university";
  syncHolidayScopeFields({ facultyId: "", department: "", program: "" });
}

function startEditHoliday(holiday) {
  state.editingHolidayId = holiday.id;
  setBanner($("holidaysToast"), "", false);
  setBanner($("holidaysError"), "", false);

  $("holidayFormTitle").textContent = `Edit holiday: ${holiday.title}`;
  $("holidaySubmitBtn").textContent = "Review & update holiday";
  $("cancelHolidayEditBtn").classList.remove("hidden");

  $("holidayTitleInput").value = holiday.title || "";
  const isRange = Boolean(holiday.endDate && holiday.endDate !== holiday.startDate);
  setHolidayDateMode(isRange ? "range" : "single");
  $("holidayStartDate").value = holiday.startDate || "";
  $("holidayEndDate").value = holiday.endDate || holiday.startDate || "";
  $("holidayScopeSelect").value = holiday.scopeType || "university";

  syncHolidayScopeFields({
    facultyId: holiday.facultyId || "",
    department: holiday.department || "",
    program: holiday.program || ""
  });
  $("holidayFormCard").scrollIntoView({ behavior: "smooth", block: "start" });
}

function renderHolidayRow(holiday, isPast) {
  const row = el("div", "holiday-row");
  const meta = el("div", "holiday-meta");
  const head = el("div", "holiday-head");

  head.appendChild(el("strong", "", holiday.title));
  head.appendChild(
    el("span", isPast ? "pill pill-light pill-sm" : "pill pill-dark pill-sm", formatHolidayDateSummary(holiday.startDate, holiday.endDate))
  );
  head.appendChild(el("span", "pill pill-light pill-sm", formatHolidayScopeLabel(holiday)));
  meta.appendChild(head);

  const addedBy = holiday.createdByName || "Admin";
  const editedNote =
    holiday.updatedByName && holiday.updatedAtMillis && holiday.createdAtMillis && holiday.updatedAtMillis > holiday.createdAtMillis
      ? ` · Updated by ${holiday.updatedByName}`
      : "";
  meta.appendChild(el("span", "holiday-sub", `Added by ${addedBy}${editedNote}`));
  row.appendChild(meta);

  const actions = el("div", "holiday-actions");
  const editBtn = el("button", "btn btn-outline btn-sm", "Edit");
  editBtn.type = "button";
  editBtn.addEventListener("click", () => startEditHoliday(holiday));
  actions.appendChild(editBtn);

  const deleteBtn = el("button", "btn btn-danger-outline btn-sm", "Delete");
  deleteBtn.type = "button";
  deleteBtn.addEventListener("click", () => {
    openConfirmDialog({
      title: `Delete "${holiday.title}"?`,
      text: "Deleting this holiday will restore normal classes and reminders on the next app sync.",
      details: [
        `Title: ${holiday.title}`,
        `Dates: ${formatHolidayDateSummary(holiday.startDate, holiday.endDate)}`,
        `Scope: ${formatHolidayScopeLabel(holiday)}`,
        `Added by: ${addedBy}`
      ],
      confirmLabel: "Delete holiday",
      danger: true,
      onConfirm: () => handleConfirmDeleteHoliday(holiday)
    });
  });
  actions.appendChild(deleteBtn);
  row.appendChild(actions);
  return row;
}

function renderSettingsHolidays() {
  if (!$("holidayFacultySelect").options.length) populateHolidayFacultySelect("");
  syncHolidayScopeFields();

  const { upcoming, past } = splitUpcomingAndPastHolidays(state.holidays, getKarachiTodayDateKey());
  const upList = $("upcomingHolidaysList");
  const pastList = $("pastHolidaysList");
  clear(upList);
  clear(pastList);

  $("upcomingHolidaysCount").textContent =
    upcoming.length === 0 ? "No upcoming holidays scheduled." : `${upcoming.length} upcoming ${upcoming.length === 1 ? "holiday" : "holidays"}`;
  $("pastHolidaysCount").textContent =
    past.length === 0 ? "No past holidays recorded." : `${past.length} past ${past.length === 1 ? "holiday" : "holidays"}`;

  if (upcoming.length === 0) upList.appendChild(el("p", "step-subtitle", "No upcoming holidays yet. Add one above."));
  else for (const h of upcoming) upList.appendChild(renderHolidayRow(h, false));

  if (past.length === 0) pastList.appendChild(el("p", "step-subtitle", "No past holidays."));
  else for (const h of past) pastList.appendChild(renderHolidayRow(h, true));
}

function handleHolidayFormSubmit(e) {
  e.preventDefault();
  setBanner($("holidaysToast"), "", false);
  setBanner($("holidaysError"), "", false);

  const scopeType = $("holidayScopeSelect").value;
  const programSelectVal = $("holidayProgramSelect").value;
  const programVal =
    scopeType === "program"
      ? programSelectVal === "__custom__"
        ? $("holidayProgramCustomInput").value
        : programSelectVal
      : "";
  const selectedProgOpt =
    scopeType === "program" && programSelectVal && programSelectVal !== "__custom__"
      ? $("holidayProgramSelect").selectedOptions[0]
      : null;

  const validated = validateHolidayInput({
    title: $("holidayTitleInput").value,
    dateMode: state.holidayDateMode,
    startDate: $("holidayStartDate").value,
    endDate: $("holidayEndDate").value,
    scopeType,
    facultyId: $("holidayFacultySelect").value,
    department: scopeType === "department" ? $("holidayDeptSelect").value : selectedProgOpt?.dataset?.department || "",
    program: programVal
  });

  if (!validated.ok) {
    setBanner($("holidaysError"), validated.error, true, { toast: true });
    return;
  }

  const holidayData = validated.value;
  const overlaps = findOverlappingExamPapers(holidayData, state.examDocs, state.legacyExamDoc);

  let warningText = "";
  if (overlaps.length > 0) {
    const sample = overlaps
      .slice(0, 4)
      .map((p) => `${formatShortDateKey(p.date)}: ${p.program} ${p.title || p.code}`.trim())
      .join("\n");
    const extra = overlaps.length > 4 ? `\n…and ${overlaps.length - 4} more published exam paper(s).` : "";
    warningText = `Warning: ${overlaps.length} published exam ${overlaps.length === 1 ? "paper falls" : "papers fall"} on these dates in this scope. Exam papers will stay visible; only lectures will be cancelled.\n${sample}${extra}`;
  }

  const isEdit = Boolean(state.editingHolidayId);
  const existing = isEdit ? state.holidays.find((h) => h.id === state.editingHolidayId) : null;

  openConfirmDialog({
    title: isEdit ? `Update "${holidayData.title}"?` : `Save "${holidayData.title}"?`,
    text: isEdit
      ? "Review the updated holiday summary before saving."
      : "Review the holiday summary before saving. Students and teachers in this scope will update on the next sync.",
    warning: warningText,
    details: [
      `Title: ${holidayData.title}`,
      `Dates: ${formatHolidayDateSummary(holidayData.startDate, holidayData.endDate)}`,
      `Scope: ${formatHolidayScopeLabel(holidayData)}`,
      "Effect: Cancels lectures and lecture reminders only. Exam papers stay visible."
    ],
    confirmLabel: isEdit ? "Save changes" : "Save holiday",
    onConfirm: () => handleConfirmSaveHoliday(holidayData, existing)
  });
}

async function handleConfirmSaveHoliday(holidayData, existingHoliday) {
  if (!ensureActiveAdminSession()) {
    closeConfirmDialog();
    return;
  }
  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = existingHoliday ? "Saving…" : "Adding…";

  try {
    const now = Date.now();
    const actorName = getActorDisplayName();
    const actorUid = state.user?.uid || "";

    const docId = existingHoliday ? existingHoliday.id : makeHolidayDocId(holidayData.title, holidayData.startDate);
    const payload = {
      title: holidayData.title,
      startDate: holidayData.startDate,
      endDate: holidayData.endDate,
      scopeType: holidayData.scopeType,
      facultyId: holidayData.facultyId || null,
      facultyName: holidayData.facultyName || null,
      department: holidayData.department || null,
      program: holidayData.program || null,
      createdByUid: existingHoliday?.createdByUid || actorUid,
      createdByName: existingHoliday?.createdByName || actorName,
      createdAtMillis: existingHoliday?.createdAtMillis || now,
      updatedByUid: actorUid,
      updatedByName: actorName,
      updatedAtMillis: now
    };

    await setDoc(doc(db, HOLIDAYS_COLLECTION, docId), payload);
    await recordAuditLog({
      action: "holiday_save",
      targetType: "holiday",
      targetSummary: `${existingHoliday ? "Updated" : "Added"} holiday "${holidayData.title}" (${formatHolidayDateSummary(holidayData.startDate, holidayData.endDate)})`,
      facultyId: holidayData.facultyId || null
    });

    closeConfirmDialog();
    resetHolidayForm();
    await loadHolidays();
    renderSettingsHolidays();
    renderLiveWidgetPreview();
    setBanner(
      $("holidaysToast"),
      existingHoliday ? `Updated holiday "${holidayData.title}".` : `Saved holiday "${holidayData.title}".`,
      true,
      { toast: true }
    );
  } catch (err) {
    closeConfirmDialog();
    setBanner($("holidaysError"), `Could not save holiday: ${err?.message || err}`, true, { toast: true });
  }
}

async function handleConfirmDeleteHoliday(holiday) {
  if (!ensureActiveAdminSession()) {
    closeConfirmDialog();
    return;
  }
  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Deleting…";
  try {
    await deleteDoc(doc(db, HOLIDAYS_COLLECTION, holiday.id));
    await recordAuditLog({
      action: "holiday_delete",
      targetType: "holiday",
      targetSummary: `Deleted holiday "${holiday.title}" (${formatHolidayDateSummary(holiday.startDate, holiday.endDate)})`,
      facultyId: holiday.facultyId || null
    });
    closeConfirmDialog();
    if (state.editingHolidayId === holiday.id) resetHolidayForm();
    await loadHolidays();
    renderSettingsHolidays();
    renderLiveWidgetPreview();
    setBanner($("holidaysToast"), `Deleted holiday "${holiday.title}".`, true, { toast: true });
  } catch (err) {
    closeConfirmDialog();
    setBanner($("holidaysError"), `Could not delete holiday: ${err?.message || err}`, true, { toast: true });
  }
}

// --- Campus Notice & Live Widget Preview ---
function populateNoticeFacultySelect(selectedId = FACULTIES[0].id) {
  const sel = $("noticeFacultySelect");
  clear(sel);
  for (const fac of FACULTIES) {
    const opt = el("option", "", fac.name);
    opt.value = fac.id;
    if (fac.id === selectedId) opt.selected = true;
    sel.appendChild(opt);
  }
}

function updateNoticeCharCounter() {
  const text = $("noticeTextInput").value || "";
  const counter = $("noticeCharCount");
  counter.textContent = `${text.length} / ${CAMPUS_NOTICE_MAX_LENGTH}`;
  counter.classList.toggle("over", text.length > CAMPUS_NOTICE_MAX_LENGTH);
}

function syncNoticeScopeField() {
  const isFac = $("noticeScopeSelect").value === "faculty";
  $("noticeFacultyWrap").classList.toggle("hidden", !isFac);
}

function getDraftNoticeForPreview() {
  const draftText = ($("noticeTextInput").value || "").trim();
  if (!draftText) return null;
  const scopeType = $("noticeScopeSelect").value === "faculty" ? "faculty" : "university";
  const facultyId = scopeType === "faculty" ? $("noticeFacultySelect").value : null;
  const expiresOn = ($("noticeExpiresInput").value || "").trim() || null;
  return {
    active: true,
    text: draftText.slice(0, CAMPUS_NOTICE_MAX_LENGTH),
    scopeType,
    facultyId,
    expiresOn
  };
}

function renderCampusNoticeForm() {
  populateNoticeFacultySelect(state.campusNotice?.facultyId || FACULTIES[0].id);
  const active = state.campusNotice;
  const pill = $("noticeStatusPill");
  const meta = $("noticeMetaText");
  const clearBtn = $("clearNoticeBtn");

  if (active && active.active && active.text) {
    $("noticeTextInput").value = active.text;
    $("noticeScopeSelect").value = active.scopeType === "faculty" ? "faculty" : "university";
    if (active.facultyId) $("noticeFacultySelect").value = active.facultyId;
    $("noticeExpiresInput").value = active.expiresOn || "";

    const todayKey = getKarachiTodayDateKey();
    const isExpired = Boolean(active.expiresOn && todayKey > active.expiresOn);
    pill.textContent = isExpired ? "Expired" : "Live on widget";
    pill.className = isExpired ? "pill pill-warn" : "pill pill-ok";

    const parts = [formatCampusNoticeScope(active)];
    if (active.expiresOn) parts.push(`Expires after ${formatShortDateKey(active.expiresOn)}`);
    if (active.updatedByName) parts.push(`Updated by ${active.updatedByName}`);
    if (active.updatedAtMillis) parts.push(formatDate(active.updatedAtMillis));
    meta.textContent = parts.join(" · ");
    clearBtn.classList.remove("hidden");
  } else {
    $("noticeTextInput").value = "";
    $("noticeScopeSelect").value = "university";
    $("noticeExpiresInput").value = "";
    pill.textContent = "No active notice";
    pill.className = "pill pill-light";
    meta.textContent = "Type a short notice to preview it live on the Android widget.";
    clearBtn.classList.add("hidden");
  }
  syncNoticeScopeField();
  updateNoticeCharCounter();
}

async function handleCampusNoticeSubmit(e) {
  e.preventDefault();
  if (!ensureActiveAdminSession()) return;
  setBanner($("noticeToast"), "", false);
  setBanner($("noticeError"), "", false);

  const validated = validateCampusNoticeInput({
    text: $("noticeTextInput").value,
    scopeType: $("noticeScopeSelect").value,
    facultyId: $("noticeFacultySelect").value,
    expiresOn: $("noticeExpiresInput").value
  });
  if (!validated.ok) {
    setBanner($("noticeError"), validated.error, true, { toast: true });
    return;
  }

  const btn = $("publishNoticeBtn");
  btn.disabled = true;
  btn.textContent = "Publishing…";

  try {
    const payload = {
      ...validated.value,
      updatedByUid: state.user?.uid || "",
      updatedByName: getActorDisplayName(),
      updatedAtMillis: Date.now()
    };
    await setDoc(doc(db, CAMPUS_NOTICES_COLLECTION, CAMPUS_NOTICE_DOC_ID), payload);
    state.campusNotice = payload;
    await recordAuditLog({
      action: "notice_save",
      targetType: "notice",
      targetSummary: `Published campus notice: "${payload.text}"`,
      facultyId: payload.facultyId || null
    });
    renderCampusNoticeForm();
    renderLiveWidgetPreview();
    setBanner($("noticeToast"), "Campus notice published to the Android widget and Home screen.", true, { toast: true });
  } catch (err) {
    setBanner($("noticeError"), `Could not publish notice: ${err?.message || err}`, true, { toast: true });
  } finally {
    btn.disabled = false;
    btn.textContent = "Publish notice";
  }
}

async function handleClearCampusNotice() {
  if (!ensureActiveAdminSession()) return;
  setBanner($("noticeToast"), "", false);
  setBanner($("noticeError"), "", false);
  const btn = $("clearNoticeBtn");
  btn.disabled = true;
  btn.textContent = "Clearing…";

  try {
    await deleteDoc(doc(db, CAMPUS_NOTICES_COLLECTION, CAMPUS_NOTICE_DOC_ID));
    state.campusNotice = null;
    await recordAuditLog({
      action: "notice_clear",
      targetType: "notice",
      targetSummary: "Cleared campus notice banner"
    });
    renderCampusNoticeForm();
    renderLiveWidgetPreview();
    setBanner($("noticeToast"), "Campus notice cleared.", true, { toast: true });
  } catch (err) {
    setBanner($("noticeError"), `Could not clear notice: ${err?.message || err}`, true, { toast: true });
  } finally {
    btn.disabled = false;
    btn.textContent = "Clear notice";
  }
}

function renderWidgetPreviewControls() {
  const facSel = $("previewFacultySelect");
  clear(facSel);
  for (const fac of FACULTIES) {
    const opt = el("option", "", fac.name);
    opt.value = fac.id;
    if (fac.id === state.widgetPreviewFacultyId) opt.selected = true;
    facSel.appendChild(opt);
  }

  const classes = listPreviewClassesForFaculty(
    state.widgetPreviewFacultyId,
    state.timetableDocs,
    state.examDocs,
    state.legacyTimetableDoc,
    state.legacyExamDoc
  );

  const clsSel = $("previewClassSelect");
  clear(clsSel);
  if (classes.length === 0) {
    const emptyOpt = el("option", "", "No published classes in this faculty");
    emptyOpt.value = "";
    clsSel.appendChild(emptyOpt);
    state.widgetPreviewClassKey = "";
  } else {
    if (!classes.some((c) => c.key === state.widgetPreviewClassKey)) {
      state.widgetPreviewClassKey = classes[0].key;
    }
    for (const c of classes) {
      const opt = el("option", "", c.label);
      opt.value = c.key;
      if (c.key === state.widgetPreviewClassKey) opt.selected = true;
      clsSel.appendChild(opt);
    }
  }

  const isCompact = state.widgetPreviewSize !== "expanded";
  $("previewSizeCompact").classList.toggle("active", isCompact);
  $("previewSizeCompact").setAttribute("aria-checked", String(isCompact));
  $("previewSizeExpanded").classList.toggle("active", !isCompact);
  $("previewSizeExpanded").setAttribute("aria-checked", String(!isCompact));

  const isDark = state.widgetPreviewTheme !== "light";
  $("previewThemeDark").classList.toggle("active", isDark);
  $("previewThemeDark").setAttribute("aria-checked", String(isDark));
  $("previewThemeLight").classList.toggle("active", !isDark);
  $("previewThemeLight").setAttribute("aria-checked", String(!isDark));
}

function renderLiveWidgetPreview() {
  const root = $("widgetMockupRoot");
  if (!root) return;

  const facId = state.widgetPreviewFacultyId;
  const classes = listPreviewClassesForFaculty(
    facId,
    state.timetableDocs,
    state.examDocs,
    state.legacyTimetableDoc,
    state.legacyExamDoc
  );
  const classInfo = classes.find((c) => c.key === state.widgetPreviewClassKey) || classes[0] || null;
  const ttDoc = state.timetableDocs[facId] || (facId === "computing" ? state.legacyTimetableDoc : null);
  const exDoc = state.examDocs[facId] || (facId === "computing" ? state.legacyExamDoc : null);
  const previewNotice = getDraftNoticeForPreview();

  const model = buildAdminWidgetPreviewModel({
    facultyId: facId,
    classInfo,
    timetableDoc: ttDoc,
    examDoc: exDoc,
    holidays: state.holidays,
    notice: previewNotice
  });

  const isDark = state.widgetPreviewTheme !== "light";
  const isExpanded = state.widgetPreviewSize === "expanded";
  root.className = `ordin-widget-mock ${isDark ? "theme-dark" : "theme-light"} ${isExpanded ? "size-expanded" : "size-compact"}`;
  clear(root);

  const header = el("div", "ow-header");
  const headerLeft = el("div", "ow-header-left");
  headerLeft.appendChild(el("div", "ow-class-name", model.headerTitle));
  headerLeft.appendChild(el("div", "ow-date", model.dateLabel));
  header.appendChild(headerLeft);
  header.appendChild(el("span", "ow-brand-pill", "Ordin"));
  root.appendChild(header);

  if (model.noticeText) {
    const noticeRow = el("div", "ow-notice");
    noticeRow.appendChild(el("span", "ow-notice-dot"));
    noticeRow.appendChild(el("span", "", model.noticeText));
    root.appendChild(noticeRow);
  }

  const hero = el("div", model.isHeroHighlighted ? "ow-hero is-sand" : "ow-hero");
  const heroTop = el("div", "ow-hero-top");
  heroTop.appendChild(el("span", "ow-badge", model.badge));
  if (model.statusText) heroTop.appendChild(el("span", "ow-status", model.statusText));
  hero.appendChild(heroTop);
  hero.appendChild(el("div", "ow-hero-title", model.heroTitle));
  if (model.heroSubtitle) hero.appendChild(el("div", "ow-hero-sub", model.heroSubtitle));
  if (model.heroTime || model.heroRoom) {
    const heroMeta = el("div", "ow-hero-meta");
    heroMeta.appendChild(el("span", "", model.heroTime || ""));
    heroMeta.appendChild(el("span", "", model.heroRoom || ""));
    hero.appendChild(heroMeta);
  }
  root.appendChild(hero);

  if (isExpanded && model.upcomingRows.length > 0) {
    const upcoming = el("div", "ow-upcoming");
    upcoming.appendChild(el("div", "ow-upcoming-heading", model.upcomingHeading));
    for (const row of model.upcomingRows) {
      const item = el("div", "ow-row");
      const main = el("div", "ow-row-main");
      main.appendChild(el("div", "ow-row-title", row.title));
      if (row.meta) main.appendChild(el("div", "ow-row-meta", row.meta));
      item.appendChild(main);
      item.appendChild(el("div", "ow-row-time", row.time));
      upcoming.appendChild(item);
    }
    root.appendChild(upcoming);
  }
}

// --- Admin Management & Account View ---
function renderAdminsAccountView() {
  const isOwner = isOwnerProfile();
  const profile = state.adminProfile;

  $("adminsHeroRolePill").textContent = isOwner ? "Owner" : "Sub admin";
  $("adminsHeroTitle").textContent = isOwner ? "Admin management" : "Your admin account";
  $("adminsHeroLead").textContent = isOwner
    ? `Signed in as ${profile.name || profile.username} (@${profile.username}). Add sub admins, disable access, or remove sub admin accounts.`
    : `Signed in as ${profile.name || profile.username} (@${profile.username}).`;

  $("ownerManagementWrap").classList.toggle("hidden", !isOwner);
  $("subadminProfileNotice").classList.toggle("hidden", isOwner);

  if (isOwner) {
    loadAndRenderAdminUsers();
  }
}

async function migrateLegacyAdminRolesIfOwner() {
  if (!isOwnerProfile()) return 0;
  let converted = 0;
  try {
    const snap = await getDocs(collection(db, ADMINS_COLLECTION));
    const updates = [];
    snap.forEach((d) => {
      const data = d.data() || {};
      if (d.id !== state.user?.uid && data.role === "admin") {
        converted += 1;
        updates.push(
          updateDoc(doc(db, ADMINS_COLLECTION, d.id), {
            role: "subadmin",
            updatedAtMillis: Date.now()
          }).catch(() => {
            converted -= 1;
          })
        );
      }
    });
    if (updates.length > 0) await Promise.all(updates);
  } catch {
    // ignore
  }
  return converted;
}

async function loadAndRenderAdminUsers() {
  if (!isOwnerProfile()) return;
  const list = $("adminUsersList");
  const countEl = $("adminUsersCount");
  clear(list);
  countEl.textContent = "Loading admin users…";
  setBanner($("adminsError"), "", false);

  try {
    const converted = await migrateLegacyAdminRolesIfOwner();
    if (converted > 0) {
      setBanner(
        $("adminsToast"),
        `Converted ${converted} existing admin ${converted === 1 ? "account" : "accounts"} to sub admin.`,
        true,
        { toast: true }
      );
    }

    const snap = await getDocs(collection(db, ADMINS_COLLECTION));
    const users = [];
    snap.forEach((d) => {
      const data = d.data() || {};
      users.push({
        uid: d.id,
        username: String(data.username || "").trim().toLowerCase(),
        name: String(data.name || ""),
        role: data.role === "owner" ? "owner" : "subadmin",
        active: data.active === true
      });
    });
    users.sort((a, b) => {
      if (a.role !== b.role) return a.role === "owner" ? -1 : 1;
      return (a.name || a.username).localeCompare(b.name || b.username);
    });
    state.adminUsers = users;
    renderAdminUsersList();
  } catch (err) {
    countEl.textContent = "Could not load admin users.";
    setBanner($("adminsError"), `Failed to load admin users: ${err?.message || err}`, true, { toast: true });
  }
}

function renderAdminUsersList() {
  const list = $("adminUsersList");
  const countEl = $("adminUsersCount");
  clear(list);

  const total = state.adminUsers.length;
  const activeCount = state.adminUsers.filter((u) => u.active).length;
  countEl.textContent = `${total} admin ${total === 1 ? "user" : "users"} (${activeCount} active)`;

  if (total === 0) {
    list.appendChild(el("p", "step-subtitle", "No admin records found."));
    return;
  }

  for (const item of state.adminUsers) {
    const isSelf = item.uid === state.user?.uid;
    const isOwnerItem = item.role === "owner";
    const displayLabel = item.name || item.username || item.uid;
    const row = el("div", "admin-user-row");

    const meta = el("div", "admin-user-meta");
    const head = el("div", "admin-user-head");
    head.appendChild(el("strong", "", displayLabel));
    head.appendChild(el("span", isOwnerItem ? "pill pill-dark pill-sm" : "pill pill-light pill-sm", isOwnerItem ? "Owner" : "Sub admin"));
    head.appendChild(el("span", item.active ? "pill pill-ok pill-sm" : "pill pill-err pill-sm", item.active ? "Active" : "Disabled"));
    if (isSelf) head.appendChild(el("span", "pill pill-light pill-sm", "You"));
    meta.appendChild(head);
    meta.appendChild(el("span", "admin-user-sub", `@${item.username || "unknown"}`));
    row.appendChild(meta);

    const actions = el("div", "admin-user-actions");
    if (!isSelf && !isOwnerItem) {
      const toggleBtn = el("button", "btn btn-outline btn-sm", item.active ? "Disable" : "Enable");
      toggleBtn.type = "button";
      toggleBtn.addEventListener("click", () => handleToggleAdminActive(item));
      actions.appendChild(toggleBtn);

      const removeBtn = el("button", "btn btn-danger-outline btn-sm", "Remove");
      removeBtn.type = "button";
      removeBtn.addEventListener("click", () => {
        openConfirmDialog({
          title: `Remove ${displayLabel}?`,
          text: "Removing this sub admin immediately revokes their access. Their username cannot be reused later.",
          details: [`Name: ${item.name || "-"}`, `Username: @${item.username || "-"}`, "Role: Sub admin"],
          confirmLabel: "Remove access",
          danger: true,
          onConfirm: () => handleConfirmRemoveAdmin(item)
        });
      });
      actions.appendChild(removeBtn);
    }
    row.appendChild(actions);
    list.appendChild(row);
  }
}

async function handleAddAdmin(e) {
  e.preventDefault();
  if (!ensureActiveAdminSession() || !isOwnerProfile()) return;

  setBanner($("adminsToast"), "", false);
  setBanner($("adminsError"), "", false);

  const name = $("newAdminName").value.trim();
  const usernameCheck = validateUsername($("newAdminUsername").value);
  const password = $("newAdminPassword").value;

  if (!name) {
    setBanner($("adminsError"), "Please enter the sub admin's full name.", true, { toast: true });
    return;
  }
  if (!usernameCheck.valid) {
    setBanner($("adminsError"), usernameCheck.error, true, { toast: true });
    return;
  }
  const username = usernameCheck.username;
  if (username === state.adminProfile?.username || state.adminUsers.some((u) => u.username === username)) {
    setBanner($("adminsError"), "That username is already taken and cannot be reused.", true, { toast: true });
    return;
  }
  if (!password || password.length < 6) {
    setBanner($("adminsError"), "Password must be at least 6 characters.", true, { toast: true });
    return;
  }

  const internalAuthEmail = usernameToAuthEmail(username);
  if (!internalAuthEmail) {
    setBanner($("adminsError"), "Please enter a valid username.", true, { toast: true });
    return;
  }

  const btn = $("addAdminBtn");
  btn.disabled = true;
  btn.textContent = "Adding…";

  let secondaryApp = null;
  let secondaryAuth = null;
  try {
    secondaryApp = initializeApp(FIREBASE_CONFIG, `adminCreator_${Date.now()}`);
    secondaryAuth = getAuth(secondaryApp);
    await setPersistence(secondaryAuth, inMemoryPersistence);
    const cred = await createUserWithEmailAndPassword(secondaryAuth, internalAuthEmail, password);
    const newUid = cred.user.uid;

    await signOut(secondaryAuth).catch(() => {});
    await deleteApp(secondaryApp).catch(() => {});
    secondaryApp = null;
    secondaryAuth = null;

    const now = Date.now();
    await setDoc(doc(db, ADMINS_COLLECTION, newUid), {
      username,
      name,
      role: "subadmin",
      active: true,
      createdAtMillis: now,
      updatedAtMillis: now
    });

    await recordAuditLog({
      action: "admin_add",
      targetType: "admin",
      targetSummary: `Added sub admin ${name} (@${username})`
    });

    $("addAdminForm").reset();
    setBanner($("adminsToast"), `Added ${name} (@${username}) as an active sub admin.`, true, { toast: true });
    await loadAndRenderAdminUsers();
  } catch (err) {
    const code = err?.code || "";
    if (code === "auth/email-already-in-use") {
      setBanner($("adminsError"), "That username is already taken and cannot be reused.", true, { toast: true });
    } else if (code === "auth/weak-password") {
      setBanner($("adminsError"), "Password is too weak. Use at least 6 characters.", true, { toast: true });
    } else {
      setBanner($("adminsError"), "Could not add sub admin. Please try again.", true, { toast: true });
    }
  } finally {
    if (secondaryAuth) await signOut(secondaryAuth).catch(() => {});
    if (secondaryApp) await deleteApp(secondaryApp).catch(() => {});
    $("newAdminPassword").value = "";
    btn.disabled = false;
    btn.textContent = "Add sub admin";
  }
}

async function handleChangeOwnPassword(e) {
  e.preventDefault();
  if (!ensureActiveAdminSession()) return;

  setBanner($("ownerPasswordToast"), "", false);
  setBanner($("ownerPasswordError"), "", false);

  const currentPassword = $("currentOwnerPassword").value;
  const newPassword = $("newOwnerPassword").value;
  const confirmPassword = $("confirmOwnerPassword").value;

  const check = validatePasswordChange({ currentPassword, newPassword, confirmPassword });
  if (!check.valid) {
    setBanner($("ownerPasswordError"), check.error, true, { toast: true });
    return;
  }

  const internalAuthEmail = usernameToAuthEmail(state.adminProfile.username);
  if (!internalAuthEmail) {
    setBanner($("ownerPasswordError"), "Could not verify your account. Please sign in again.", true, { toast: true });
    return;
  }

  const btn = $("updateOwnerPasswordBtn");
  btn.disabled = true;
  btn.textContent = "Updating…";
  try {
    const credential = EmailAuthProvider.credential(internalAuthEmail, currentPassword);
    await reauthenticateWithCredential(state.user, credential);
    await updatePassword(state.user, newPassword);
    setBanner($("ownerPasswordToast"), "Your password has been updated.", true, { toast: true });
  } catch (err) {
    const code = err?.code || "";
    if (code === "auth/wrong-password" || code === "auth/invalid-credential") {
      setBanner($("ownerPasswordError"), "Current password is incorrect.", true, { toast: true });
    } else if (code === "auth/weak-password") {
      setBanner($("ownerPasswordError"), "New password must be at least 6 characters.", true, { toast: true });
    } else if (code === "auth/too-many-requests") {
      setBanner($("ownerPasswordError"), "Too many attempts. Please wait a moment and try again.", true, { toast: true });
    } else if (code === "auth/requires-recent-login") {
      setBanner($("ownerPasswordError"), "Please sign out and sign in again, then retry.", true, { toast: true });
    } else {
      setBanner($("ownerPasswordError"), "Could not update password. Please try again.", true, { toast: true });
    }
  } finally {
    $("currentOwnerPassword").value = "";
    $("newOwnerPassword").value = "";
    $("confirmOwnerPassword").value = "";
    btn.disabled = false;
    btn.textContent = "Update password";
  }
}

async function handleToggleAdminActive(item) {
  if (!ensureActiveAdminSession() || !isOwnerProfile()) return;
  if (item.uid === state.user?.uid || item.role === "owner") return;
  try {
    const nextActive = !item.active;
    await updateDoc(doc(db, ADMINS_COLLECTION, item.uid), {
      role: "subadmin",
      active: nextActive,
      updatedAtMillis: Date.now()
    });
    await recordAuditLog({
      action: "admin_toggle",
      targetType: "admin",
      targetSummary: `${nextActive ? "Enabled" : "Disabled"} sub admin ${item.name || `@${item.username}`}`
    });
    setBanner($("adminsToast"), `${nextActive ? "Enabled" : "Disabled"} access for ${item.name || `@${item.username}`}.`, true, { toast: true });
    await loadAndRenderAdminUsers();
  } catch (err) {
    setBanner($("adminsError"), `Could not update sub admin: ${err?.message || err}`, true, { toast: true });
  }
}

async function handleConfirmRemoveAdmin(item) {
  if (!ensureActiveAdminSession() || !isOwnerProfile()) {
    closeConfirmDialog();
    return;
  }
  if (item.uid === state.user?.uid || item.role === "owner") {
    closeConfirmDialog();
    return;
  }
  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Removing…";
  try {
    await deleteDoc(doc(db, ADMINS_COLLECTION, item.uid));
    await recordAuditLog({
      action: "admin_remove",
      targetType: "admin",
      targetSummary: `Removed sub admin ${item.name || `@${item.username}`}`
    });
    closeConfirmDialog();
    setBanner($("adminsToast"), `Removed sub admin access for ${item.name || `@${item.username}`}.`, true, { toast: true });
    await loadAndRenderAdminUsers();
  } catch (err) {
    closeConfirmDialog();
    setBanner($("adminsError"), `Could not remove sub admin: ${err?.message || err}`, true, { toast: true });
  }
}

// --- Lockout Countdown Helper for Login ---
function startLoginLockoutCountdown() {
  if (lockoutIntervalId) window.clearInterval(lockoutIntervalId);
  const updateLockoutUI = () => {
    const remMs = loginTracker.getLockoutRemainingMs();
    const note = $("loginLockoutNote");
    const btn = $("signInBtn");
    if (remMs <= 0) {
      window.clearInterval(lockoutIntervalId);
      lockoutIntervalId = null;
      setBanner(note, "", false);
      btn.disabled = false;
      btn.textContent = "Sign in";
      return;
    }
    const secs = Math.ceil(remMs / 1000);
    setBanner(
      note,
      `Too many failed sign-in attempts. Please wait ${secs} second${secs === 1 ? "" : "s"} before trying again.`,
      true,
      { persist: true }
    );
    btn.disabled = true;
    btn.textContent = `Locked (${secs}s)`;
  };
  updateLockoutUI();
  lockoutIntervalId = window.setInterval(updateLockoutUI, 1000);
}

// --- Bind Events ---
function bindEvents() {
  // Theme toggles (icon only)
  $("themeToggleBtn")?.addEventListener("click", toggleTheme);
  $("mobileThemeToggleBtn")?.addEventListener("click", toggleTheme);
  $("loginThemeToggleBtn")?.addEventListener("click", toggleTheme);

  // Sidebar collapse & mobile drawer
  $("sidebarCollapseBtn")?.addEventListener("click", () => {
    const isCurrentlyCollapsed = $("sidebar").classList.contains("collapsed");
    applySidebarCollapsed(!isCurrentlyCollapsed);
  });
  $("mobileMenuBtn")?.addEventListener("click", openMobileSidebar);
  $("sidebarBackdrop")?.addEventListener("click", closeMobileSidebar);

  // Sidebar navigation
  $("brandHomeLink")?.addEventListener("click", (e) => {
    e.preventDefault();
    navigateTo("#/timetable");
  });
  $("navInbox")?.addEventListener("click", () => navigateTo("#/inbox"));
  $("navTimetable")?.addEventListener("click", () => navigateTo("#/timetable"));
  $("navExams")?.addEventListener("click", () => navigateTo("#/exams"));
  $("navSettings")?.addEventListener("click", () => navigateTo("#/settings"));
  $("sidebarProfileBtn")?.addEventListener("click", () => navigateTo("#/admins"));

  // Sign in (with failed attempt rate limiting)
  $("loginForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (loginTracker.isLocked()) {
      startLoginLockoutCountdown();
      return;
    }
    setBanner($("loginError"), "", false);
    state.lastAuthError = "";

    const rawUsername = $("loginUsername").value;
    const password = $("loginPassword").value;
    const internalAuthEmail = usernameToAuthEmail(rawUsername);
    if (!internalAuthEmail || !password) {
      $("loginPassword").value = "";
      const res = loginTracker.recordFailure();
      if (res.locked) startLoginLockoutCountdown();
      else setBanner($("loginError"), LOGIN_FAILED_MESSAGE, true);
      return;
    }

    const btn = $("signInBtn");
    btn.disabled = true;
    btn.textContent = "Signing in…";
    try {
      await signInWithEmailAndPassword(auth, internalAuthEmail, password);
    } catch (err) {
      const code = err?.code || "";
      if (code === "auth/too-many-requests") {
        // Trigger local cooldown too
        for (let i = 0; i < 5 && !loginTracker.isLocked(); i++) loginTracker.recordFailure();
        startLoginLockoutCountdown();
      } else {
        const res = loginTracker.recordFailure();
        if (res.locked) {
          startLoginLockoutCountdown();
        } else {
          setBanner($("loginError"), LOGIN_FAILED_MESSAGE, true);
        }
      }
    } finally {
      $("loginPassword").value = "";
      if (!loginTracker.isLocked()) {
        btn.disabled = false;
        btn.textContent = "Sign in";
      }
    }
  });

  $("signOutBtn").addEventListener("click", async () => {
    stopSessionIdleMonitor();
    state.lastAuthError = "";
    await signOut(auth);
  });

  // Session warning modal buttons
  $("sessionStayBtn").addEventListener("click", () => {
    stopSessionIdleMonitor();
    startSessionIdleMonitor();
    showToast("Session extended for 5 minutes.", "info");
  });
  $("sessionSignOutBtn").addEventListener("click", async () => {
    stopSessionIdleMonitor();
    state.lastAuthError = "";
    await signOut(auth);
  });

  // Inbox events
  $("inboxRefreshBtn").addEventListener("click", async () => {
    await loadInboxMessages();
    renderInboxView();
    showToast("Inbox refreshed.", "info");
  });
  $("inboxSearchInput").addEventListener("input", (e) => {
    state.inboxSearch = e.target.value || "";
    renderInboxView();
  });
  $("inboxFilterAll").addEventListener("click", () => {
    state.inboxFilter = "all";
    renderInboxView();
  });
  $("inboxFilterUnread").addEventListener("click", () => {
    state.inboxFilter = "unread";
    renderInboxView();
  });
  $("inboxFilterRead").addEventListener("click", () => {
    state.inboxFilter = "read";
    renderInboxView();
  });
  $("inboxSelectAll").addEventListener("change", (e) => {
    const filtered = filterInboxMessages(state.inboxMessages, {
      query: state.inboxSearch,
      filter: state.inboxFilter
    });
    if (e.target.checked) {
      for (const m of filtered) state.selectedInboxIds.add(m.id);
    } else {
      for (const m of filtered) state.selectedInboxIds.delete(m.id);
    }
    renderInboxView();
  });
  $("inboxMarkReadBtn").addEventListener("click", () => {
    setInboxMessagesReadState(Array.from(state.selectedInboxIds), true);
  });
  $("inboxMarkUnreadBtn").addEventListener("click", () => {
    setInboxMessagesReadState(Array.from(state.selectedInboxIds), false);
  });
  $("inboxDeleteSelectedBtn").addEventListener("click", () => {
    const chosen = state.inboxMessages.filter((m) => state.selectedInboxIds.has(m.id));
    confirmDeleteInboxMessages(chosen, false);
  });
  $("inboxDeleteAllBtn").addEventListener("click", () => {
    confirmDeleteInboxMessages([...state.inboxMessages], true);
  });

  $("inboxDetailCloseBtn").addEventListener("click", closeInboxDetailModal);
  $("inboxDetailBackdrop").addEventListener("click", (e) => {
    if (e.target === $("inboxDetailBackdrop")) closeInboxDetailModal();
  });
  $("inboxDetailToggleReadBtn").addEventListener("click", () => {
    const msg = state.inboxMessages.find((m) => m.id === state.activeInboxMessageId);
    if (!msg) return;
    setInboxMessagesReadState([msg.id], msg.read !== true);
  });
  $("inboxDetailDeleteBtn").addEventListener("click", () => {
    const msg = state.inboxMessages.find((m) => m.id === state.activeInboxMessageId);
    if (!msg) return;
    confirmDeleteInboxMessages([msg], false);
  });

  // Trash & Audit Log buttons
  $("homeOpenTrashBtn").addEventListener("click", () => {
    const kind = state.route.kind === "exams" ? "exams" : "timetable";
    openTrashModal(kind, null);
  });
  $("openTrashBtn").addEventListener("click", () => {
    openTrashModal(state.route.kind, state.route.facultyId);
  });
  $("trashModalCloseBtn").addEventListener("click", () => $("trashModalBackdrop").classList.add("hidden"));
  $("trashModalBackdrop").addEventListener("click", (e) => {
    if (e.target === $("trashModalBackdrop")) $("trashModalBackdrop").classList.add("hidden");
  });
  $("auditLogRefreshBtn").addEventListener("click", async () => {
    await loadAuditLogs();
    renderAuditLogs();
    showToast("Activity log refreshed.", "info");
  });

  // Published classes bulk selection & delete events
  $("publishedClassesSearch").addEventListener("input", (e) => {
    state.publishedFilter = e.target.value || "";
    const { kind, facultyId } = state.route;
    const fac = getFacultyById(facultyId);
    if (fac) {
      const { doc: liveDoc } = getEffectiveDoc(kind, fac.id);
      renderPublishedClasses(kind, fac, liveDoc);
    }
  });
  $("publishedSelectAll").addEventListener("change", (e) => {
    const { kind, facultyId } = state.route;
    const fac = getFacultyById(facultyId);
    if (!fac) return;
    const { doc: liveDoc } = getEffectiveDoc(kind, fac.id);
    const allClasses = listPublishedClasses(fac.id, kind, liveDoc);
    const q = state.publishedFilter.trim().toLowerCase();
    const filtered = q
      ? allClasses.filter((cls) =>
          `${cls.department} ${cls.program} ${cls.semester} ${ordinal(cls.semester)} ${cls.section}`
            .toLowerCase()
            .includes(q)
        )
      : allClasses;
    if (e.target.checked) {
      for (const cls of filtered) state.selectedPublishedClassKeys.add(cls.key);
    } else {
      for (const cls of filtered) state.selectedPublishedClassKeys.delete(cls.key);
    }
    renderPublishedClasses(kind, fac, liveDoc);
  });
  $("deleteSelectedClassesBtn").addEventListener("click", () => {
    const { kind, facultyId } = state.route;
    const fac = getFacultyById(facultyId);
    if (!fac) return;
    const { doc: liveDoc } = getEffectiveDoc(kind, fac.id);
    const allClasses = listPublishedClasses(fac.id, kind, liveDoc);
    const selected = allClasses.filter((c) => state.selectedPublishedClassKeys.has(c.key));
    promptBulkDeleteClasses(kind, fac, selected, false);
  });
  $("deleteAllClassesBtn").addEventListener("click", () => {
    const { kind, facultyId } = state.route;
    const fac = getFacultyById(facultyId);
    if (!fac) return;
    const { doc: liveDoc } = getEffectiveDoc(kind, fac.id);
    const allClasses = listPublishedClasses(fac.id, kind, liveDoc);
    promptBulkDeleteClasses(kind, fac, allClasses, true);
  });

  // Admins view events
  $("adminsBackBtn").addEventListener("click", () => navigateTo("#/timetable"));
  $("addAdminForm").addEventListener("submit", handleAddAdmin);
  $("ownerPasswordForm").addEventListener("submit", handleChangeOwnPassword);

  // Holiday Settings events
  $("holidayModeSingle").addEventListener("click", () => setHolidayDateMode("single"));
  $("holidayModeRange").addEventListener("click", () => setHolidayDateMode("range"));
  $("holidayScopeSelect").addEventListener("change", () => syncHolidayScopeFields({ department: "", program: "" }));
  $("holidayFacultySelect").addEventListener("change", () => {
    const facId = $("holidayFacultySelect").value;
    if ($("holidayScopeSelect").value === "department") populateHolidayDeptSelect(facId, "");
    else if ($("holidayScopeSelect").value === "program") populateHolidayProgramSelect(facId, "");
  });
  $("holidayProgramSelect").addEventListener("change", () => {
    const isCustom = $("holidayProgramSelect").value === "__custom__";
    $("holidayProgramCustomWrap").classList.toggle("hidden", !isCustom);
    if (!isCustom) $("holidayProgramCustomInput").value = "";
  });
  $("holidayForm").addEventListener("submit", handleHolidayFormSubmit);
  $("cancelHolidayEditBtn").addEventListener("click", () => {
    setBanner($("holidaysError"), "", false);
    resetHolidayForm();
  });

  // Campus Notice & Live Widget Preview events
  $("campusNoticeForm").addEventListener("submit", handleCampusNoticeSubmit);
  $("clearNoticeBtn").addEventListener("click", handleClearCampusNotice);
  $("noticeTextInput").addEventListener("input", () => {
    updateNoticeCharCounter();
    renderLiveWidgetPreview();
  });
  $("noticeScopeSelect").addEventListener("change", () => {
    syncNoticeScopeField();
    renderLiveWidgetPreview();
  });
  $("noticeFacultySelect").addEventListener("change", () => renderLiveWidgetPreview());
  $("noticeExpiresInput").addEventListener("change", () => renderLiveWidgetPreview());

  $("previewFacultySelect").addEventListener("change", () => {
    state.widgetPreviewFacultyId = $("previewFacultySelect").value;
    state.widgetPreviewClassKey = "";
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
  });
  $("previewClassSelect").addEventListener("change", () => {
    state.widgetPreviewClassKey = $("previewClassSelect").value;
    renderLiveWidgetPreview();
  });
  $("previewSizeCompact").addEventListener("click", () => {
    state.widgetPreviewSize = "compact";
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
  });
  $("previewSizeExpanded").addEventListener("click", () => {
    state.widgetPreviewSize = "expanded";
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
  });
  $("previewThemeDark").addEventListener("click", () => {
    state.widgetPreviewTheme = "dark";
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
  });
  $("previewThemeLight").addEventListener("click", () => {
    state.widgetPreviewTheme = "light";
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
  });

  // Faculty page actions
  $("backBtn").addEventListener("click", () => {
    navigateTo(state.route.kind === "exams" ? "#/exams" : "#/timetable");
  });
  $("openHistoryBtn").addEventListener("click", openHistoryModal);
  $("historyModalCloseBtn").addEventListener("click", () => $("historyModalBackdrop").classList.add("hidden"));
  $("historyModalBackdrop").addEventListener("click", (e) => {
    if (e.target === $("historyModalBackdrop")) $("historyModalBackdrop").classList.add("hidden");
  });
  $("migrateBtn").addEventListener("click", handleMigrateLegacy);
  $("downloadTemplateBtn").addEventListener("click", handleDownloadTemplate);

  $("choiceReadyBtn").addEventListener("click", () => {
    $("choiceReadyBtn").classList.add("selected");
    $("choiceHelpBtn").classList.remove("selected");
    $("step2Card").classList.add("hidden");
    $("step3Card").scrollIntoView({ behavior: "smooth", block: "start" });
  });
  $("choiceHelpBtn").addEventListener("click", () => {
    $("choiceHelpBtn").classList.add("selected");
    $("choiceReadyBtn").classList.remove("selected");
    $("step2Card").classList.remove("hidden");
    $("step2Card").scrollIntoView({ behavior: "smooth", block: "start" });
  });
  $("copyPromptBtn").addEventListener("click", handleCopyPrompt);

  const dz = $("dropZone");
  const fi = $("fileInput");
  dz.addEventListener("click", () => fi.click());
  dz.addEventListener("keydown", (e) => {
    if (e.key === "Enter" || e.key === " ") {
      e.preventDefault();
      fi.click();
    }
  });
  fi.addEventListener("change", (e) => handleFileSelected(e.target.files));
  dz.addEventListener("dragover", (e) => {
    e.preventDefault();
    dz.classList.add("drag-over");
  });
  dz.addEventListener("dragleave", () => dz.classList.remove("drag-over"));
  dz.addEventListener("drop", (e) => {
    e.preventDefault();
    dz.classList.remove("drag-over");
    handleFileSelected(e.dataTransfer?.files);
  });

  $("clearUploadBtn").addEventListener("click", () => resetUploadWorkspace());
  $("addRowBtn").addEventListener("click", () => openRowModal(null));

  $("rowModalCloseBtn").addEventListener("click", closeRowModal);
  $("rowModalCancelBtn").addEventListener("click", closeRowModal);
  $("rowModalForm").addEventListener("submit", handleSaveRow);
  $("rowModalBackdrop").addEventListener("click", (e) => {
    if (e.target === $("rowModalBackdrop")) closeRowModal();
  });

  $("publishBtn").addEventListener("click", () => {
    const val = state.validation;
    if (!val || !val.isValid) return;
    const isExam = val.kind === "exams";
    const { doc: liveDoc } = getEffectiveDoc(val.kind, val.faculty.id);
    const nextVer = isExam
      ? `Exam V${nextNumericVersion(liveDoc?.examData)}.0`
      : nextVersionString(liveDoc?.version, false);
    const deleteCount = state.removedClassKeys.size;
    const keptText =
      val.diff.preservedDepartments.length > 0
        ? `Preserved departments in ${val.faculty.name}: ${val.diff.preservedDepartments.map((d) => `${d.department} (${d.classes} classes)`).join(", ")}.`
        : "No other departments are live in this faculty yet.";
    openConfirmDialog({
      title: `Publish ${val.faculty.name}?`,
      text: `You are about to publish ${nextVer} for ${val.faculty.name}. Only the department(s) in this file are updated; other departments and faculties will not be changed.`,
      details: [
        `Updating department(s): ${val.uploadedDepartments.join(", ")} (${val.totalClasses} classes, ${val.totalEntries} ${isExam ? "papers" : "lectures"})`,
        `Added: ${val.diff.added.length}, Changed: ${val.diff.changed.length}, Unchanged: ${val.diff.unchanged.length}`,
        keptText,
        deleteCount > 0 ? `Live classes ticked for deletion: ${deleteCount}` : "All existing classes not in this file will be kept."
      ],
      confirmLabel: `Publish ${nextVer}`,
      onConfirm: handleConfirmPublish
    });
  });

  $("confirmTypedInput").addEventListener("input", syncConfirmTypedButton);
  $("confirmModalCloseBtn").addEventListener("click", closeConfirmDialog);
  $("confirmCancelBtn").addEventListener("click", closeConfirmDialog);
  $("confirmProceedBtn").addEventListener("click", () => {
    if ($("confirmProceedBtn").disabled) return;
    if (typeof state.confirmAction === "function") state.confirmAction();
  });
  $("confirmModalBackdrop").addEventListener("click", (e) => {
    if (e.target === $("confirmModalBackdrop")) closeConfirmDialog();
  });

  window.addEventListener("hashchange", handleRouteChange);
  window.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      closeRowModal();
      closeConfirmDialog();
      closeInboxDetailModal();
      closeMobileSidebar();
      $("historyModalBackdrop")?.classList.add("hidden");
      $("trashModalBackdrop")?.classList.add("hidden");
    }
  });

  // Activity listeners for 5-minute inactivity auto-sign-out
  for (const evt of ["pointerdown", "keydown", "mousemove", "scroll", "touchstart"]) {
    window.addEventListener(evt, handleUserActivityEvent, { passive: true });
  }
}

// --- Boot ---
async function boot() {
  try {
    const savedCollapsed = localStorage.getItem("ordin_admin_sidebar_collapsed") === "1";
    applySidebarCollapsed(savedCollapsed);
  } catch {
    // ignore
  }

  bindEvents();

  // Enforce inMemoryPersistence strictly so refreshing or closing tab ALWAYS clears login
  try {
    await setPersistence(auth, inMemoryPersistence);
  } catch {
    // fallback still signs out on mismatch
  }

  onAuthStateChanged(auth, async (user) => {
    window.__ORDIN_BOOTED__ = true;
    $("bootLoader").classList.add("hidden");

    if (!user) {
      stopSessionIdleMonitor();
      state.user = null;
      state.adminProfile = null;
      clearSensitiveState();
      closeMobileSidebar();
      $("appShell").classList.add("hidden");
      $("loginView").classList.remove("hidden");
      if (state.lastAuthError) {
        setBanner($("loginError"), state.lastAuthError, true);
        state.lastAuthError = "";
      }
      return;
    }

    // Verify approved active admin record on server/database (no public registration, no Google accounts)
    let adminData = null;
    try {
      const snap = await getDoc(doc(db, ADMINS_COLLECTION, user.uid));
      if (snap.exists()) {
        adminData = verifyAdminProfileFromDoc(user, snap.data());
      }
    } catch {
      adminData = null;
    }

    if (!adminData) {
      stopSessionIdleMonitor();
      state.user = null;
      state.adminProfile = null;
      clearSensitiveState();
      state.lastAuthError = LOGIN_FAILED_MESSAGE;
      $("appShell").classList.add("hidden");
      $("loginView").classList.remove("hidden");
      setBanner($("loginError"), LOGIN_FAILED_MESSAGE, true);
      await signOut(auth).catch(() => {});
      return;
    }

    loginTracker.recordSuccess();
    state.user = user;
    state.adminProfile = adminData;
    state.lastAuthError = "";
    setBanner($("loginError"), "", false);
    setBanner($("loginLockoutNote"), "", false);

    const roleLabel = isOwnerProfile(adminData) ? "Owner" : "Sub admin";
    $("sidebarProfileAvatar").textContent = getInitials(adminData.name, adminData.username);
    $("sidebarProfileName").textContent = adminData.name || `@${adminData.username}`;
    $("sidebarProfileRole").textContent = `${roleLabel} · @${adminData.username}`;

    $("loginView").classList.add("hidden");
    $("appShell").classList.remove("hidden");

    startSessionIdleMonitor();

    await Promise.all([
      loadAllFacultyDocs(),
      loadHolidays(),
      loadCampusNotice(),
      loadInboxMessages(),
      loadDeletedItems(),
      loadAuditLogs(),
      isOwnerProfile(adminData) ? migrateLegacyAdminRolesIfOwner() : Promise.resolve(0)
    ]);

    state.route = parseHashRoute();
    renderCurrentRoute();
  });
}

boot();
