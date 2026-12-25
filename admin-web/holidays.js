// Pure holiday validation, scope matching, exam-overlap detection, and formatting helpers.
// Zero DOM / Firebase imports so it can be unit-tested directly with Node.

import { FACULTIES, getFacultyById } from "./faculties.js";

export const HOLIDAY_SCOPES = [
  { value: "university", label: "Whole university" },
  { value: "faculty", label: "One faculty" },
  { value: "department", label: "One department" },
  { value: "program", label: "One program" }
];

// Default catalog programs matching Android DepartmentsData.kt so admins can add program-scoped
// holidays even before a faculty's timetable is published.
export const DEFAULT_PROGRAMS_BY_FACULTY = {
  computing: [
    { code: "BSAI", name: "BS Artificial Intelligence", department: "Computer Science & Information Technology" },
    { code: "BSCS", name: "BS Computer Science", department: "Computer Science & Information Technology" },
    { code: "BSIT", name: "BS Information Technology", department: "Computer Science & Information Technology" },
    { code: "BSSE", name: "BS Software Engineering", department: "Computer Science & Information Technology" }
  ],
  sciences: [
    { code: "BS Chemistry", name: "BS Chemistry", department: "Chemistry" },
    { code: "BS Biological Sciences", name: "BS Biological Sciences", department: "Biological Sciences" },
    { code: "BS Mathematics", name: "BS Mathematics", department: "Mathematics" },
    { code: "BS Statistics", name: "BS Statistics", department: "Statistics" },
    { code: "BS Physics", name: "BS Physics", department: "Physics" }
  ],
  management: [
    { code: "BBA", name: "BBA", department: "Business Administration" },
    { code: "BS Commerce", name: "BS Commerce", department: "Commerce" },
    { code: "BS Economics", name: "BS Economics", department: "Economics" }
  ],
  arts: [
    { code: "BS Media Studies", name: "BS Communication & Media Studies", department: "Communication & Media Studies" },
    { code: "BS English", name: "BS English", department: "English" },
    { code: "BS Islamic Studies", name: "BS Islamic Studies", department: "Islamic Studies" },
    { code: "BS Sports Sciences", name: "BS Sports Sciences", department: "Sports Sciences" },
    { code: "BS Urdu", name: "BS Urdu", department: "Urdu" }
  ],
  social: [
    { code: "BS Education", name: "BS Education", department: "Education" },
    { code: "BS IR", name: "BS International Relations", department: "International Relations" },
    { code: "BS Psychology", name: "BS Psychology", department: "Psychology" }
  ]
};

const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

export function normalizeCompactKey(value) {
  return String(value || "")
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "");
}

export function normalizeDepartmentKey(facultyId, rawDept) {
  const clean = String(rawDept || "").trim().replace(/\s+/g, " ");
  const fac = getFacultyById(facultyId);
  if (!clean) return fac?.departments?.[0] || "";
  const lower = clean.toLowerCase();
  if (
    fac?.id === "computing" &&
    (lower.includes("computer science") || lower.includes("cs & it") || lower.includes("dcsit"))
  ) {
    return fac.departments[0];
  }
  const stripped = lower.replace(/^department of\s+/i, "").trim();
  const match = fac?.departments?.find(
    (d) => d.toLowerCase() === lower || d.toLowerCase() === stripped
  );
  return match || clean;
}

