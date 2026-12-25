// Ordin Admin Portal — Pure client-side Excel/CSV publisher (zero AI, zero API keys, free Spark plan).
// Uses Firebase 11.10.0 Auth & Firestore only. Stores each faculty separately with version history & Restore.

import { initializeApp, deleteApp } from "https://www.gstatic.com/firebasejs/11.10.0/firebase-app.js";
import {
  getAuth,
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
  TIMETABLE_FACULTIES_COLLECTION,
  EXAM_FACULTIES_COLLECTION,
  VERSIONS_SUBCOLLECTION,
  LEGACY_TIMETABLE_COLLECTION,
  LEGACY_EXAM_COLLECTION,
  LEGACY_LATEST_DOC_ID,
  MAX_HISTORY_VERSIONS
} from "./firebase-config.js?v=20261225a";

import {
  LOGIN_FAILED_MESSAGE,
  validateUsername,
  usernameToAuthEmail,
  verifyAdminProfileFromDoc,
  isOwnerProfile as checkOwnerProfile,
  validatePasswordChange
} from "./admin-auth.js?v=20261225a";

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
} from "./faculties.js?v=20261225a";

import { buildXlsxBytes, readSpreadsheetInput } from "./spreadsheet.js?v=20261225a";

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
  deleteClassFromTimetableDoc,
  deleteClassFromExamDoc
} from "./faculty-engine.js?v=20261225a";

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
} from "./holidays.js?v=20261225a";

import {
  CAMPUS_NOTICE_MAX_LENGTH,
  validateCampusNoticeInput,
  formatCampusNoticeScope,
  listPreviewClassesForFaculty,
  buildAdminWidgetPreviewModel
} from "./campus-notice.js?v=20261225a";

// --- Initialize Firebase ---
const app = initializeApp(FIREBASE_CONFIG);
const auth = getAuth(app);
const db = getFirestore(app, FIRESTORE_DATABASE_ID);

// --- State ---
const state = {
  user: null,
  adminProfile: null,       // { uid, username, name, role: "owner"|"subadmin", active: true }
  adminUsers: [],           // owner-only list of docs from `admins`
  lastAuthError: "",
  route: { view: "home", kind: "timetable", facultyId: null },
  timetableDocs: {},        // facultyId -> Firestore doc data
  examDocs: {},             // facultyId -> Firestore doc data
  legacyTimetableDoc: null, // /timetableVersions/latest (old live CS & IT V1.18 data)
  legacyExamDoc: null,      // /examDateSheets/latest
  holidays: [],             // docs from `holidays`
  campusNotice: null,       // doc from `campusNotices/current`
  widgetPreviewFacultyId: "computing",
  widgetPreviewClassKey: "",
  widgetPreviewSize: "compact", // "compact" | "expanded"
  widgetPreviewTheme: "dark",   // "dark" | "light"
  editingHolidayId: null,
  holidayDateMode: "single",
  publishedFilter: "",
  // Active upload workspace state
  uploadedFileName: "",
  editableRows: [],
  skippedEmptyRows: 0,
  validation: null,
  removedClassKeys: new Set(),
  editingRowIndex: null,
  confirmAction: null
};

function isOwnerProfile(profile = state.adminProfile) {
  return checkOwnerProfile(profile);
}

function getActorDisplayName() {
  return state.adminProfile?.name || state.adminProfile?.username || "Admin";
}

// --- Safe DOM helpers (createElement / textContent only) ---
const $ = (id) => document.getElementById(id);

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

