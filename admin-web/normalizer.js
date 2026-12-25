// Single shared normalization & validation module for Ordin Admin.
// Used by every upload, preview, inline edit, and publish path for both Timetable and Exams
// across all 5 faculties. Never silently drops or invents data.

import {
  TIMETABLE_COLUMNS,
  EXAM_COLUMNS,
  TIMETABLE_SHEET_NAME,
  EXAM_SHEET_NAME,
  VALID_DAYS,
  VALID_TYPES,
  VALID_FREQUENCIES,
  normalizeFacultyName,
  matchDepartmentInFaculty
} from "./faculties.js";

// --- Base Text Cleaning ---

export function cleanText(val) {
  if (val === null || val === undefined) return "";
  return String(val)
    .replace(/\u00A0/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

export function normKeyPart(val) {
  return cleanText(val).toLowerCase();
}

export function ordinal(n) {
  const num = parseInt(n, 10);
  if (Number.isNaN(num)) return String(n);
  const mod100 = num % 100;
  if (mod100 >= 11 && mod100 <= 13) return `${num}th`;
  switch (num % 10) {
    case 1: return `${num}st`;
    case 2: return `${num}nd`;
    case 3: return `${num}rd`;
    default: return `${num}th`;
  }
}

// --- Column Heading Matching (case-, spacing-, punctuation-, and order-insensitive) ---

function canonicalHeaderKey(raw) {
  return cleanText(raw)
    .toLowerCase()
    .replace(/[\s_-]+/g, "");
}

export function validateHeaders(rawHeaderRow, kind) {
  const expected = kind === "exams" ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  const sheetLabel = kind === "exams" ? EXAM_SHEET_NAME : TIMETABLE_SHEET_NAME;
  const actual = (Array.isArray(rawHeaderRow) ? rawHeaderRow : []).map((h) => cleanText(h));

  // Trim trailing completely blank header cells
  while (actual.length > 0 && actual[actual.length - 1] === "") {
    actual.pop();
  }

  if (actual.length === 0) {
    return {
      ok: false,
      errors: [
        `The file has no header row. Expected sheet "${sheetLabel}" with columns: ${expected.join(", ")}.`
      ],
      columnMap: null,
      wrongColumns: [],
      missingColumns: expected,
      duplicateColumns: []
    };
  }

  const expectedByKey = new Map(expected.map((col) => [canonicalHeaderKey(col), col]));
  const seen = new Set();
  const wrongColumns = [];
  const duplicateColumns = [];
  const columnMap = {};

  actual.forEach((col, idx) => {
    if (!col) {
      wrongColumns.push(`(blank column ${idx + 1})`);
      return;
    }
    const key = canonicalHeaderKey(col);
    if (!expectedByKey.has(key)) {
      wrongColumns.push(col);
      return;
    }
    const canonical = expectedByKey.get(key);
    if (seen.has(canonical)) {
      duplicateColumns.push(col);
      return;
    }
    seen.add(canonical);
    columnMap[canonical] = idx;
  });

  const missingColumns = expected.filter((col) => !seen.has(col));
  const errors = [];

  if (wrongColumns.length > 0) {
    errors.push(
      `Wrong column header${wrongColumns.length > 1 ? "s" : ""}: ${wrongColumns.map((c) => `"${c}"`).join(", ")}. Expected columns for "${sheetLabel}": ${expected.join(", ")}.`
    );
  }
  if (duplicateColumns.length > 0) {
    errors.push(
      `Duplicate column header${duplicateColumns.length > 1 ? "s" : ""}: ${duplicateColumns.map((c) => `"${c}"`).join(", ")}.`
    );
  }
  if (missingColumns.length > 0) {
    errors.push(
      `Missing required column${missingColumns.length > 1 ? "s" : ""}: ${missingColumns.map((c) => `"${c}"`).join(", ")}.`
    );
  }

  return {
    ok: errors.length === 0,
    errors,
    columnMap: errors.length === 0 ? columnMap : null,
    wrongColumns,
    missingColumns,
    duplicateColumns
  };
}

// --- Semester Normalization (1..12, ordinals, "1st Semester", "Semester 1", Roman I..XII) ---

const ROMAN_TO_INT = {
  I: 1,
  II: 2,
  III: 3,
  IV: 4,
  V: 5,
  VI: 6,
  VII: 7,
  VIII: 8,
  IX: 9,
  X: 10,
  XI: 11,
  XII: 12
};

export function normalizeSemester(raw) {
  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: null,
      reason: "missing value",
      example: "1, 1st, Semester 1, or I"
    };
  }

  // Strip optional leading/trailing "Semester" / "Sem" / "Sem."
  let core = s
    .replace(/^(?:semester|sem\.?)\s*[-:]?\s*/i, "")
    .replace(/\s*[-:]?\s*(?:semester|sem\.?)$/i, "")
    .trim();

  // Excel numeric cell like "1.0" -> "1"
  if (/^\d+\.0+$/.test(core)) {
    core = core.replace(/\.0+$/, "");
  }

  // Numeric with optional ordinal suffix: 1, 01, 1st, 2nd, 3rd, 4th .. 12th
  const numMatch = core.match(/^0*(\d+)(st|nd|rd|th)?$/i);
  if (numMatch) {
    const n = parseInt(numMatch[1], 10);
    const suffix = numMatch[2] ? numMatch[2].toLowerCase() : null;
    if (n >= 1 && n <= 12) {
      if (suffix) {
        const expectedSuffix = ordinal(n).slice(String(n).length).toLowerCase();
        if (suffix !== expectedSuffix) {
          return {
            ok: false,
            missing: false,
            raw: s,
            value: null,
            reason: "invalid value",
            example: "1, 1st, Semester 1, or I (1 to 12)"
          };
        }
      }
      return { ok: true, raw: s, value: n, text: String(n) };
    }
    return {
      ok: false,
      missing: false,
      raw: s,
      value: null,
      reason: "must be from 1 to 12",
      example: "1, 1st, Semester 1, or I"
    };
  }

  // Roman numerals I to XII
  const romanKey = core.toUpperCase();
  if (Object.prototype.hasOwnProperty.call(ROMAN_TO_INT, romanKey)) {
    const n = ROMAN_TO_INT[romanKey];
    return { ok: true, raw: s, value: n, text: String(n) };
  }

  return {
    ok: false,
    missing: false,
    raw: s,
    value: null,
    reason: "invalid value",
    example: "1, 1st, Semester 1, or I (1 to 12)"
  };
}