export function getKarachiTodayDateKey(nowMillis = Date.now()) {
  try {
    const parts = new Intl.DateTimeFormat("en-CA", {
      timeZone: "Asia/Karachi",
      year: "numeric",
      month: "2-digit",
      day: "2-digit"
    }).formatToParts(new Date(nowMillis));
    const y = parts.find((p) => p.type === "year")?.value;
    const m = parts.find((p) => p.type === "month")?.value;
    const d = parts.find((p) => p.type === "day")?.value;
    if (y && m && d) return `${y}-${m}-${d}`;
  } catch {
    // fall through
  }
  const dt = new Date(nowMillis + 5 * 60 * 60 * 1000);
  const y = dt.getUTCFullYear();
  const m = String(dt.getUTCMonth() + 1).padStart(2, "0");
  const d = String(dt.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function isValidIsoDate(dateKey) {
  if (!ISO_DATE_RE.test(String(dateKey || "").trim())) return false;
  const [y, m, d] = String(dateKey).split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  return (
    dt.getUTCFullYear() === y &&
    dt.getUTCMonth() === m - 1 &&
    dt.getUTCDate() === d
  );
}

export function countInclusiveDays(startDate, endDate) {
  if (!isValidIsoDate(startDate) || !isValidIsoDate(endDate) || endDate < startDate) return 0;
  const [sy, sm, sd] = startDate.split("-").map(Number);
  const [ey, em, ed] = endDate.split("-").map(Number);
  const startUtc = Date.UTC(sy, sm - 1, sd);
  const endUtc = Date.UTC(ey, em - 1, ed);
  return Math.round((endUtc - startUtc) / 86400000) + 1;
}

export function formatShortDateKey(dateKey) {
  if (!isValidIsoDate(dateKey)) return String(dateKey || "");
  const [y, m, d] = dateKey.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  try {
    return new Intl.DateTimeFormat("en-GB", {
      timeZone: "UTC",
      weekday: "short",
      day: "numeric",
      month: "short",
      year: "numeric"
    }).format(dt);
  } catch {
    return dateKey;
  }
}

export function formatHolidayDateSummary(startDate, endDate) {
  if (!endDate || startDate === endDate) {
    return formatShortDateKey(startDate);
  }
  const days = countInclusiveDays(startDate, endDate);
  return `${formatShortDateKey(startDate)} to ${formatShortDateKey(endDate)} (${days} days, inclusive)`;
}

export function formatHolidayScopeLabel(holiday) {
  if (!holiday) return "";
  switch (holiday.scopeType) {
    case "university":
      return "Whole university";
    case "faculty": {
      const facName = holiday.facultyName || getFacultyById(holiday.facultyId)?.name || holiday.facultyId || "Faculty";
      return `Faculty: ${facName}`;
    }
    case "department": {
      const facName = holiday.facultyName || getFacultyById(holiday.facultyId)?.name || "";
      return facName
        ? `Department: ${holiday.department} (${facName})`
        : `Department: ${holiday.department}`;
    }
    case "program": {
      const facName = holiday.facultyName || getFacultyById(holiday.facultyId)?.name || "";
      return facName
        ? `Program: ${holiday.program} (${facName})`
        : `Program: ${holiday.program}`;
    }
    default:
      return String(holiday.scopeType || "");
  }
}

export function validateHolidayInput(input) {
  const title = String(input?.title || "").trim().replace(/\s+/g, " ");
  const dateMode = input?.dateMode === "range" ? "range" : "single";
  const startDate = String(input?.startDate || "").trim();
  const endDate = dateMode === "range" ? String(input?.endDate || "").trim() : startDate;
  const scopeType = String(input?.scopeType || "university").trim().toLowerCase();

  if (!title) {
    return { ok: false, error: "Please enter a holiday title." };
  }
  if (title.length > 140) {
    return { ok: false, error: "Holiday title must be 140 characters or fewer." };
  }
  if (!isValidIsoDate(startDate)) {
    return { ok: false, error: dateMode === "range" ? "Please choose a valid From date." : "Please choose a valid date." };
  }
  if (dateMode === "range") {
    if (!isValidIsoDate(endDate)) {
      return { ok: false, error: "Please choose a valid To date." };
    }
    if (endDate < startDate) {
      return { ok: false, error: "The To date cannot be earlier than the From date." };
    }
  }

  let facultyId = null;
  let facultyName = null;
  let department = null;
  let program = null;

  if (scopeType === "university") {
    // Whole university — no extra scope fields
  } else if (scopeType === "faculty") {
    const fac = getFacultyById(input?.facultyId);
    if (!fac) {
      return { ok: false, error: "Please choose a faculty." };
    }
    facultyId = fac.id;
    facultyName = fac.name;
  } else if (scopeType === "department") {
    const fac = getFacultyById(input?.facultyId);
    if (!fac) {
      return { ok: false, error: "Please choose a faculty." };
    }
    const cleanDept = String(input?.department || "").trim().replace(/\s+/g, " ");
    if (!cleanDept) {
      return { ok: false, error: "Please choose a department." };
    }
    facultyId = fac.id;
    facultyName = fac.name;
    department = normalizeDepartmentKey(fac.id, cleanDept);
  } else if (scopeType === "program") {
    const fac = getFacultyById(input?.facultyId);
    if (!fac) {
      return { ok: false, error: "Please choose a faculty." };
    }
    const cleanProg = String(input?.program || "").trim().replace(/\s+/g, " ");
    if (!cleanProg) {
      return { ok: false, error: "Please choose or enter a program." };
    }
    const cleanDept = String(input?.department || "").trim().replace(/\s+/g, " ");
    facultyId = fac.id;
    facultyName = fac.name;
    department = cleanDept ? normalizeDepartmentKey(fac.id, cleanDept) : null;
    program = cleanProg;
  } else {
    return { ok: false, error: "Please choose a valid scope." };
  }

  return {
    ok: true,
    value: {
      title,
      startDate,
      endDate,
      scopeType,
      facultyId,
      facultyName,
      department,
      program
    }
  };
}

/**
 * Checks whether a holiday covers a published exam class entry within a given faculty.
 */
export function doesHolidayCoverExamClass(holiday, examClass, facultyId) {
  if (!holiday || !examClass) return false;
  if (holiday.scopeType === "university") return true;

  const targetFacId = String(holiday.facultyId || "").trim().toLowerCase();
  const classFacId = String(facultyId || "").trim().toLowerCase();
  if (!targetFacId || targetFacId !== classFacId) return false;

  if (holiday.scopeType === "faculty") return true;

  if (holiday.scopeType === "department") {
    const targetDept = normalizeDepartmentKey(targetFacId, holiday.department);
    const classDept = normalizeDepartmentKey(classFacId, examClass.department);
    return targetDept.toLowerCase() === classDept.toLowerCase();
  }

  if (holiday.scopeType === "program") {
    const targetProgKey = normalizeCompactKey(holiday.program);
    const classProgKey = normalizeCompactKey(examClass.program);
    if (targetProgKey && classProgKey && targetProgKey === classProgKey) return true;

    // Also match default catalog code <-> full name (e.g. "BSAI" <-> "BS Artificial Intelligence")
    const defaults = DEFAULT_PROGRAMS_BY_FACULTY[classFacId] || [];
    const matchedCatalog = defaults.find(
      (p) =>
        normalizeCompactKey(p.code) === targetProgKey ||
        normalizeCompactKey(p.name) === targetProgKey
    );
    if (matchedCatalog) {
      return (
        classProgKey === normalizeCompactKey(matchedCatalog.code) ||
        classProgKey === normalizeCompactKey(matchedCatalog.name)
      );
    }
    return false;
  }

  return false;
}

/**
 * Finds all published exam papers that fall inside [holiday.startDate .. holiday.endDate] (inclusive)
 * AND belong to the holiday's selected scope.
 * Accepts per-faculty examDocs map plus optional legacy Computing examDoc.
 */
export function findOverlappingExamPapers(holiday, examDocsByFaculty = {}, legacyExamDoc = null) {
  if (!holiday || !isValidIsoDate(holiday.startDate) || !isValidIsoDate(holiday.endDate)) {
    return [];
  }

  const effectiveDocs = {};
  for (const fac of FACULTIES) {
    if (examDocsByFaculty && examDocsByFaculty[fac.id]) {
      effectiveDocs[fac.id] = examDocsByFaculty[fac.id];
    } else if (fac.id === "computing" && legacyExamDoc) {
      effectiveDocs.computing = legacyExamDoc;
    }
  }

  const overlaps = [];
  for (const [facultyId, docData] of Object.entries(effectiveDocs)) {
    const examData = docData?.examData || (Array.isArray(docData?.classes) ? docData : null);
    const classes = examData?.classes || [];
    const facName = getFacultyById(facultyId)?.name || facultyId;

    for (const cls of classes) {
      if (!doesHolidayCoverExamClass(holiday, cls, facultyId)) continue;
      for (const paper of cls.papers || []) {
        const paperDate = String(paper?.date || "").trim();
        if (!isValidIsoDate(paperDate)) continue;
        if (paperDate >= holiday.startDate && paperDate <= holiday.endDate) {
          overlaps.push({
            date: paperDate,
            start: paper.start || "",
            end: paper.end || "",
            code: paper.code || "",
            title: paper.title || "",
            facultyId,
            facultyName: facName,
            program: cls.program || "",
            semester: cls.semester || "",
            section: cls.section || ""
          });
        }
      }
    }
  }

  overlaps.sort((a, b) => {
    if (a.date !== b.date) return a.date.localeCompare(b.date);
    if (a.start !== b.start) return a.start.localeCompare(b.start);
    return `${a.program} ${a.title}`.localeCompare(`${b.program} ${b.title}`);
  });

  return overlaps;
}

/**
 * Splits holidays into upcoming (endDate >= todayDateKey, earliest first) and
 * past (endDate < todayDateKey, most recent first).
 */
export function splitUpcomingAndPastHolidays(holidays = [], todayDateKey = getKarachiTodayDateKey()) {
  const upcoming = [];
  const past = [];
  for (const h of holidays) {
    const end = String(h?.endDate || h?.startDate || "").trim();
    if (end >= todayDateKey) {
      upcoming.push(h);
    } else {
      past.push(h);
    }
  }
  upcoming.sort((a, b) => {
    if (a.startDate !== b.startDate) return a.startDate.localeCompare(b.startDate);
    return (a.title || "").localeCompare(b.title || "");
  });
  past.sort((a, b) => {
    if (a.endDate !== b.endDate) return b.endDate.localeCompare(a.endDate);
    return b.startDate.localeCompare(a.startDate);
  });
  return { upcoming, past };
}

/**
 * Collects all available programs for a given faculty (and optional department)
 * combining the default catalog with any live published timetable/exam classes.
 */
export function collectProgramsForFaculty(
  facultyId,
  department = "",
  timetableDocs = {},
  examDocs = {},
  legacyTimetableDoc = null,
  legacyExamDoc = null
) {
  const seen = new Map(); // compactKey -> { code, label, department }
  const fac = getFacultyById(facultyId);
  if (!fac) return [];

  const targetDeptNorm = department ? normalizeDepartmentKey(facultyId, department).toLowerCase() : "";

  const addEntry = (code, label, dept) => {
    const cleanCode = String(code || "").trim();
    if (!cleanCode) return;
    const normDept = normalizeDepartmentKey(facultyId, dept);
    if (targetDeptNorm && normDept && normDept.toLowerCase() !== targetDeptNorm) return;
    const key = normalizeCompactKey(cleanCode);
    if (!key) return;
    if (!seen.has(key)) {
      seen.set(key, {
        code: cleanCode,
        label: label && label !== cleanCode ? `${cleanCode} (${label})` : cleanCode,
        department: normDept
      });
    }
  };

  for (const item of DEFAULT_PROGRAMS_BY_FACULTY[facultyId] || []) {
    addEntry(item.code, item.name, item.department);
  }

  const ttDoc = timetableDocs[facultyId] || (facultyId === "computing" ? legacyTimetableDoc : null);
  const ttClasses = ttDoc?.timetableData?.classes || ttDoc?.classes || [];
  for (const cls of ttClasses) {
    addEntry(cls.programCode || cls.program, cls.program || cls.programCode, cls.department);
  }

  const exDoc = examDocs[facultyId] || (facultyId === "computing" ? legacyExamDoc : null);
  const exClasses = exDoc?.examData?.classes || exDoc?.classes || [];
  for (const cls of exClasses) {
    addEntry(cls.program, cls.program, cls.department);
  }

  return Array.from(seen.values()).sort((a, b) => a.code.localeCompare(b.code));
}

export function makeHolidayDocId(title, startDate) {
  const slug = String(title || "holiday")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 32);
  const datePart = String(startDate || "").replace(/[^0-9]/g, "");
  const rand = Math.random().toString(36).slice(2, 7);
  return `hol_${datePart}_${slug || "day"}_${rand}`;
}