function clear(node) {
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

function setBanner(node, message, show = true) {
  if (!node) return;
  if (!show || !message) {
    node.classList.add("hidden");
    node.textContent = "";
    return;
  }
  node.textContent = message;
  node.classList.remove("hidden");
}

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

  // Also read legacy live CS & IT docs so existing V1.18 (36 classes, 498 lectures) is preserved immediately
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

// --- Routing (each faculty card opens its own URL with Back button) ---
function parseHashRoute() {
  const raw = window.location.hash.replace(/^#\/?/, "").trim();
  if (!raw) return { view: "home", kind: "timetable", facultyId: null };
  const parts = raw.split("/").filter(Boolean);
  if (parts.length === 1 && parts[0] === "admins") {
    return { view: "admins", kind: "timetable", facultyId: null };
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
    if ($("publishedClassesSearch")) $("publishedClassesSearch").value = "";
    resetUploadWorkspace();
  }
  renderCurrentRoute();
}

function renderCurrentRoute() {
  if (!state.user || !state.adminProfile) return;
  $("headerSubtitle").textContent = HEADER_SUBTITLE;
  const isOwner = isOwnerProfile();
  $("openAdminsBtn").classList.toggle("hidden", !isOwner);

  if (state.route.view === "admins") {
    if (!isOwner) {
      navigateTo("#/");
      return;
    }
    $("homeView").classList.add("hidden");
    $("facultyView").classList.add("hidden");
    $("adminsView").classList.remove("hidden");
    loadAndRenderAdminUsers();
    return;
  }

  $("adminsView").classList.add("hidden");
  if (state.route.view === "faculty" && state.route.facultyId) {
    $("homeView").classList.add("hidden");
    $("facultyView").classList.remove("hidden");
    renderFacultyPage();
  } else {
    $("facultyView").classList.add("hidden");
    $("homeView").classList.remove("hidden");
    renderHomeView();
  }
}

// --- Home View (Timetable, Exam Date Sheet, Settings) ---
function renderHomeView() {
  const kind =
    state.route.kind === "exams"
      ? "exams"
      : state.route.kind === "settings"
      ? "settings"
      : "timetable";
  const isExam = kind === "exams";
  const isSettings = kind === "settings";

  $("tabTimetable").classList.toggle("active", kind === "timetable");
  $("tabTimetable").setAttribute("aria-selected", String(kind === "timetable"));
  $("tabExams").classList.toggle("active", isExam);
  $("tabExams").setAttribute("aria-selected", String(isExam));
  $("tabSettings").classList.toggle("active", isSettings);
  $("tabSettings").setAttribute("aria-selected", String(isSettings));

  if (isSettings) {
    $("homeTitle").textContent = "Settings";
    $("homeLead").textContent = "Manage campus notice banner, live Android widget preview, and holidays.";
    $("facultyCardsGrid").classList.add("hidden");
    $("settingsPanel").classList.remove("hidden");
    renderCampusNoticeForm();
    renderWidgetPreviewControls();
    renderLiveWidgetPreview();
    renderSettingsHolidays();
    return;
  }

  $("homeTitle").textContent = "Faculties";
  $("homeLead").textContent = "Choose a schedule type and open a faculty card to upload, preview, or restore a version.";
  $("settingsPanel").classList.add("hidden");
  $("facultyCardsGrid").classList.remove("hidden");

  const grid = $("facultyCardsGrid");
  clear(grid);

  for (const fac of FACULTIES) {
    const { doc: liveDoc, isLegacy } = getEffectiveDoc(kind, fac.id);
    const card = el("button", "faculty-card");
    card.type = "button";
    card.setAttribute("data-faculty-id", fac.id);
    card.addEventListener("click", () => {
      navigateTo(`#/${kind}/${fac.id}`);
    });

    const top = el("div", "faculty-card-top");
    const head = el("div", "faculty-card-head");
    head.appendChild(el("h2", "faculty-card-name", fac.name));

    if (liveDoc) {
      const badge = el("span", isLegacy ? "pill pill-light" : "pill pill-dark", liveDoc.version || "Live");
      head.appendChild(badge);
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
      meta.appendChild(
        el("span", "faculty-card-counts", `${classCount} classes · ${itemCount} ${itemLabel}`)
      );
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
        const deptStatus = el(
          "p",
          "faculty-card-date",
          `Live departments (${liveDepts.length}/${fac.departments.length}): ${liveDepts.join(", ")}`
        );
        card.appendChild(deptStatus);
      }
    }

    card.appendChild(meta);
    grid.appendChild(card);
  }
}

// --- Faculty Page ---
function renderFacultyPage() {
  const { kind, facultyId } = state.route;
  const fac = getFacultyById(facultyId);
  if (!fac) {
    navigateTo("#/");
    return;
  }
  const isExam = kind === "exams";
  const columns = isExam ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  const examples = isExam ? fac.examExamples : fac.timetableExamples;
  const rules = isExam ? fac.examRules : fac.timetableRules;
  const sheetName = isExam ? EXAM_SHEET_NAME : TIMETABLE_SHEET_NAME;
  const { doc: liveDoc, isLegacy } = getEffectiveDoc(kind, fac.id);

  // Hero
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

  // Legacy CS & IT migration banner
  if (isLegacy && liveDoc) {
    const itemCount = isExam ? liveDoc.totalPapers ?? 0 : liveDoc.totalLectures ?? 0;
    const itemLabel = isExam ? "papers" : "lectures";
    $("migrationText").textContent =
      `${liveDoc.version} (${liveDoc.totalClasses} classes, ${itemCount} ${itemLabel}) is safe and visible here. Click below to save it into separate Computing storage.`;
    $("migrationBanner").classList.remove("hidden");
  } else {
    $("migrationBanner").classList.add("hidden");
  }

  // Step 1: Structure table with 2 example rows for THIS faculty
  $("step1Desc").textContent = `Sheet name "${sheetName}" with these ${columns.length} columns (matched regardless of order, letter case, or extra spaces). Showing 2 example rows for ${fac.name}.`;

  const tbl = $("exampleTable");
  clear(tbl);
  const thead = document.createElement("thead");
  const hr = document.createElement("tr");
  for (const col of columns) {
    hr.appendChild(el("th", "", col));
  }
  thead.appendChild(hr);
  tbl.appendChild(thead);

  const tbody = document.createElement("tbody");
  for (const row of examples) {
    const tr = document.createElement("tr");
    for (const val of row) {
      tr.appendChild(el("td", "", val));
    }
    tbody.appendChild(tr);
  }
  tbl.appendChild(tbody);

  const rulesList = $("step1Rules");
  clear(rulesList);
  for (const r of rules) {
    rulesList.appendChild(el("li", "", r));
  }

  // Step 2 prompt (strictly filled for THIS faculty only)
  const promptText = isExam ? buildExamPrompt(fac) : buildTimetablePrompt(fac);
  $("promptPreview").textContent = promptText;
  $("copyPromptBtn").textContent = "Copy prompt";

  // Step 5 exam title input
  if (isExam) {
    $("examTitleRow").classList.remove("hidden");
    if (!$("examTitleInput").value.trim()) {
      $("examTitleInput").value = liveDoc?.examData?.title || `${fac.name} Exam Date Sheet`;
    }
  } else {
    $("examTitleRow").classList.add("hidden");
  }

  // Published classes list (with per-class Delete button)
  renderPublishedClasses(kind, fac, liveDoc);

  // If validation preview exists, re-render it
  renderPreviewAndPublish();
}

function renderPublishedClasses(kind, fac, liveDoc) {
  const card = $("publishedClassesCard");
  const list = $("publishedClassesList");
  if (!card || !list) return;

  const isExam = kind === "exams";
  const allClasses = listPublishedClasses(fac.id, kind, liveDoc);
  clear(list);

  if (allClasses.length === 0) {
    card.classList.add("hidden");
    return;
  }

  card.classList.remove("hidden");
  const kindWord = isExam ? "exam date sheets" : "timetables";
  $("publishedClassesTitle").textContent = `Published ${kindWord} (${allClasses.length} ${allClasses.length === 1 ? "class" : "classes"})`;
  $("publishedClassesSubtitle").textContent = isExam
    ? "Delete only a selected program, semester, and section without affecting other classes or faculties."
    : "Delete only a selected program, semester, and section without affecting other classes or faculties.";

  const q = state.publishedFilter.trim().toLowerCase();
  const filtered = q
    ? allClasses.filter((cls) =>
        `${cls.department} ${cls.program} ${cls.semester} ${ordinal(cls.semester)} ${cls.section}`
          .toLowerCase()
          .includes(q)
      )
    : allClasses;

  if (filtered.length === 0) {
    list.appendChild(el("p", "step-subtitle", "No published classes match this filter."));
    return;
  }

  for (const cls of filtered) {
    const row = el("div", "published-class-row");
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
      openConfirmDialog({
        title: `Delete ${cls.program} ${ordinal(cls.semester)} ${cls.section}?`,
        text: `This will delete only this class's published ${isExam ? "exam date sheet" : "timetable"}. All other classes and faculties will stay unchanged.`,
        details: [
          `Faculty: ${cls.facultyName}`,
          `Department: ${cls.department}`,
          `Program: ${cls.program}`,
          `Semester: ${ordinal(cls.semester)} (${cls.semester})`,
          `Section: ${cls.section}`,
          `Entries to delete: ${cls.entryCount} ${cls.entryUnit}`
        ],
        confirmLabel: "Delete",
        danger: true,
        onConfirm: () => handleConfirmDeletePublishedClass(kind, fac.id, cls.key)
      });
    });
    row.appendChild(delBtn);
    list.appendChild(row);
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

  $("fileInput").value = "";
  $("selectedFileLabel").classList.add("hidden");
  $("selectedFileLabel").textContent = "";
  $("clearUploadBtn").classList.add("hidden");
  setBanner($("uploadErrorBox"), "", false);
  setBanner($("uploadNoticeBox"), "", false);
  $("step4Card").classList.add("hidden");
  $("step5Card").classList.add("hidden");
  $("step2Card").classList.add("hidden");
  $("choiceReadyBtn").classList.remove("selected");
  $("choiceHelpBtn").classList.remove("selected");
  $("publishBtn").disabled = true;
}