// --- Section / Shift Normalization (keeps SS1 and SS2 separate from SS) ---

export function normalizeSection(raw) {
  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: "",
      shift: "regular",
      reason: "missing value",
      example: "R, Regular, First Time, SS, SS1, SS2, or Second Time"
    };
  }

  const upper = s.toUpperCase();
  const normalizedSpaces = upper.replace(/[.\-_]+/g, " ").replace(/\s+/g, " ").trim();
  const compact = upper.replace(/[\s.\-_]+/g, "");

  // Regular aliases -> R
  if (
    compact === "R" ||
    compact === "REG" ||
    compact === "REGULAR" ||
    compact === "FIRSTTIME" ||
    compact === "1STTIME" ||
    compact === "FIRSTSHIFT" ||
    compact === "1STSHIFT" ||
    compact === "FIRST" ||
    compact === "MORNING"
  ) {
    return { ok: true, raw: s, value: "R", shift: "regular" };
  }

  // Numbered Self-Support sections: SS1, SS2, SS3... (NEVER merged into SS!)
  const ssNumMatch =
    compact.match(/^(?:SS|S|SELFSUPPORT|SELFSUPPORTING|SECONDTIME|2NDTIME|SECONDSHIFT|2NDSHIFT|EVENING|AFTERNOON)([1-9]\d*)$/) ||
    normalizedSpaces.match(/^(?:SS|SELF SUPPORT|SELF SUPPORTING|SECOND TIME|2ND TIME|SECOND SHIFT|2ND SHIFT|EVENING|AFTERNOON)\s+([1-9]\d*)$/);
  if (ssNumMatch) {
    const num = ssNumMatch[1];
    return { ok: true, raw: s, value: `SS${num}`, shift: "second" };
  }

  // Generic Self-Support aliases -> SS
  if (
    compact === "SS" ||
    compact === "SELFSUPPORT" ||
    compact === "SELFSUPPORTING" ||
    compact === "SECONDTIME" ||
    compact === "2NDTIME" ||
    compact === "SECONDSHIFT" ||
    compact === "2NDSHIFT" ||
    compact === "SECOND" ||
    compact === "EVENING" ||
    compact === "AFTERNOON"
  ) {
    return { ok: true, raw: s, value: "SS", shift: "second" };
  }

  // Numbered Regular sections: R1, R2, Regular 1, First Time 1
  const regNumMatch =
    compact.match(/^(?:R|REG|REGULAR|FIRSTTIME|1STTIME|MORNING)([1-9]\d*)$/) ||
    normalizedSpaces.match(/^(?:R|REG|REGULAR|FIRST TIME|1ST TIME|MORNING)\s+([1-9]\d*)$/);
  if (regNumMatch) {
    return { ok: true, raw: s, value: `R${regNumMatch[1]}`, shift: "regular" };
  }

  // Explicit single-letter or "Section A" / "Sec B" sections (e.g., A, B, C, D, M1)
  const letterSecMatch =
    normalizedSpaces.match(/^(?:SECTION|SEC)\s+([A-Z][0-9]?)$/) ||
    upper.match(/^([A-Z][0-9]?)$/);
  if (letterSecMatch) {
    const code = letterSecMatch[1];
    return { ok: true, raw: s, value: code, shift: "regular" };
  }

  return {
    ok: false,
    missing: false,
    raw: s,
    value: "",
    shift: "regular",
    reason: "invalid value",
    example: "R, Regular, First Time, SS, SS1, SS2, or Second Time"
  };
}

export function deriveShift(section) {
  const res = normalizeSection(section);
  if (res.ok) return res.shift;
  const upper = cleanText(section).toUpperCase();
  if (upper.startsWith("SS") || upper.startsWith("S1") || upper.startsWith("S2") || upper === "SECOND" || upper === "EVENING") {
    return "second";
  }
  return "regular";
}

// --- Date Normalization (Excel date serial, Date obj, YYYY-MM-DD, DD/MM/YYYY, DD-MM-YYYY, 28 Dec 2026) ---

const MONTH_MAP = {
  jan: 1, january: 1,
  feb: 2, february: 2,
  mar: 3, march: 3,
  apr: 4, april: 4,
  may: 5,
  jun: 6, june: 6,
  jul: 7, july: 7,
  aug: 8, august: 8,
  sep: 9, sept: 9, september: 9,
  oct: 10, october: 10,
  nov: 11, november: 11,
  dec: 12, december: 12
};