async function handleFileSelected(fileList) {
  if (!fileList || fileList.length === 0) return;
  if (fileList.length > 1) {
    setBanner($("uploadErrorBox"), "Please upload only ONE .xlsx or .csv file at a time.", true);
    return;
  }
  const file = fileList[0];
  const { kind, facultyId } = state.route;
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
      state.uploadedFileName = "";
      state.editableRows = [];
      state.skippedEmptyRows = 0;
      state.validation = null;
      $("step4Card").classList.add("hidden");
      $("step5Card").classList.add("hidden");
      $("selectedFileLabel").classList.add("hidden");
      $("clearUploadBtn").classList.add("hidden");
      setBanner($("uploadErrorBox"), extracted.errors.join("\n"), true);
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
    state.uploadedFileName = "";
    state.editableRows = [];
    state.skippedEmptyRows = 0;
    state.validation = null;
    $("step4Card")?.classList.add("hidden");
    $("step5Card")?.classList.add("hidden");
    $("selectedFileLabel")?.classList.add("hidden");
    $("clearUploadBtn")?.classList.add("hidden");
    setBanner($("uploadErrorBox"), err?.message || "Could not read this file.", true);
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
    $("step4Card").classList.add("hidden");
    $("step5Card").classList.add("hidden");
    return;
  }

  $("step4Card").classList.remove("hidden");
  $("step5Card").classList.remove("hidden");

  const isExam = val.kind === "exams";
  const columns = isExam ? EXAM_COLUMNS : TIMETABLE_COLUMNS;

  // Stats: total rows read, accepted, rejected, classes, diff, warnings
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

  // Per-department totals
  const deptRow = $("deptCountsRow");
  clear(deptRow);
  for (const d of val.departmentTotals) {
    deptRow.appendChild(
      el("span", "pill pill-light", `${d.department}: ${d.classes} classes, ${d.entries} ${isExam ? "papers" : "lectures"}`)
    );
  }

  // Breakdown counts per Program, Semester, and Section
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
          for (const item of items) {
            pills.appendChild(el("span", "pill pill-light pill-sm", formatItem(item)));
          }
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

  // Errors (Red) — grouped by identical error across row ranges
  const errPanel = $("errorsPanel");
  const errList = $("errorsList");
  clear(errList);
  if (val.groupedErrors.length > 0) {
    const groupCount = val.groupedErrors.length;
    const rejCount = val.summary.rejectedRows;
    $("errorsTitle").textContent = `${groupCount} error group${groupCount > 1 ? "s" : ""} across ${rejCount} rejected row${rejCount === 1 ? "" : "s"} (must be fixed before publishing)`;
    for (const g of val.groupedErrors) {
      errList.appendChild(el("li", "", g.message));
    }
    errPanel.classList.remove("hidden");
  } else {
    errPanel.classList.add("hidden");
  }

  // Warnings (Yellow)
  const warnPanel = $("warningsPanel");
  const warnList = $("warningsList");
  clear(warnList);
  const displayWarnings = val.warnings.filter((w) => w.type !== "missing_live_class");
  if (displayWarnings.length > 0) {
    $("warningsTitle").textContent = `${displayWarnings.length} warning${displayWarnings.length > 1 ? "s" : ""} (please review)`;
    for (const w of displayWarnings) {
      warnList.appendChild(el("li", "", w.message));
    }
    warnPanel.classList.remove("hidden");
  } else {
    warnPanel.classList.add("hidden");
  }

  // Other live departments in this faculty (automatically preserved untouched)
  let preservedBox = $("preservedDeptsPanel");
  if (!preservedBox && $("step4Card")) {
    preservedBox = el("div", "callout callout-info hidden");
    preservedBox.id = "preservedDeptsPanel";
    preservedBox.setAttribute("role", "status");
    const anchor = $("missingClassesPanel") || $("previewTree");
    if (anchor && anchor.parentNode) {
      anchor.parentNode.insertBefore(preservedBox, anchor);
    } else {
      $("step4Card").appendChild(preservedBox);
    }
  }
  if (val.diff.preservedDepartments.length > 0) {
    const keptText = val.diff.preservedDepartments
      .map((d) => `${d.department} (${d.classes} classes, ${d.entries} ${isExam ? "papers" : "lectures"})`)
      .join(", ");
    setBanner(
      preservedBox,
      `Preserved in ${val.faculty.name} (not in this file, will stay live unchanged): ${keptText}.`,
      true
    );
  } else {
    setBanner(preservedBox, "", false);
  }

  // Missing live classes inside uploaded department(s) (separate explicit tick box per class to delete)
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

  // Grouped tree: Department -> Program -> Semester -> Section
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
          left.appendChild(
            el("span", "pill pill-light pill-sm", `${cls.rows.length} ${isExam ? "papers" : "lectures"}`)
          );
          if (cls.status === "added") left.appendChild(el("span", "pill pill-ok pill-sm", "Added"));
          else if (cls.status === "changed") left.appendChild(el("span", "pill pill-warn pill-sm", "Changed"));
          else left.appendChild(el("span", "pill pill-light pill-sm", "Unchanged"));
          summary.appendChild(left);

          const classErrCount = cls.rows.filter((r) => val.rowErrors.has(r._rowIndex)).length;
          if (classErrCount > 0) {
            summary.appendChild(el("span", "pill pill-err pill-sm", `${classErrCount} error rows`));
          }

          details.appendChild(summary);

          const body = el("div", "tree-class-body");
          const scroll = el("div", "table-scroll");
          const table = el("table", "data-table");

          const thead = document.createElement("thead");
          const hRow = document.createElement("tr");
          const showCols = columns.slice(5); // Day/Date .. Note
          for (const c of showCols) hRow.appendChild(el("th", "", c));
          hRow.appendChild(el("th", "", "Actions"));
          thead.appendChild(hRow);
          table.appendChild(thead);

          const tbody = document.createElement("tbody");
          for (const r of cls.rows) {
            const tr = document.createElement("tr");
            if (val.rowErrors.has(r._rowIndex)) tr.classList.add("row-has-error");
            else if (val.rowWarnings.has(r._rowIndex)) tr.classList.add("row-has-warn");

            for (const c of showCols) {
              tr.appendChild(el("td", "", r[c] || ""));
            }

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

  // Rejected rows that could not be grouped into a class (never silently hidden)
  const rejPanel = $("rejectedRowsPanel");
  const rejTable = $("rejectedRowsTable");
  if (rejPanel && rejTable) {
    clear(rejTable);
    if (val.ungroupedRejectedRows.length > 0) {
      $("rejectedRowsTitle").textContent = `${val.ungroupedRejectedRows.length} rejected row${val.ungroupedRejectedRows.length === 1 ? "" : "s"} with invalid class fields (edit or delete below)`;
      const rHead = document.createElement("thead");
      const rHr = document.createElement("tr");
      rHr.appendChild(el("th", "", "Row #"));
      const previewCols = columns.slice(1, 9); // Department .. Course Code
      for (const c of previewCols) rHr.appendChild(el("th", "", c));
      rHr.appendChild(el("th", "", "Actions"));
      rHead.appendChild(rHr);
      rejTable.appendChild(rHead);

      const rBody = document.createElement("tbody");
      for (const r of val.ungroupedRejectedRows) {
        const tr = document.createElement("tr");
        tr.classList.add("row-has-error");
        tr.appendChild(el("td", "", String(r._rowNumber)));
        for (const c of previewCols) {
          tr.appendChild(el("td", "", r[c] || ""));
        }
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

  $("rowModalTitle").textContent = rowIndex === null ? "Add row" : `Edit row`;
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
        opt.textContent = d || "— Select day —";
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
  $("rowModalBackdrop").classList.add("hidden");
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

// --- Confirm Dialog ---
function openConfirmDialog({ title, text, warning = "", details, confirmLabel, danger = false, onConfirm }) {
  $("confirmModalTitle").textContent = title;
  $("confirmModalText").textContent = text;
  setBanner($("confirmModalWarning"), warning, Boolean(warning));
  const ul = $("confirmModalDetails");
  clear(ul);
  for (const d of details || []) {
    ul.appendChild(el("li", "", d));
  }
  const btn = $("confirmProceedBtn");
  btn.textContent = confirmLabel || "Confirm & publish";
  btn.disabled = false;
  btn.classList.toggle("btn-danger", Boolean(danger));
  btn.classList.toggle("btn-primary", !danger);
  state.confirmAction = onConfirm;
  $("confirmModalBackdrop").classList.remove("hidden");
}

function closeConfirmDialog() {
  $("confirmModalBackdrop").classList.add("hidden");
  setBanner($("confirmModalWarning"), "", false);
  state.confirmAction = null;
}

// --- Atomic Firestore Write & Delete (per-faculty, keeps last 5 versions) ---
async function writeFacultySnapshot(kind, facultyId, payload) {
  const rootCol = kind === "exams" ? EXAM_FACULTIES_COLLECTION : TIMETABLE_FACULTIES_COLLECTION;
  const facRef = doc(db, rootCol, facultyId);
  const verCol = collection(db, rootCol, facultyId, VERSIONS_SUBCOLLECTION);
  const verRef = doc(verCol, makeVersionDocId(payload.version));

  // Fetch existing history to prune beyond MAX_HISTORY_VERSIONS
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
  for (const ref of oldVersionRefs) {
    batch.delete(ref);
  }
  await batch.commit();

  if (kind === "exams") {
    state.examDocs[facultyId] = payload;
  } else {
    state.timetableDocs[facultyId] = payload;
  }
}

async function deleteFacultySnapshot(kind, facultyId) {
  const isExam = kind === "exams";
  const rootCol = isExam ? EXAM_FACULTIES_COLLECTION : TIMETABLE_FACULTIES_COLLECTION;
  const batch = writeBatch(db);
  batch.delete(doc(db, rootCol, facultyId));

  // If the last Computing class is deleted, also delete legacy fallback doc so deleted data cannot reappear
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

async function handleConfirmDeletePublishedClass(kind, facultyId, targetClassKey) {
  const isExam = kind === "exams";
  const { doc: liveDoc } = getEffectiveDoc(kind, facultyId);
  if (!liveDoc) {
    closeConfirmDialog();
    return;
  }

  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Deleting…";

  try {
    const publishedBy = getActorDisplayName();
    const result = isExam
      ? deleteClassFromExamDoc(facultyId, liveDoc, targetClassKey, { publishedBy })
      : deleteClassFromTimetableDoc(facultyId, liveDoc, targetClassKey, { publishedBy });

    if (result.deletedAll) {
      await deleteFacultySnapshot(kind, facultyId);
    } else {
      await writeFacultySnapshot(kind, facultyId, result.nextPayload);
    }

    closeConfirmDialog();
    if (state.editableRows.length > 0) {
      runValidationAndRender();
    }
    renderFacultyPage();

    const c = result.deletedClass;
    setBanner(
      $("pageToast"),
      `Deleted ${c.program} ${ordinal(c.semester)} Semester Section ${c.section} (${c.entryCount} ${c.entryUnit}) from ${c.facultyName}.`,
      true
    );
  } catch (err) {
    $("confirmProceedBtn").disabled = false;
    $("confirmProceedBtn").textContent = "Delete";
    closeConfirmDialog();
    setBanner($("uploadErrorBox"), `Delete failed: ${err?.message || err}`, true);
  }
}

async function handleConfirmPublish() {
  const { kind, facultyId } = state.route;
  const { doc: liveDoc } = getEffectiveDoc(kind, facultyId);
  const isExam = kind === "exams";
  const liveData = isExam ? liveDoc?.examData || null : liveDoc?.timetableData || null;

  // Always re-run the shared normalization & validation pipeline right before publishing
  const val = validateFacultyRows(state.editableRows, facultyId, kind, liveData, {
    skippedEmptyRows: state.skippedEmptyRows
  });
  state.validation = val;
  if (!val || !val.isValid) {
    closeConfirmDialog();
    renderPreviewAndPublish();
    setBanner($("uploadErrorBox"), "Publish blocked: fix the validation errors shown below before publishing.", true);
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
    closeConfirmDialog();
    resetUploadWorkspace();
    renderFacultyPage();
    setBanner(
      $("pageToast"),
      `Published ${val.faculty.name} ${payload.version} (${payload.totalClasses} classes, ${isExam ? payload.totalPapers + " papers" : payload.totalLectures + " lectures"}). Other faculties were not changed.`,
      true
    );
  } catch (err) {
    $("confirmProceedBtn").disabled = false;
    $("confirmProceedBtn").textContent = "Confirm & publish";
    closeConfirmDialog();
    setBanner($("uploadErrorBox"), `Publish failed: ${err?.message || err}`, true);
  }
}

async function handleMigrateLegacy() {
  const { kind, facultyId } = state.route;
  if (facultyId !== "computing") return;
  const { doc: liveDoc, isLegacy } = getEffectiveDoc(kind, facultyId);
  if (!isLegacy || !liveDoc) return;

  const btn = $("migrateBtn");
  btn.disabled = true;
  btn.textContent = "Moving…";
  try {
    await writeFacultySnapshot(kind, "computing", liveDoc);
    renderFacultyPage();
    setBanner(
      $("pageToast"),
      `Computing live data (${liveDoc.version}, ${liveDoc.totalClasses} classes) is now stored separately in Computing storage.`,
      true
    );
  } catch (err) {
    setBanner($("uploadErrorBox"), `Move failed: ${err?.message || err}`, true);
  } finally {
    btn.disabled = false;
    btn.textContent = "Move to Computing";
  }
}

// --- Version History & Restore ---
async function openHistoryModal() {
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

  // When viewing Computing and history is empty or legacy exists, show legacy CS & IT versions too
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
      // ignore if restricted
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
    meta.appendChild(
      el("span", "", `${formatDate(d.updatedAtMillis)}${d.sourceFileName ? " · " + d.sourceFileName : ""}`)
    );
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
            closeConfirmDialog();
            renderFacultyPage();
            setBanner($("pageToast"), `Restored ${fac.name} to ${restored.version}.`, true);
          } catch (err) {
            closeConfirmDialog();
            setBanner($("uploadErrorBox"), `Restore failed: ${err?.message || err}`, true);
          }
        }
      });
    });
    row.appendChild(restoreBtn);
    list.appendChild(row);
  }
}

// --- Template Download (.xlsx) ---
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

// --- Copy Prompt ---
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
  setTimeout(() => {
    if (btn.textContent === "Copied") btn.textContent = "Copy prompt";
  }, 2500);
}

// --- Settings: Holidays Management (owner and sub admins) ---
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
  if (selectedProgram && !matched) {
    customOpt.selected = true;
  }
  sel.appendChild(customOpt);

  const useCustom = sel.value === "__custom__";
  $("holidayProgramCustomWrap").classList.toggle("hidden", !useCustom);
  if (useCustom && selectedProgram) {
    $("holidayProgramCustomInput").value = selectedProgram;
  } else if (!useCustom) {
    $("holidayProgramCustomInput").value = "";
  }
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
  if (!needProgram) {
    $("holidayProgramCustomWrap").classList.add("hidden");
  }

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

  const rawEmail = String(holiday.createdByEmail || "");
  const safeLegacyEmail = rawEmail && !rawEmail.toLowerCase().endsWith("@admin.ordin.local") ? rawEmail : "";
  const addedBy = holiday.createdByName || safeLegacyEmail || "Admin";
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
  if (!$("holidayFacultySelect").options.length) {
    populateHolidayFacultySelect("");
  }
  syncHolidayScopeFields();

  const { upcoming, past } = splitUpcomingAndPastHolidays(state.holidays, getKarachiTodayDateKey());
  const upList = $("upcomingHolidaysList");
  const pastList = $("pastHolidaysList");
  clear(upList);
  clear(pastList);

  $("upcomingHolidaysCount").textContent =
    upcoming.length === 0
      ? "No upcoming holidays scheduled."
      : `${upcoming.length} upcoming ${upcoming.length === 1 ? "holiday" : "holidays"}`;
  $("pastHolidaysCount").textContent =
    past.length === 0
      ? "No past holidays recorded."
      : `${past.length} past ${past.length === 1 ? "holiday" : "holidays"}`;

  if (upcoming.length === 0) {
    upList.appendChild(el("p", "step-subtitle", "No upcoming holidays yet. Add one above."));
  } else {
    for (const h of upcoming) {
      upList.appendChild(renderHolidayRow(h, false));
    }
  }

  if (past.length === 0) {
    pastList.appendChild(el("p", "step-subtitle", "No past holidays."));
  } else {
    for (const h of past) {
      pastList.appendChild(renderHolidayRow(h, true));
    }
  }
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
    department:
      scopeType === "department"
        ? $("holidayDeptSelect").value
        : selectedProgOpt?.dataset?.department || "",
    program: programVal
  });

  if (!validated.ok) {
    setBanner($("holidaysError"), validated.error, true);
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
    closeConfirmDialog();
    resetHolidayForm();
    await loadHolidays();
    renderSettingsHolidays();
    renderLiveWidgetPreview();
    setBanner(
      $("holidaysToast"),
      existingHoliday
        ? `Updated holiday "${holidayData.title}".`
        : `Saved holiday "${holidayData.title}".`,
      true
    );
  } catch (err) {
    closeConfirmDialog();
    setBanner($("holidaysError"), `Could not save holiday: ${err?.message || err}`, true);
  }
}