function buildIsoDate(y, m, d) {
  if (!Number.isInteger(y) || !Number.isInteger(m) || !Number.isInteger(d)) return null;
  if (y < 1900 || y > 2100 || m < 1 || m > 12 || d < 1 || d > 31) return null;
  const dt = new Date(Date.UTC(y, m - 1, d));
  if (dt.getUTCFullYear() !== y || dt.getUTCMonth() !== m - 1 || dt.getUTCDate() !== d) {
    return null;
  }
  return `${String(y).padStart(4, "0")}-${String(m).padStart(2, "0")}-${String(d).padStart(2, "0")}`;
}

export function excelSerialToDate(val) {
  const num = typeof val === "number" ? val : Number(cleanText(val));
  if (!Number.isFinite(num) || num < 20000 || num > 100000) return null;
  const wholeDays = Math.floor(num);
  // Excel epoch is 1899-12-30 UTC (accounts for Excel's 1900 leap year bug)
  const ms = Date.UTC(1899, 11, 30) + wholeDays * 86400000;
  const dt = new Date(ms);
  return buildIsoDate(dt.getUTCFullYear(), dt.getUTCMonth() + 1, dt.getUTCDate());
}

export function isValidDate(str) {
  if (typeof str !== "string") return false;
  const m = str.trim().match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!m) return false;
  return buildIsoDate(Number(m[1]), Number(m[2]), Number(m[3])) !== null;
}

export function normalizeDate(raw) {
  if (raw instanceof Date && !Number.isNaN(raw.getTime())) {
    const iso = buildIsoDate(raw.getUTCFullYear(), raw.getUTCMonth() + 1, raw.getUTCDate());
    if (iso) return { ok: true, raw: iso, value: iso };
  }

  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: "",
      reason: "missing value",
      example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
    };
  }

  // 1. Excel serial number (e.g. 46384 or 46384.375)
  if (/^\d+(?:\.\d+)?$/.test(s)) {
    const fromExcel = excelSerialToDate(s);
    if (fromExcel) return { ok: true, raw: s, value: fromExcel };
    return {
      ok: false,
      missing: false,
      raw: s,
      value: "",
      reason: "invalid date",
      example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
    };
  }

  // 2. ISO date: YYYY-MM-DD (or YYYY/MM/DD or ISO datetime YYYY-MM-DDTHH:MM...)
  const isoMatch = s.match(/^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[T\s].*)?$/);
  if (isoMatch) {
    const iso = buildIsoDate(Number(isoMatch[1]), Number(isoMatch[2]), Number(isoMatch[3]));
    if (iso) return { ok: true, raw: s, value: iso };
    return {
      ok: false,
      missing: false,
      raw: s,
      value: "",
      reason: "invalid calendar date",
      example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
    };
  }

  // 3. Day-first slash, dash, or dot date: DD/MM/YYYY, DD-MM-YYYY, DD.MM.YYYY (always day/month/year!)
  const dmyMatch = s.match(/^(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{4})$/);
  if (dmyMatch) {
    const day = Number(dmyMatch[1]);
    const month = Number(dmyMatch[2]);
    const year = Number(dmyMatch[3]);
    const iso = buildIsoDate(year, month, day);
    if (iso) return { ok: true, raw: s, value: iso };
    return {
      ok: false,
      missing: false,
      raw: s,
      value: "",
      reason: "invalid calendar date (use day/month/year)",
      example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
    };
  }

  // 4. Named month day-first: 28 Dec 2026, 28-Dec-2026, 28th December, 2026
  const dMonY = s.match(/^(\d{1,2})(?:st|nd|rd|th)?[\s\-/]+([A-Za-z]+),?[\s\-/]+(\d{4})$/);
  if (dMonY) {
    const month = MONTH_MAP[dMonY[2].toLowerCase()];
    if (month) {
      const iso = buildIsoDate(Number(dMonY[3]), month, Number(dMonY[1]));
      if (iso) return { ok: true, raw: s, value: iso };
    }
    return {
      ok: false,
      missing: false,
      raw: s,
      value: "",
      reason: "invalid calendar date",
      example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
    };
  }

  // 5. Named month month-first: Dec 28, 2026 or December 28 2026
  const monDY = s.match(/^([A-Za-z]+)[\s\-/]+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})$/);
  if (monDY) {
    const month = MONTH_MAP[monDY[1].toLowerCase()];
    if (month) {
      const iso = buildIsoDate(Number(monDY[3]), month, Number(monDY[2]));
      if (iso) return { ok: true, raw: s, value: iso };
    }
    return {
      ok: false,
      missing: false,
      raw: s,
      value: "",
      reason: "invalid calendar date",
      example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
    };
  }

  return {
    ok: false,
    missing: false,
    raw: s,
    value: "",
    reason: "invalid date",
    example: "2026-12-28, 28/12/2026, 28-12-2026, or 28 Dec 2026"
  };
}

// --- Time Normalization (Excel time fraction, 09:00, 9:00, 13:30, 1:30 PM, 1.30 pm; rejects ambiguous AM/PM!) ---

const TIME_24_RE = /^([01]\d|2[0-3]):([0-5]\d)$/;

export function isValidTime(str) {
  return typeof str === "string" && TIME_24_RE.test(str.trim());
}

export function timeToMinutes(str) {
  if (!isValidTime(str)) return -1;
  const [h, m] = str.trim().split(":").map(Number);
  return h * 60 + m;
}

export function excelFractionToTime(val) {
  const str = cleanText(val);
  if (!str) return null;
  // Must be a pure decimal/numeric value: either 0 <= x < 1 (Excel time cell),
  // or an Excel datetime serial >= 20000 with a fractional part.
  // Plain integers like "9" or "13" are NOT valid Excel time cells.
  if (!/^\d*\.\d+$/.test(str) && str !== "0") return null;
  const num = Number(str);
  if (!Number.isFinite(num) || num < 0) return null;
  if (num >= 1 && num < 20000) return null;
  const frac = num >= 1 ? num - Math.floor(num) : num;
  if (frac < 0 || frac >= 1) return null;
  const totalMinutes = Math.round(frac * 1440) % 1440;
  const h = String(Math.floor(totalMinutes / 60)).padStart(2, "0");
  const m = String(totalMinutes % 60).padStart(2, "0");
  return `${h}:${m}`;
}

export function normalizeTime(raw) {
  if (raw instanceof Date && !Number.isNaN(raw.getTime())) {
    const h = String(raw.getUTCHours()).padStart(2, "0");
    const m = String(raw.getUTCMinutes()).padStart(2, "0");
    return { ok: true, raw: `${h}:${m}`, value: `${h}:${m}` };
  }

  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: "",
      reason: "missing value",
      example: "09:00, 13:30, or 1:30 PM"
    };
  }

  // 1. Excel time fraction cell (e.g. 0.375 -> 09:00, 0.5625 -> 13:30)
  // Note: distinguish "1.30" (human typed 1.30 without AM/PM) from Excel numeric fraction (< 1 or serial >= 20000).
  const fromExcel = excelFractionToTime(s);
  if (fromExcel) {
    return { ok: true, raw: s, value: fromExcel };
  }

  // 2. Explicit 12-hour time with AM/PM: "1:30 PM", "1.30 pm", "09:00 AM", "1:30p.m.", "9 AM"
  const ampmMatch = s.match(/^(\d{1,2})(?:[:.](\d{2})(?::\d{2})?)?\s*(a\.?m\.?|p\.?m\.?)$/i);
  if (ampmMatch) {
    const h12 = parseInt(ampmMatch[1], 10);
    const min = ampmMatch[2] !== undefined ? parseInt(ampmMatch[2], 10) : 0;
    const meridiem = ampmMatch[3].replace(/\./g, "").toLowerCase();
    if (h12 < 1 || h12 > 12 || min < 0 || min > 59) {
      return {
        ok: false,
        missing: false,
        raw: s,
        value: "",
        reason: "invalid time",
        example: "09:00, 13:30, or 1:30 PM"
      };
    }
    let h24 = h12;
    if (meridiem === "am") {
      h24 = h12 === 12 ? 0 : h12;
    } else {
      h24 = h12 === 12 ? 12 : h12 + 12;
    }
    return {
      ok: true,
      raw: s,
      value: `${String(h24).padStart(2, "0")}:${String(min).padStart(2, "0")}`
    };
  }

  // 3. Time without AM/PM: "09:00", "9:00", "13:30", "13:30:00", "9.00", "1:30"
  const plainMatch = s.match(/^(\d{1,2})[:.](\d{2})(?::(\d{2}))?$/);
  if (plainMatch) {
    const hour = parseInt(plainMatch[1], 10);
    const min = parseInt(plainMatch[2], 10);
    const sec = plainMatch[3] !== undefined ? parseInt(plainMatch[3], 10) : 0;
    if (hour < 0 || hour > 23 || min < 0 || min > 59 || sec < 0 || sec > 59) {
      return {
        ok: false,
        missing: false,
        raw: s,
        value: "",
        reason: "invalid time",
        example: "09:00, 13:30, or 1:30 PM"
      };
    }

    // Hours 1..7 without AM/PM (e.g. "1:30", "01:30", "1.30", "2:00", "5:30", "7:00")
    // could mean AM (24-hour) or PM (12-hour afternoon/evening). Never guess!
    if (hour >= 1 && hour <= 7) {
      return {
        ok: false,
        missing: false,
        ambiguous: true,
        raw: s,
        value: "",
        reason: "ambiguous time (no AM/PM; could be AM or PM)",
        example: `${hour}:${String(min).padStart(2, "0")} PM or ${String(hour + 12).padStart(2, "0")}:${String(min).padStart(2, "0")}`
      };
    }

    // Hours 00 (midnight), 8..12 (morning/noon like 09:00, 9:00, 12:00), and 13..23 (24-hour like 13:30)
    return {
      ok: true,
      raw: s,
      value: `${String(hour).padStart(2, "0")}:${String(min).padStart(2, "0")}`
    };
  }

  return {
    ok: false,
    missing: false,
    raw: s,
    value: "",
    reason: "invalid time",
    example: "09:00, 13:30, or 1:30 PM"
  };
}

// --- Program Normalization (BSAI, bsai, BS AI, BS-AI -> BSAI; BS_CHEMISTRY -> BS Chemistry) ---

const PROGRAM_ALIAS_MAP = {
  bsai: "BSAI",
  bsartificialintelligence: "BSAI",
  bscs: "BSCS",
  bscomputerscience: "BSCS",
  bsit: "BSIT",
  bsinformationtechnology: "BSIT",
  bsse: "BSSE",
  bssoftwareengineering: "BSSE",
  bba: "BBA",
  mba: "MBA",
  llb: "LLB",
  llm: "LLM",
  bed: "B.Ed",
  bsir: "BS IR",
  bsinternationalrelations: "BS IR",
  bsmediastudies: "BS Media Studies",
  bscommunicationmediastudies: "BS Media Studies",
  bscommunicationandmediastudies: "BS Media Studies"
};