async function handleConfirmDeleteHoliday(holiday) {
  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Deleting…";
  try {
    await deleteDoc(doc(db, HOLIDAYS_COLLECTION, holiday.id));
    closeConfirmDialog();
    if (state.editingHolidayId === holiday.id) {
      resetHolidayForm();
    }
    await loadHolidays();
    renderSettingsHolidays();
    renderLiveWidgetPreview();
    setBanner($("holidaysToast"), `Deleted holiday "${holiday.title}".`, true);
  } catch (err) {
    closeConfirmDialog();
    setBanner($("holidaysError"), `Could not delete holiday: ${err?.message || err}`, true);
  }
}

// --- Campus Notice Banner & Live Android Widget Preview ---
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
  setBanner($("noticeToast"), "", false);
  setBanner($("noticeError"), "", false);

  const validated = validateCampusNoticeInput({
    text: $("noticeTextInput").value,
    scopeType: $("noticeScopeSelect").value,
    facultyId: $("noticeFacultySelect").value,
    expiresOn: $("noticeExpiresInput").value
  });

  if (!validated.ok) {
    setBanner($("noticeError"), validated.error, true);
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
    renderCampusNoticeForm();
    renderLiveWidgetPreview();
    setBanner($("noticeToast"), "Campus notice published to the Android widget and Home screen.", true);
  } catch (err) {
    setBanner($("noticeError"), `Could not publish notice: ${err?.message || err}`, true);
  } finally {
    btn.disabled = false;
    btn.textContent = "Publish notice";
  }
}