const UPPER_PROGRAM_TOKENS = new Set([
  "BS", "MS", "BBA", "MBA", "BSCS", "BSIT", "BSSE", "BSAI",
  "CS", "IT", "SE", "AI", "IR", "ADP", "LLB", "LLM", "BA", "MA"
]);

const MIXED_PROGRAM_TOKENS = {
  MSC: "MSc",
  BSC: "BSc",
  MPHIL: "MPhil",
  PHD: "PhD",
  MCOM: "MCom",
  BCOM: "BCom",
  BED: "B.Ed",
  MED: "M.Ed"
};

export function normalizeProgram(raw) {
  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: "",
      reason: "missing value",
      example: "BSCS, BSAI, or BS Chemistry"
    };
  }

  const compactKey = s.toLowerCase().replace(/[^a-z0-9]+/g, "");
  if (Object.prototype.hasOwnProperty.call(PROGRAM_ALIAS_MAP, compactKey)) {
    return { ok: true, raw: s, value: PROGRAM_ALIAS_MAP[compactKey] };
  }

  // Handle "BS-CS", "BS AI", "BS_AI" or other 2-letter prefix + short code cleanly
  // Preserve "B.Ed" / "M.Ed" dots, otherwise split on spaces / hyphens / underscores
  const tokens = s
    .replace(/[_-]+/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .split(" ")
    .filter(Boolean);

  if (tokens.length === 1) {
    const upper = tokens[0].toUpperCase();
    if (UPPER_PROGRAM_TOKENS.has(upper)) return { ok: true, raw: s, value: upper };
    if (MIXED_PROGRAM_TOKENS[upper.replace(/\./g, "")]) {
      return { ok: true, raw: s, value: MIXED_PROGRAM_TOKENS[upper.replace(/\./g, "")] };
    }
    if (tokens[0] === upper && tokens[0].length <= 6) {
      return { ok: true, raw: s, value: upper };
    }
  }

  const formatted = tokens
    .map((tok) => {
      const upper = tok.toUpperCase();
      const noDot = upper.replace(/\./g, "");
      if (UPPER_PROGRAM_TOKENS.has(upper)) return upper;
      if (MIXED_PROGRAM_TOKENS[noDot]) return MIXED_PROGRAM_TOKENS[noDot];
      if (upper === "AND" || upper === "OF" || upper === "IN") return tok.toLowerCase();
      // Preserve intentional mixed case (e.g., "BioChemistry") unless all-caps or all-lower
      if (tok !== tok.toUpperCase() && tok !== tok.toLowerCase()) return tok;
      return tok.toLowerCase().replace(/^[a-z]/, (c) => c.toUpperCase());
    })
    .join(" ");

  return { ok: true, raw: s, value: formatted };
}

export function deriveProgramCode(program) {
  const res = normalizeProgram(program);
  const clean = (res.ok ? res.value : cleanText(program)).toUpperCase();
  if (/^[A-Z]{2,8}$/.test(clean)) return clean;
  return clean.replace(/[^A-Z0-9]+/g, "_").replace(/^_+|_+$/g, "") || "PROG";
}

// --- Course Code & Room Normalization (COMP 5101 == COMP-5101, ignore extra spaces & case) ---

export function normalizeCourseCode(raw) {
  const s = cleanText(raw);
  if (!s) return "";
  const upper = s.toUpperCase();
  // Normalize "COMP 5101", "comp-5101", "COMP_5101", "COMP–5101", "COMP5101" -> "COMP-5101"
  const m = upper.match(/^([A-Z]{2,8})[\s\-–—_]*(\d{3,5}[A-Z]?)$/);
  if (m) {
    return `${m[1]}-${m[2]}`;
  }
  return upper.replace(/\s*[-–—]\s*/g, "-");
}

export function canonicalCourseCodeKey(raw) {
  return normalizeCourseCode(raw).replace(/[\s\-_]+/g, "").toLowerCase();
}

export function normalizeRoom(raw) {
  const s = cleanText(raw);
  if (!s) return "";
  // Normalize short alphanumeric room codes like "r16", "cl-2", "r 110" -> "R16", "CL-2", "R110"
  const shortCode = s.match(/^([A-Za-z]{1,3})\s*-\s*(\d+[A-Za-z]?)$/);
  if (shortCode) {
    return `${shortCode[1].toUpperCase()}-${shortCode[2].toUpperCase()}`;
  }
  const tightRoom = s.match(/^([Rr])\s*(\d{2,4}[A-Za-z]?)$/);
  if (tightRoom) {
    return `R${tightRoom[2].toUpperCase()}`;
  }
  return s;
}

export function canonicalRoomKey(raw) {
  return normalizeRoom(raw).toLowerCase().replace(/\s*[-–—]\s*/g, "-");
}

// --- Yes/No Boolean Field Normalization (Yes, No, Y, N, True, False, 1, 0) ---

export function normalizeYesNo(raw, { defaultWhenBlank = "No", columnName = "Starred" } = {}) {
  const s = cleanText(raw);
  if (!s) {
    return { ok: true, raw: "", value: defaultWhenBlank, bool: defaultWhenBlank === "Yes" };
  }
  const lower = s.toLowerCase();
  if (lower === "yes" || lower === "y" || lower === "true" || lower === "1" || lower === "*") {
    return { ok: true, raw: s, value: "Yes", bool: true };
  }
  if (lower === "no" || lower === "n" || lower === "false" || lower === "0") {
    return { ok: true, raw: s, value: "No", bool: false };
  }
  return {
    ok: false,
    missing: false,
    raw: s,
    value: defaultWhenBlank,
    bool: defaultWhenBlank === "Yes",
    column: columnName,
    reason: "invalid value",
    example: "Yes, No, Y, N, True, False, 1, or 0"
  };
}

// --- Day, Type, Frequency Normalization ---

const DAY_ALIAS_MAP = new Map([
  ["mon", "Monday"], ["monday", "Monday"],
  ["tue", "Tuesday"], ["tues", "Tuesday"], ["tuesday", "Tuesday"],
  ["wed", "Wednesday"], ["weds", "Wednesday"], ["wednesday", "Wednesday"],
  ["thu", "Thursday"], ["thur", "Thursday"], ["thurs", "Thursday"], ["thursday", "Thursday"],
  ["fri", "Friday"], ["friday", "Friday"],
  ["sat", "Saturday"], ["saturday", "Saturday"],
  ["sun", "Sunday"], ["sunday", "Sunday"]
]);

const VALID_TYPES_MAP = new Map(VALID_TYPES.map((t) => [t.toLowerCase(), t]));
const VALID_FREQ_MAP = new Map([
  ...VALID_FREQUENCIES.map((f) => [f.toLowerCase(), f]),
  ["alternate week", "Alternate"],
  ["biweekly", "Alternate"],
  ["bi-weekly", "Alternate"]
]);

export function normalizeDay(raw) {
  const s = cleanText(raw);
  if (!s) {
    return { ok: false, missing: true, raw: "", value: "", reason: "missing value", example: "Monday to Sunday" };
  }
  const matched = DAY_ALIAS_MAP.get(s.toLowerCase().replace(/\.$/, ""));
  if (matched) return { ok: true, raw: s, value: matched };
  return { ok: false, missing: false, raw: s, value: s, reason: "invalid day", example: "Monday, Tuesday, ... Sunday" };
}

export function normalizeType(raw) {
  const s = cleanText(raw);
  if (!s) return { ok: true, raw: "", value: "" };
  const matched = VALID_TYPES_MAP.get(s.toLowerCase());
  if (matched) return { ok: true, raw: s, value: matched };
  return {
    ok: false,
    missing: false,
    raw: s,
    value: s,
    reason: "invalid value",
    example: "Lecture, Lab, Tutorial, Practical, or blank"
  };
}

export function normalizeFrequency(raw) {
  const s = cleanText(raw);
  if (!s) return { ok: true, raw: "", value: "Weekly" };
  const matched = VALID_FREQ_MAP.get(s.toLowerCase());
  if (matched) return { ok: true, raw: s, value: matched };
  return {
    ok: false,
    missing: false,
    raw: s,
    value: s,
    reason: "invalid value",
    example: "Weekly, Alternate, or blank"
  };
}

// --- Faculty & Department Normalization ("All" is valid for both Timetable and Exams) ---

export function normalizeFacultyField(raw, expectedFaculty) {
  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: "",
      type: "missing_required",
      reason: "missing value",
      example: expectedFaculty.name
    };
  }
  const matched = normalizeFacultyName(s);
  if (!matched || matched.id !== expectedFaculty.id) {
    return {
      ok: false,
      missing: false,
      raw: s,
      value: s,
      type: "wrong_faculty",
      reason: `does not match this page (expected "${expectedFaculty.name}")`,
      example: expectedFaculty.name
    };
  }
  return { ok: true, raw: s, value: expectedFaculty.name };
}

export function normalizeDepartmentField(raw, expectedFaculty) {
  const s = cleanText(raw);
  if (!s) {
    return {
      ok: false,
      missing: true,
      raw: "",
      value: "",
      type: "missing_required",
      reason: "missing value",
      example: `${expectedFaculty.departments[0]} or All`
    };
  }
  if (s.toLowerCase() === "all") {
    return { ok: true, raw: s, value: "All" };
  }
  const matched = matchDepartmentInFaculty(expectedFaculty, s);
  if (!matched) {
    return {
      ok: false,
      missing: false,
      raw: s,
      value: s,
      type: "wrong_department",
      reason: `does not belong to ${expectedFaculty.name}`,
      example: `${expectedFaculty.departments.join(", ")}, or All`
    };
  }
  return { ok: true, raw: s, value: matched };
}

// --- Raw Spreadsheet Row Extraction (single path; skips completely empty rows, preserves true row numbers) ---

export function extractRawRowsFromSheet(rawRows, kind) {
  if (!Array.isArray(rawRows) || rawRows.length === 0) {
    return { ok: false, errors: ["The uploaded file is empty."], rows: [], skippedEmptyRows: 0 };
  }

  // Find first non-empty row as header row (handles leading blank rows gracefully)
  let headerRowIdx = -1;
  for (let i = 0; i < rawRows.length; i++) {
    const r = rawRows[i];
    if (Array.isArray(r) && r.some((c) => cleanText(c) !== "")) {
      headerRowIdx = i;
      break;
    }
  }
  if (headerRowIdx < 0) {
    return { ok: false, errors: ["The uploaded file is empty."], rows: [], skippedEmptyRows: 0 };
  }

  const headerCheck = validateHeaders(rawRows[headerRowIdx], kind);
  if (!headerCheck.ok) {
    return { ok: false, errors: headerCheck.errors, rows: [], skippedEmptyRows: 0, headerCheck };
  }

  const expected = kind === "exams" ? EXAM_COLUMNS : TIMETABLE_COLUMNS;
  const colMap = headerCheck.columnMap;
  const rows = [];
  let skippedEmptyRows = 0;

  for (let i = headerRowIdx + 1; i < rawRows.length; i++) {
    const raw = rawRows[i] || [];
    // Skip completely empty rows
    const anyNonEmpty = Array.isArray(raw) && raw.some((c) => cleanText(c) !== "");
    if (!anyNonEmpty) {
      skippedEmptyRows++;
      continue;
    }
    const obj = { _rowNumber: i + 1 };
    for (const col of expected) {
      obj[col] = cleanText(raw[colMap[col]] ?? "");
    }
    rows.push(obj);
  }

  if (rows.length === 0) {
    return {
      ok: false,
      errors: ["The file has valid headers, but contains 0 data rows."],
      rows: [],
      skippedEmptyRows,
      headerCheck
    };
  }

  return { ok: true, errors: [], rows, skippedEmptyRows, headerCheck };
}