async function handleClearCampusNotice() {
  setBanner($("noticeToast"), "", false);
  setBanner($("noticeError"), "", false);
  const btn = $("clearNoticeBtn");
  btn.disabled = true;
  btn.textContent = "Clearing…";

  try {
    await deleteDoc(doc(db, CAMPUS_NOTICES_COLLECTION, CAMPUS_NOTICE_DOC_ID));
    state.campusNotice = null;
    renderCampusNoticeForm();
    renderLiveWidgetPreview();
    setBanner($("noticeToast"), "Campus notice cleared.", true);
  } catch (err) {
    setBanner($("noticeError"), `Could not clear notice: ${err?.message || err}`, true);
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

  // Header
  const header = el("div", "ow-header");
  const headerLeft = el("div", "ow-header-left");
  headerLeft.appendChild(el("div", "ow-class-name", model.headerTitle));
  headerLeft.appendChild(el("div", "ow-date", model.dateLabel));
  header.appendChild(headerLeft);
  header.appendChild(el("span", "ow-brand-pill", "Ordin"));
  root.appendChild(header);

  // Optional live Campus Notice banner
  if (model.noticeText) {
    const noticeRow = el("div", "ow-notice");
    noticeRow.appendChild(el("span", "ow-notice-dot"));
    noticeRow.appendChild(el("span", "", model.noticeText));
    root.appendChild(noticeRow);
  }

  // Hero card
  const hero = el("div", model.isHeroHighlighted ? "ow-hero is-sand" : "ow-hero");
  const heroTop = el("div", "ow-hero-top");
  heroTop.appendChild(el("span", "ow-badge", model.badge));
  if (model.statusText) {
    heroTop.appendChild(el("span", "ow-status", model.statusText));
  }
  hero.appendChild(heroTop);
  hero.appendChild(el("div", "ow-hero-title", model.heroTitle));
  if (model.heroSubtitle) {
    hero.appendChild(el("div", "ow-hero-sub", model.heroSubtitle));
  }
  if (model.heroTime || model.heroRoom) {
    const heroMeta = el("div", "ow-hero-meta");
    heroMeta.appendChild(el("span", "", model.heroTime || ""));
    heroMeta.appendChild(el("span", "", model.heroRoom || ""));
    hero.appendChild(heroMeta);
  }
  root.appendChild(hero);

  // Expanded 4x4 upcoming list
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

// --- Owner-only Admin Users Management (Sub admins only) ---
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
    if (updates.length > 0) {
      await Promise.all(updates);
    }
  } catch {
    // ignore background migration failure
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
        true
      );
    }

    const snap = await getDocs(collection(db, ADMINS_COLLECTION));
    const users = [];
    snap.forEach((d) => {
      const data = d.data() || {};
      const normalizedRole = data.role === "owner" ? "owner" : "subadmin";
      users.push({
        uid: d.id,
        username: String(data.username || "").trim().toLowerCase(),
        name: String(data.name || ""),
        role: normalizedRole,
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
    setBanner($("adminsError"), `Failed to load admin users: ${err?.message || err}`, true);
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
    head.appendChild(
      el("span", isOwnerItem ? "pill pill-dark pill-sm" : "pill pill-light pill-sm", isOwnerItem ? "Owner" : "Sub admin")
    );
    head.appendChild(el("span", item.active ? "pill pill-ok pill-sm" : "pill pill-err pill-sm", item.active ? "Active" : "Disabled"));
    if (isSelf) {
      head.appendChild(el("span", "pill pill-light pill-sm", "You"));
    }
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
          details: [
            `Name: ${item.name || "-"}`,
            `Username: @${item.username || "-"}`,
            "Role: Sub admin"
          ],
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
  if (!isOwnerProfile()) return;

  setBanner($("adminsToast"), "", false);
  setBanner($("adminsError"), "", false);

  const name = $("newAdminName").value.trim();
  const usernameCheck = validateUsername($("newAdminUsername").value);
  const password = $("newAdminPassword").value;
  const role = "subadmin";

  if (!name) {
    setBanner($("adminsError"), "Please enter the sub admin's full name.", true);
    return;
  }
  if (!usernameCheck.valid) {
    setBanner($("adminsError"), usernameCheck.error, true);
    return;
  }
  const username = usernameCheck.username;
  if (
    username === state.adminProfile?.username ||
    state.adminUsers.some((u) => u.username === username)
  ) {
    setBanner(
      $("adminsError"),
      "That username is already taken and cannot be reused. Choose a different username.",
      true
    );
    return;
  }
  if (!password || password.length < 6) {
    setBanner($("adminsError"), "Password must be at least 6 characters.", true);
    return;
  }

  const internalAuthEmail = usernameToAuthEmail(username);
  if (!internalAuthEmail) {
    setBanner($("adminsError"), "Please enter a valid username.", true);
    return;
  }

  const btn = $("addAdminBtn");
  btn.disabled = true;
  btn.textContent = "Adding…";

  // Use a short-lived secondary Firebase App so creating the sub admin NEVER signs the owner out.
  let secondaryApp = null;
  let secondaryAuth = null;
  try {
    secondaryApp = initializeApp(FIREBASE_CONFIG, `adminCreator_${Date.now()}`);
    secondaryAuth = getAuth(secondaryApp);
    const cred = await createUserWithEmailAndPassword(secondaryAuth, internalAuthEmail, password);
    const newUid = cred.user.uid;

    // Immediately sign out and destroy secondary app before writing admin doc with owner's primary session
    await signOut(secondaryAuth).catch(() => {});
    await deleteApp(secondaryApp).catch(() => {});
    secondaryApp = null;
    secondaryAuth = null;

    const now = Date.now();
    await setDoc(doc(db, ADMINS_COLLECTION, newUid), {
      username,
      name,
      role,
      active: true,
      createdAtMillis: now,
      updatedAtMillis: now
    });

    $("addAdminForm").reset();
    setBanner($("adminsToast"), `Added ${name} (@${username}) as an active sub admin.`, true);
    await loadAndRenderAdminUsers();
  } catch (err) {
    const code = err?.code || "";
    if (code === "auth/email-already-in-use") {
      setBanner(
        $("adminsError"),
        "That username is already taken and cannot be reused. Choose a different username.",
        true
      );
    } else if (code === "auth/invalid-email") {
      setBanner(
        $("adminsError"),
        "Username can only contain letters, numbers, dots (.), and underscores (_).",
        true
      );
    } else if (code === "auth/weak-password") {
      setBanner($("adminsError"), "Password is too weak. Use at least 6 characters.", true);
    } else {
      setBanner($("adminsError"), "Could not add sub admin. Please try again.", true);
    }
  } finally {
    if (secondaryAuth) await signOut(secondaryAuth).catch(() => {});
    if (secondaryApp) await deleteApp(secondaryApp).catch(() => {});
    $("newAdminPassword").value = "";
    btn.disabled = false;
    btn.textContent = "Add sub admin";
  }
}

async function handleChangeOwnerPassword(e) {
  e.preventDefault();
  if (!isOwnerProfile() || !state.user) return;

  setBanner($("ownerPasswordToast"), "", false);
  setBanner($("ownerPasswordError"), "", false);

  const currentPassword = $("currentOwnerPassword").value;
  const newPassword = $("newOwnerPassword").value;
  const confirmPassword = $("confirmOwnerPassword").value;

  const check = validatePasswordChange({ currentPassword, newPassword, confirmPassword });
  if (!check.valid) {
    setBanner($("ownerPasswordError"), check.error, true);
    return;
  }

  const internalAuthEmail = usernameToAuthEmail(state.adminProfile.username);
  if (!internalAuthEmail) {
    setBanner($("ownerPasswordError"), "Could not verify your account. Please sign in again.", true);
    return;
  }

  const btn = $("updateOwnerPasswordBtn");
  btn.disabled = true;
  btn.textContent = "Updating…";
  try {
    const credential = EmailAuthProvider.credential(internalAuthEmail, currentPassword);
    await reauthenticateWithCredential(state.user, credential);
    await updatePassword(state.user, newPassword);
    setBanner($("ownerPasswordToast"), "Your password has been updated.", true);
  } catch (err) {
    const code = err?.code || "";
    if (code === "auth/wrong-password" || code === "auth/invalid-credential") {
      setBanner($("ownerPasswordError"), "Current password is incorrect.", true);
    } else if (code === "auth/weak-password") {
      setBanner($("ownerPasswordError"), "New password must be at least 6 characters.", true);
    } else if (code === "auth/too-many-requests") {
      setBanner($("ownerPasswordError"), "Too many attempts. Please wait a moment and try again.", true);
    } else if (code === "auth/requires-recent-login") {
      setBanner($("ownerPasswordError"), "Please sign out and sign in again, then retry changing your password.", true);
    } else {
      setBanner($("ownerPasswordError"), "Could not update password. Please try again.", true);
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
  if (!isOwnerProfile()) return;
  if (item.uid === state.user?.uid || item.role === "owner") return;
  setBanner($("adminsToast"), "", false);
  setBanner($("adminsError"), "", false);
  try {
    const nextActive = !item.active;
    await updateDoc(doc(db, ADMINS_COLLECTION, item.uid), {
      role: "subadmin",
      active: nextActive,
      updatedAtMillis: Date.now()
    });
    setBanner(
      $("adminsToast"),
      `${nextActive ? "Enabled" : "Disabled"} access for ${item.name || `@${item.username}`}.`,
      true
    );
    await loadAndRenderAdminUsers();
  } catch (err) {
    setBanner($("adminsError"), `Could not update sub admin: ${err?.message || err}`, true);
  }
}

async function handleConfirmRemoveAdmin(item) {
  if (!isOwnerProfile()) return;
  if (item.uid === state.user?.uid || item.role === "owner") {
    closeConfirmDialog();
    return;
  }
  $("confirmProceedBtn").disabled = true;
  $("confirmProceedBtn").textContent = "Removing…";
  try {
    await deleteDoc(doc(db, ADMINS_COLLECTION, item.uid));
    closeConfirmDialog();
    setBanner($("adminsToast"), `Removed sub admin access for ${item.name || `@${item.username}`}.`, true);
    await loadAndRenderAdminUsers();
  } catch (err) {
    closeConfirmDialog();
    setBanner($("adminsError"), `Could not remove sub admin: ${err?.message || err}`, true);
  }
}

// --- Bind Events ---
function bindEvents() {
  $("loginForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    setBanner($("loginError"), "", false);
    state.lastAuthError = "";

    const rawUsername = $("loginUsername").value;
    const password = $("loginPassword").value;
    const internalAuthEmail = usernameToAuthEmail(rawUsername);
    if (!internalAuthEmail || !password) {
      $("loginPassword").value = "";
      setBanner($("loginError"), LOGIN_FAILED_MESSAGE, true);
      return;
    }

    const btn = $("signInBtn");
    btn.disabled = true;
    btn.textContent = "Signing in…";
    try {
      await signInWithEmailAndPassword(auth, internalAuthEmail, password);
    } catch {
      setBanner($("loginError"), LOGIN_FAILED_MESSAGE, true);
    } finally {
      $("loginPassword").value = "";
      btn.disabled = false;
      btn.textContent = "Sign in";
    }
  });

  $("signOutBtn").addEventListener("click", async () => {
    state.lastAuthError = "";
    await signOut(auth);
  });

  $("openAdminsBtn").addEventListener("click", () => {
    if (isOwnerProfile()) {
      navigateTo("#/admins");
    }
  });

  $("adminsBackBtn").addEventListener("click", () => navigateTo("#/"));
  $("addAdminForm").addEventListener("submit", handleAddAdmin);
  $("ownerPasswordForm").addEventListener("submit", handleChangeOwnerPassword);

  $("publishedClassesSearch").addEventListener("input", (e) => {
    state.publishedFilter = e.target.value || "";
    const { kind, facultyId } = state.route;
    const fac = getFacultyById(facultyId);
    if (fac) {
      const { doc: liveDoc } = getEffectiveDoc(kind, fac.id);
      renderPublishedClasses(kind, fac, liveDoc);
    }
  });

  $("brandHomeLink").addEventListener("click", (e) => {
    e.preventDefault();
    navigateTo("#/");
  });

  $("tabTimetable").addEventListener("click", () => navigateTo("#/timetable"));
  $("tabExams").addEventListener("click", () => navigateTo("#/exams"));
  $("tabSettings").addEventListener("click", () => navigateTo("#/settings"));

  // Holiday Settings events
  $("holidayModeSingle").addEventListener("click", () => setHolidayDateMode("single"));
  $("holidayModeRange").addEventListener("click", () => setHolidayDateMode("range"));
  $("holidayScopeSelect").addEventListener("change", () => syncHolidayScopeFields({ department: "", program: "" }));
  $("holidayFacultySelect").addEventListener("change", () => {
    const facId = $("holidayFacultySelect").value;
    if ($("holidayScopeSelect").value === "department") {
      populateHolidayDeptSelect(facId, "");
    } else if ($("holidayScopeSelect").value === "program") {
      populateHolidayProgramSelect(facId, "");
    }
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

  // Choices A / B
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

  // Upload drop zone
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

  // Row edit modal
  $("rowModalCloseBtn").addEventListener("click", closeRowModal);
  $("rowModalCancelBtn").addEventListener("click", closeRowModal);
  $("rowModalForm").addEventListener("submit", handleSaveRow);
  $("rowModalBackdrop").addEventListener("click", (e) => {
    if (e.target === $("rowModalBackdrop")) closeRowModal();
  });

  // Publish button -> confirmation dialog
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
        deleteCount > 0
          ? `Live classes ticked for deletion: ${deleteCount}`
          : `All existing classes not in this file will be kept.`
      ],
      confirmLabel: `Publish ${nextVer}`,
      onConfirm: handleConfirmPublish
    });
  });

  $("confirmModalCloseBtn").addEventListener("click", closeConfirmDialog);
  $("confirmCancelBtn").addEventListener("click", closeConfirmDialog);
  $("confirmProceedBtn").addEventListener("click", () => {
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
      $("historyModalBackdrop").classList.add("hidden");
    }
  });
}

// --- Boot ---
bindEvents();

onAuthStateChanged(auth, async (user) => {
  window.__ORDIN_BOOTED__ = true;
  $("bootLoader").classList.add("hidden");

  if (!user) {
    state.user = null;
    state.adminProfile = null;
    state.adminUsers = [];
    $("openAdminsBtn").classList.add("hidden");
    $("appShell").classList.add("hidden");
    $("loginView").classList.remove("hidden");
    if (state.lastAuthError) {
      setBanner($("loginError"), state.lastAuthError, true);
      state.lastAuthError = "";
    }
    return;
  }

  // Verify the signed-in user is a password-authenticated @admin.ordin.local account
  // with a matching active record in the `admins` collection (never a Google account).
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
    state.user = null;
    state.adminProfile = null;
    state.adminUsers = [];
    state.holidays = [];
    state.lastAuthError = LOGIN_FAILED_MESSAGE;
    $("openAdminsBtn").classList.add("hidden");
    $("appShell").classList.add("hidden");
    $("loginView").classList.remove("hidden");
    setBanner($("loginError"), LOGIN_FAILED_MESSAGE, true);
    await signOut(auth).catch(() => {});
    return;
  }

  state.user = user;
  state.adminProfile = adminData;
  state.lastAuthError = "";
  setBanner($("loginError"), "", false);
  const roleLabel = isOwnerProfile(adminData) ? "Owner" : "Sub admin";
  $("adminUserLabel").textContent = adminData.name
    ? `${adminData.name} (${roleLabel}) · @${adminData.username}`
    : `@${adminData.username} (${roleLabel})`;
  $("openAdminsBtn").classList.toggle("hidden", !isOwnerProfile(adminData));
  $("loginView").classList.add("hidden");
  $("appShell").classList.remove("hidden");

  await Promise.all([
    loadAllFacultyDocs(),
    loadHolidays(),
    loadCampusNotice(),
    isOwnerProfile(adminData) ? migrateLegacyAdminRolesIfOwner() : Promise.resolve(0)
  ]);
  state.route = parseHashRoute();
  renderCurrentRoute();
});