// --- Error Formatting & Grouping (e.g. "Semester: invalid value 'abc' in rows 2 to 81") ---

export function formatRowRanges(rowNumbers) {
  const uniqueSorted = [...new Set(rowNumbers.filter((n) => Number.isFinite(n) && n > 0))].sort(
    (a, b) => a - b
  );
  if (uniqueSorted.length === 0) return "";
  if (uniqueSorted.length === 1) return `row ${uniqueSorted[0]}`;

  const ranges = [];
  let start = uniqueSorted[0];
  let prev = uniqueSorted[0];
  for (let i = 1; i < uniqueSorted.length; i++) {
    const curr = uniqueSorted[i];
    if (curr === prev + 1) {
      prev = curr;
    } else {
      ranges.push(start === prev ? `${start}` : `${start} to ${prev}`);
      start = curr;
      prev = curr;
    }
  }
  ranges.push(start === prev ? `${start}` : `${start} to ${prev}`);
  return `rows ${ranges.join(", ")}`;
}

export function formatSingleRowError({ rowNumber, column, value, reason, example }) {
  const valPart = value ? ` '${value}'` : "";
  const exPart = example ? ` (example: ${example})` : "";
  return `Row ${rowNumber}, ${column}: ${reason}${valPart}${exPart}`;
}

export function groupValidationErrors(errors) {
  const groups = new Map();
  for (const err of errors) {
    const column = err.column || "Row";
    const value = err.value ?? "";
    const reason = err.reason || err.message;
    const example = err.example || "";
    const key = [column, err.type || "validation", reason, value, example].join("||");
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        column,
        type: err.type || "validation",
        value,
        reason,
        example,
        rowNumbers: [],
        count: 0
      });
    }
    const g = groups.get(key);
    if (err.rowNumber > 0) g.rowNumbers.push(err.rowNumber);
    g.count++;
  }

  return Array.from(groups.values()).map((g) => {
    const rangeText = formatRowRanges(g.rowNumbers);
    const valPart = g.value ? ` '${g.value}'` : "";
    const inPart = rangeText ? ` in ${rangeText}` : "";
    const exPart = g.example ? ` (example: ${g.example})` : "";
    const message = `${g.column}: ${g.reason}${valPart}${inPart}${exPart}`;
    return {
      ...g,
      message
    };
  });
}

// --- Normalize + Validate One Row (shared across Timetable & Exams, Upload & Inline Edit) ---

export function normalizeAndValidateRow(raw, rowIndex, faculty, kind) {
  const isExam = kind === "exams";
  const rowNum = raw._rowNumber || rowIndex + 2;
  const errors = [];
  const warnings = [];

  const pushErr = (column, type, value, reason, example) => {
    errors.push({
      rowIndex,
      rowNumber: rowNum,
      column,
      type,
      value: value || "",
      reason,
      example: example || "",
      message: formatSingleRowError({ rowNumber: rowNum, column, value, reason, example })
    });
  };
  const pushWarn = (type, message) => {
    warnings.push({ rowIndex, rowNumber: rowNum, type, message });
  };

  // 1. Faculty
  const facRes = normalizeFacultyField(raw.Faculty, faculty);
  if (!facRes.ok) {
    pushErr("Faculty", facRes.type, facRes.raw, facRes.reason, facRes.example);
  }

  // 2. Department ("All" is valid for both Timetable and Exams)
  const deptRes = normalizeDepartmentField(raw.Department, faculty);
  if (!deptRes.ok) {
    pushErr("Department", deptRes.type, deptRes.raw, deptRes.reason, deptRes.example);
  }

  // 3. Program
  const progRes = normalizeProgram(raw.Program);
  if (!progRes.ok) {
    pushErr("Program", "missing_required", progRes.raw, progRes.reason, progRes.example);
  }

  // 4. Semester
  const semRes = normalizeSemester(raw.Semester);
  if (!semRes.ok) {
    pushErr(
      "Semester",
      semRes.missing ? "missing_required" : "bad_semester",
      semRes.raw,
      semRes.reason,
      semRes.example
    );
  }

  // 5. Section / Shift
  const secRes = normalizeSection(raw.Section);
  if (!secRes.ok) {
    pushErr(
      "Section",
      secRes.missing ? "missing_required" : "bad_section",
      secRes.raw,
      secRes.reason,
      secRes.example
    );
  }

  // 6. Course Title
  const titleVal = cleanText(raw["Course Title"]);
  if (!titleVal) {
    pushErr("Course Title", "missing_required", "", "missing value", "Programming Fundamentals");
  }

  // 7. Start & End Times
  const startRes = normalizeTime(raw.Start);
  if (!startRes.ok) {
    pushErr(
      "Start",
      startRes.missing ? "missing_required" : startRes.ambiguous ? "ambiguous_time" : "bad_time",
      startRes.raw,
      startRes.reason,
      startRes.example
    );
  }
  const endRes = normalizeTime(raw.End);
  if (!endRes.ok) {
    pushErr(
      "End",
      endRes.missing ? "missing_required" : endRes.ambiguous ? "ambiguous_time" : "bad_time",
      endRes.raw,
      endRes.reason,
      endRes.example
    );
  }
  if (startRes.ok && endRes.ok && timeToMinutes(endRes.value) <= timeToMinutes(startRes.value)) {
    pushErr(
      "End",
      "bad_time_range",
      `${startRes.value} to ${endRes.value}`,
      "End time must be after Start time",
      "Start 09:00, End 11:00"
    );
  }

  // 8. Course Code, Teacher, Room, Note (optional; missing teacher/code/room are warnings, Note is silent)
  const codeVal = normalizeCourseCode(raw["Course Code"]);
  const teacherVal = cleanText(raw.Teacher);
  const roomVal = normalizeRoom(raw.Room);
  const noteVal = cleanText(raw.Note);

  const labelPreview = `${progRes.ok ? progRes.value : cleanText(raw.Program)} ${semRes.ok ? semRes.text : cleanText(raw.Semester)} ${secRes.ok ? secRes.value : cleanText(raw.Section)}`.trim();
  if (!teacherVal) {
    pushWarn("missing_teacher", `Row ${rowNum}: Missing Teacher (${labelPreview || "row " + rowNum}).`);
  }
  if (!codeVal) {
    pushWarn("missing_code", `Row ${rowNum}: Missing Course Code (${titleVal || "row " + rowNum}).`);
  }
  if (!roomVal) {
    pushWarn("missing_room", `Row ${rowNum}: Missing Room (${titleVal || "row " + rowNum}).`);
  }

  let normalizedRow;
  if (isExam) {
    const dateRes = normalizeDate(raw.Date);
    if (!dateRes.ok) {
      pushErr(
        "Date",
        dateRes.missing ? "missing_required" : "bad_date",
        dateRes.raw,
        dateRes.reason,
        dateRes.example
      );
    }

    const starredRes = normalizeYesNo(raw.Starred, { defaultWhenBlank: "No", columnName: "Starred" });
    if (!starredRes.ok) {
      pushErr("Starred", "bad_starred", starredRes.raw, starredRes.reason, starredRes.example);
    }

    normalizedRow = {
      _rowIndex: rowIndex,
      _rowNumber: rowNum,
      Faculty: facRes.ok ? facRes.value : cleanText(raw.Faculty),
      Department: deptRes.ok ? deptRes.value : cleanText(raw.Department),
      Program: progRes.ok ? progRes.value : cleanText(raw.Program),
      Semester: semRes.ok ? semRes.text : cleanText(raw.Semester),
      Section: secRes.ok ? secRes.value : cleanText(raw.Section),
      Date: dateRes.ok ? dateRes.value : cleanText(raw.Date),
      Start: startRes.ok ? startRes.value : cleanText(raw.Start),
      End: endRes.ok ? endRes.value : cleanText(raw.End),
      "Course Code": codeVal,
      "Course Title": titleVal,
      Teacher: teacherVal,
      Room: roomVal,
      Starred: starredRes.value,
      Note: noteVal
    };
  } else {
    const dayRes = normalizeDay(raw.Day);
    if (!dayRes.ok) {
      pushErr(
        "Day",
        dayRes.missing ? "missing_required" : "bad_day",
        dayRes.raw,
        dayRes.reason,
        dayRes.example
      );
    }

    const typeRes = normalizeType(raw.Type);
    if (!typeRes.ok) {
      pushErr("Type", "bad_type", typeRes.raw, typeRes.reason, typeRes.example);
    }

    const freqRes = normalizeFrequency(raw.Frequency);
    if (!freqRes.ok) {
      pushErr("Frequency", "bad_frequency", freqRes.raw, freqRes.reason, freqRes.example);
    }

    normalizedRow = {
      _rowIndex: rowIndex,
      _rowNumber: rowNum,
      Faculty: facRes.ok ? facRes.value : cleanText(raw.Faculty),
      Department: deptRes.ok ? deptRes.value : cleanText(raw.Department),
      Program: progRes.ok ? progRes.value : cleanText(raw.Program),
      Semester: semRes.ok ? semRes.text : cleanText(raw.Semester),
      Section: secRes.ok ? secRes.value : cleanText(raw.Section),
      Day: dayRes.ok ? dayRes.value : cleanText(raw.Day),
      Start: startRes.ok ? startRes.value : cleanText(raw.Start),
      End: endRes.ok ? endRes.value : cleanText(raw.End),
      "Course Code": codeVal,
      "Course Title": titleVal,
      Teacher: teacherVal,
      Room: roomVal,
      Type: typeRes.value,
      Frequency: freqRes.value,
      Note: noteVal
    };
  }

  return {
    row: normalizedRow,
    semNum: semRes.ok ? semRes.value : NaN,
    shift: secRes.ok ? secRes.shift : deriveShift(raw.Section),
    hasValidClassIdentity: deptRes.ok && progRes.ok && semRes.ok && secRes.ok,
    errors,
    warnings
  };
}
