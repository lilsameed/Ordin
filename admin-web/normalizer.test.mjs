import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import {
  cleanText,
  ordinal,
  normalizeSemester,
  normalizeSection,
  deriveShift,
  normalizeDate,
  normalizeTime,
  normalizeProgram,
  normalizeCourseCode,
  canonicalCourseCodeKey,
  normalizeRoom,
  canonicalRoomKey,
  normalizeYesNo,
  validateHeaders,
  extractRawRowsFromSheet,
  groupValidationErrors,
  formatRowRanges
} from "./normalizer.js";

import {
  FACULTIES,
  TIMETABLE_COLUMNS,
  EXAM_COLUMNS,
  TIMETABLE_SHEET_NAME,
  EXAM_SHEET_NAME,
  buildTimetablePrompt,
  buildExamPrompt
} from "./faculties.js";

import { buildXlsxBytes, readSpreadsheetInput } from "./spreadsheet.js";

import {
  extractRowsFromSheet,
  validateFacultyRows,
  buildFacultyTimetablePayload,
  buildFacultyExamPayload
} from "./faculty-engine.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const SEED_136_PATH = path.resolve(__dirname, "../public/assets/aistudio/exam_seed_b9fcb6b2.json");

test("1. Semester accepts numbers, zero-padded, ordinals, 'Semester N', 'Nth Semester', and Roman numerals I..XII", () => {
  const validCases = [
    [1, 1, "1st"],
    ["1", 1, "1st"],
    ["01", 1, "1st"],
    ["1st", 1, "1st"],
    ["  1ST  ", 1, "1st"],
    ["1st Semester", 1, "1st"],
    ["1st   sem", 1, "1st"],
    ["Semester 1", 1, "1st"],
    ["Sem 01", 1, "1st"],
    ["I", 1, "1st"],
    ["i", 1, "1st"],
    ["Semester I", 1, "1st"],
    ["2nd", 2, "2nd"],
    ["2nd Semester", 2, "2nd"],
    ["II", 2, "2nd"],
    ["3rd", 3, "3rd"],
    ["Semester 3", 3, "3rd"],
    ["III", 3, "3rd"],
    ["4th", 4, "4th"],
    ["IV", 4, "4th"],
    ["5th", 5, "5th"],
    ["V", 5, "5th"],
    ["6th", 6, "6th"],
    ["VI", 6, "6th"],
    ["7th", 7, "7th"],
    ["VII", 7, "7th"],
    ["8th", 8, "8th"],
    ["VIII", 8, "8th"],
    ["9th", 9, "9th"],
    ["IX", 9, "9th"],
    ["10th", 10, "10th"],
    ["X", 10, "10th"],
    ["11th", 11, "11th"],
    ["XI", 11, "11th"],
    ["12th", 12, "12th"],
    ["12th Semester", 12, "12th"],
    ["Semester XII", 12, "12th"],
    ["XII", 12, "12th"]
  ];

  for (const [input, expectedNum, expectedOrd] of validCases) {
    const res = normalizeSemester(input);
    assert.equal(res.ok, true, `Expected valid semester for ${JSON.stringify(input)}, got error: ${res.reason}`);
    assert.equal(res.value, expectedNum, `Numeric semester mismatch for ${JSON.stringify(input)}`);
    assert.equal(ordinal(res.value), expectedOrd, `Ordinal semester mismatch for ${JSON.stringify(input)}`);
  }

  const invalidCases = ["", "0", "13", "-1", "abc", "XIII", "1nd", "2st", "3th", "Semester 15"];
  for (const input of invalidCases) {
    const res = normalizeSemester(input);
    assert.equal(res.ok, false, `Expected invalid semester for ${JSON.stringify(input)}`);
    assert.ok(res.example, `Expected example hint for invalid semester ${JSON.stringify(input)}`);
  }
});

test("2. Section/Shift normalizes regular & self-support aliases while keeping SS1 and SS2 separate", () => {
  for (const reg of ["R", "r", "Regular", "  regular ", "First Time", "first   time", "1st Time", "1st   time", "Morning"]) {
    const res = normalizeSection(reg);
    assert.equal(res.ok, true, `Expected valid regular section for "${reg}"`);
    assert.equal(res.value, "R");
    assert.equal(res.shift, "regular");
    assert.equal(deriveShift(res.value), "regular");
  }

  for (const ss of ["SS", "ss", "Self Support", "self   support", "Self-Support", "Second Time", "2nd Time", "Evening"]) {
    const res = normalizeSection(ss);
    assert.equal(res.ok, true, `Expected valid self support section for "${ss}"`);
    assert.equal(res.value, "SS");
    assert.equal(res.shift, "second");
    assert.equal(deriveShift(res.value), "second");
  }

  // SS1 and SS2 MUST remain separate and NEVER merge into SS
  for (const s1 of ["SS1", "ss1", "SS 1", "SS-1", "Self Support 1"]) {
    const res = normalizeSection(s1);
    assert.equal(res.ok, true, `Expected valid SS1 for "${s1}"`);
    assert.equal(res.value, "SS1");
    assert.equal(res.shift, "second");
  }

  for (const s2 of ["SS2", "ss2", "SS 2", "SS-2", "Self Support 2"]) {
    const res = normalizeSection(s2);
    assert.equal(res.ok, true, `Expected valid SS2 for "${s2}"`);
    assert.equal(res.value, "SS2");
    assert.equal(res.shift, "second");
  }

  assert.notEqual(normalizeSection("SS1").value, normalizeSection("SS").value);
  assert.notEqual(normalizeSection("SS2").value, normalizeSection("SS").value);
  assert.notEqual(normalizeSection("SS1").value, normalizeSection("SS2").value);

  // Regular numbered sections and letter sections also preserved cleanly
  assert.equal(normalizeSection("R1").value, "R1");
  assert.equal(normalizeSection("R2").value, "R2");
  assert.equal(normalizeSection("A").value, "A");
  assert.equal(normalizeSection("Section B").value, "B");
});

test("3. Date accepts Excel serials, ISO, DD/MM/YYYY (always day/month/year), DD-MM-YYYY, and '28 Dec 2026'", () => {
  const validDates = [
    [46384, "2026-12-28"],          // Excel date serial for 2026-12-28
    ["46384", "2026-12-28"],        // Serial as string
    ["2026-12-28", "2026-12-28"],
    ["28/12/2026", "2026-12-28"],
    ["28-12-2026", "2026-12-28"],
    ["28 Dec 2026", "2026-12-28"],
    ["28  december  2026", "2026-12-28"],
    ["05/12/2026", "2026-12-05"],   // Slash date MUST be read as DD/MM/YYYY (5 Dec, not 12 May)
    ["5/1/2027", "2027-01-05"],
    ["5 Jan 2027", "2027-01-05"],
    ["01-01-2027", "2027-01-01"]
  ];

  for (const [input, expected] of validDates) {
    const res = normalizeDate(input);
    assert.equal(res.ok, true, `Expected valid date for ${JSON.stringify(input)}, got ${res.reason}`);
    assert.equal(res.value, expected, `Date mismatch for ${JSON.stringify(input)}`);
  }

  for (const bad of ["", "2026-02-31", "31/02/2026", "12/28/2026", "not-a-date", "2026-13-01"]) {
    const res = normalizeDate(bad);
    assert.equal(res.ok, false, `Expected invalid date for ${JSON.stringify(bad)}`);
    assert.ok(res.example);
  }
});

test("4. Time accepts Excel fractions, 24-hour, 12-hour with AM/PM (colon or dot), and rejects ambiguous times without AM/PM", () => {
  const validTimes = [
    [0.375, "09:00"],           // Excel time serial 9:00 AM
    [0.5625, "13:30"],          // Excel time serial 1:30 PM
    ["0.3541666667", "08:30"],  // Excel time serial 8:30 AM
    ["09:00", "09:00"],
    ["9:00", "09:00"],
    ["08:30", "08:30"],
    ["8:30", "08:30"],
    ["11:00", "11:00"],
    ["12:00", "12:00"],
    ["13:30", "13:30"],
    ["15:30", "15:30"],
    ["1:30 PM", "13:30"],
    ["1.30 pm", "13:30"],
    ["1:30pm", "13:30"],
    ["9:00 AM", "09:00"],
    ["9.00 am", "09:00"],
    ["12:30 PM", "12:30"],
    ["12:00 AM", "00:00"],
    ["09:00:00", "09:00"]
  ];

  for (const [input, expected] of validTimes) {
    const res = normalizeTime(input);
    assert.equal(res.ok, true, `Expected valid time for ${JSON.stringify(input)}, got ${res.reason}`);
    assert.equal(res.value, expected, `Time mismatch for ${JSON.stringify(input)}`);
  }

  // Ambiguous times without AM/PM (could be morning or afternoon) MUST error instead of guessing
  for (const ambig of ["1:30", "01:30", "1.30", "2:00", "3:15", "4:30", "5:00", "6:30", "7:00"]) {
    const res = normalizeTime(ambig);
    assert.equal(res.ok, false, `Ambiguous time "${ambig}" must be rejected`);
    assert.equal(res.ambiguous, true, `Ambiguous flag should be true for "${ambig}"`);
    assert.ok(res.reason.toLowerCase().includes("am/pm"));
    assert.ok(res.example);
  }

  // Clearly malformed times
  for (const bad of ["", "25:00", "13:60", "abc", "13:00 PM"]) {
    const res = normalizeTime(bad);
    assert.equal(res.ok, false, `Invalid time "${bad}" must be rejected`);
  }
});

test("5. Program, Room, Course Code, and Yes/No normalize consistently", () => {
  // BSAI, bsai, BS AI, BS-AI -> same program "BSAI"
  for (const p of ["BSAI", "bsai", "BS AI", "BS  AI", "BS-AI", "bs-ai"]) {
    const res = normalizeProgram(p);
    assert.equal(res.ok, true);
    assert.equal(res.value, "BSAI", `Program "${p}" must normalize to BSAI`);
  }
  assert.equal(normalizeProgram("BS CS").value, "BSCS");
  assert.equal(normalizeProgram("bs-se").value, "BSSE");
  assert.equal(normalizeProgram("BS IT").value, "BSIT");
  assert.equal(normalizeProgram("bs   chemistry").value, "BS Chemistry");
  assert.equal(normalizeProgram("MS-Chemistry").value, "MS Chemistry");

  // Course code: COMP 5101 and COMP-5101 are the same code
  assert.equal(normalizeCourseCode("COMP 5101"), "COMP-5101");
  assert.equal(normalizeCourseCode("comp-5101"), "COMP-5101");
  assert.equal(normalizeCourseCode("  Comp   5101  "), "COMP-5101");
  assert.equal(canonicalCourseCodeKey("COMP 5101"), canonicalCourseCodeKey("COMP-5101"));

  // Room: extra spaces & letter case ignored when matching
  assert.equal(normalizeRoom("  r110  "), "R110");
  assert.equal(normalizeRoom("  r  110  "), "R110");
  assert.equal(normalizeRoom("room   12"), "room 12");
  assert.equal(canonicalRoomKey("room   12"), canonicalRoomKey("Room 12"));
  assert.equal(canonicalRoomKey("  r 110 "), canonicalRoomKey("R110"));
  assert.equal(canonicalRoomKey("  Lab   1 "), canonicalRoomKey("lab 1"));

  // Yes/No fields: Yes, No, Y, N, True, False, 1, 0
  for (const y of ["Yes", "yes", "Y", "y", "True", "true", "1", 1, true]) {
    const res = normalizeYesNo(y);
    assert.equal(res.ok, true, `Expected valid Yes for ${JSON.stringify(y)}`);
    assert.equal(res.bool, true);
    assert.equal(res.value, "Yes");
  }
  for (const n of ["No", "no", "N", "n", "False", "false", "0", 0, false, ""]) {
    const res = normalizeYesNo(n);
    assert.equal(res.ok, true, `Expected valid No for ${JSON.stringify(n)}`);
    assert.equal(res.bool, false);
    assert.equal(res.value, "No");
  }
  const badBool = normalizeYesNo("Maybe");
  assert.equal(badBool.ok, false);
  assert.ok(badBool.example);
});

test("6. Column headings match regardless of case, extra spaces, or column order; empty rows skipped; Department 'All' valid", () => {
  // Reversed & messy headers
  const messyHeaders = [
    "  NOTE ",
    "starred",
    "  ROOM",
    "teacher",
    "course   title",
    "COURSE CODE",
    "end",
    "START",
    "date",
    "SECTION",
    "semester",
    "PROGRAM",
    "department",
    "FACULTY"
  ];

  const headerCheck = validateHeaders(messyHeaders, "exams");
  assert.equal(headerCheck.ok, true, `Headers should match regardless of case/spacing/order: ${headerCheck.errors.join("; ")}`);

  // Include blank rows and optional empty Note
  const sheetRows = [
    messyHeaders,
    ["", "", "", "", "", "", "", "", "", "", "", "", "", ""], // empty row 2
    ["", "Y", "r110", "Mr. Ali", "Programming", "comp 5101", "11:00", "9:00", "28/12/2026", "First Time", "1st Semester", "BS-AI", "All", "computing"],
    ["   ", "", "", "", "", "", "", "", "", "", "", "", "", ""], // empty row 4
    ["Bring calculator", "0", "R112", "Ms. Sana", "Calculus", "MATH 5101", "1:30 PM", "11:30", "28 Dec 2026", "Self Support 1", "II", "bs ai", "all", "Computing"]
  ];

  const extracted = extractRowsFromSheet(sheetRows, "exams");
  assert.equal(extracted.ok, true);
  assert.equal(extracted.rows.length, 2);
  assert.equal(extracted.skippedEmptyRows, 2);
  // Row numbers preserved accurately (row 3 and row 5)
  assert.equal(extracted.rows[0]._rowNumber, 3);
  assert.equal(extracted.rows[1]._rowNumber, 5);

  const val = validateFacultyRows(extracted.rows, "computing", "exams", null, {
    skippedEmptyRows: extracted.skippedEmptyRows
  });
  assert.equal(val.isValid, true, `Expected valid exam rows, got: ${val.errors.map((e) => e.message).join("; ")}`);
  assert.equal(val.summary.totalRowsRead, 2);
  assert.equal(val.summary.skippedEmptyRows, 2);
  assert.equal(val.summary.acceptedRows, 2);
  assert.equal(val.summary.rejectedRows, 0);

  // Normalized values check
  assert.equal(val.rows[0].Department, "All");
  assert.equal(val.rows[0].Program, "BSAI");
  assert.equal(val.rows[0].Semester, "1");
  assert.equal(val.rows[0].Section, "R");
  assert.equal(val.rows[0].Date, "2026-12-28");
  assert.equal(val.rows[0].Start, "09:00");
  assert.equal(val.rows[0].End, "11:00");
  assert.equal(val.rows[0]["Course Code"], "COMP-5101");
  assert.equal(val.rows[0].Starred, "Yes");

  assert.equal(val.rows[1].Program, "BSAI");
  assert.equal(val.rows[1].Semester, "2");
  assert.equal(val.rows[1].Section, "SS1");
  assert.equal(val.rows[1].Start, "11:30");
  assert.equal(val.rows[1].End, "13:30");
  assert.equal(val.rows[1].Starred, "No");

  // Department "All" is also valid for Timetable
  const ttRow = [
    "Computing", "All", "BS-AI", "1st", "First Time", "Monday", "9:00", "10:30",
    "comp 5101", "Programming", "Mr. Ali", "r101", "lecture", "weekly", ""
  ];
  const ttExt = extractRowsFromSheet([TIMETABLE_COLUMNS, ttRow], "timetable");
  const ttVal = validateFacultyRows(ttExt.rows, "computing", "timetable", null);
  assert.equal(ttVal.isValid, true, `Department 'All' must be valid for timetable: ${ttVal.errors.map((e) => e.message).join("; ")}`);
  assert.equal(ttVal.rows[0].Department, "All");
  assert.equal(ttVal.rows[0].Program, "BSAI");
  assert.equal(ttVal.rows[0].Semester, "1");
  assert.equal(ttVal.rows[0].Section, "R");
  assert.equal(ttVal.rows[0]["Course Code"], "COMP-5101");

  // Timetable payload saves integer semester and regular shift as Ordin app reads
  const ttPayload = buildFacultyTimetablePayload("computing", ttVal.classes, null, { sourceFileName: "test.xlsx" });
  assert.equal(ttPayload.timetableData.classes[0].semester, 1);
  assert.equal(ttPayload.timetableData.classes[0].shift, "regular");
  assert.equal(ttPayload.timetableData.classes[0].section, "R");
});

test("7. Identical errors across rows group into one line with row ranges, column, value found, and example; rejected rows never silently dropped", () => {
  // Build 80 rows (rows 2 to 81) all with invalid Semester "abc"
  const rows = [];
  for (let i = 0; i < 80; i++) {
    rows.push({
      _rowNumber: i + 2,
      Faculty: "Computing",
      Department: "All",
      Program: "BSAI",
      Semester: "abc",
      Section: "R",
      Date: "2026-12-28",
      Start: "09:00",
      End: "11:00",
      "Course Code": `COMP-${5100 + i}`,
      "Course Title": `Course ${i}`,
      Teacher: "Dr. Test",
      Room: "R110",
      Starred: "No",
      Note: ""
    });
  }

  const val = validateFacultyRows(rows, "computing", "exams", null);
  assert.equal(val.isValid, false);
  assert.equal(val.summary.totalRowsRead, 80);
  assert.equal(val.summary.acceptedRows, 0);
  assert.equal(val.summary.rejectedRows, 80);
  // All 80 rejected rows are preserved in rejectedRows & ungroupedRejectedRows (never silently dropped)
  assert.equal(val.rejectedRows.length, 80);
  assert.equal(val.ungroupedRejectedRows.length, 80);

  // Grouped into ONE line: "Semester: invalid value 'abc' in rows 2 to 81 (example: ...)"
  assert.equal(val.groupedErrors.length, 1);
  assert.equal(val.groupedErrors[0].count, 80);
  assert.ok(
    val.groupedErrors[0].message.includes("Semester: invalid value 'abc' in rows 2 to 81"),
    `Unexpected grouped error message: ${val.groupedErrors[0].message}`
  );
  assert.ok(val.groupedErrors[0].message.includes("example:"), "Grouped error must include an example of a correct value");

  // Non-contiguous row range formatting check
  assert.equal(formatRowRanges([2, 3, 4, 7, 10, 11]), "rows 2 to 4, 7, 10 to 11");
  assert.equal(formatRowRanges([5]), "row 5");
});

test("8. Duplicate detection catches normalized equivalents (COMP 5101 == COMP-5101, BS AI == BSAI, 1st == 1)", () => {
  const rows = [
    ["Computing", "All", "BS AI", "1st", "First Time", "28/12/2026", "9:00", "11:00", "COMP 5101", "Programming", "Mr. Ali", "r110", "No", ""],
    ["Computing", "All", "BSAI", "1", "R", "2026-12-28", "09:00", "11:00", "comp-5101", "Programming", "Mr. Ali", "R110", "0", ""]
  ];
  const ext = extractRowsFromSheet([EXAM_COLUMNS, ...rows], "exams");
  const val = validateFacultyRows(ext.rows, "computing", "exams", null);
  assert.equal(val.isValid, false);
  assert.ok(val.errors.some((e) => e.type === "duplicate"));
  assert.equal(val.summary.totalRowsRead, 2);
  assert.equal(val.summary.acceptedRows, 1);
  assert.equal(val.summary.rejectedRows, 1);
});

test("9. Attached 136-paper Computing Exam Date Sheet imports all 136 papers with 0 errors and exact Ordin Firestore format", async () => {
  const rawJson = JSON.parse(fs.readFileSync(SEED_136_PATH, "utf8"));
  assert.equal(rawJson.classes.length, 18);

  // Convert the exact 136-paper seed into spreadsheet rows keeping "1st", "2nd", "3rd" and "R", "SS", "SS1", "SS2"
  const sheetRows = [];
  for (const cls of rawJson.classes) {
    for (const p of cls.papers) {
      sheetRows.push([
        "Computing",
        "All",
        cls.program,       // e.g. "BSAI", "BSCS", "BSSE", "BSIT"
        cls.semester,      // "1st", "2nd", "3rd" (previously failed on Row 2!)
        cls.section,       // "R", "SS", "SS1", "SS2"
        p.date,            // "2026-12-28" .. "2027-01-05"
        p.start,           // "08:30", "09:00", "11:00", "13:30"
        p.end,             // "10:30", "11:00", "13:00", "15:30"
        p.code,
        p.title,
        p.teacher,
        cls.room,
        p.starred ? "Yes" : "No",
        p.note || ""
      ]);
    }
  }
  assert.equal(sheetRows.length, 136, "Seed must contain 136 papers");

  // Full XLSX round-trip (buildXlsxBytes -> readSpreadsheetInput -> extractRowsFromSheet -> validateFacultyRows -> buildFacultyExamPayload)
  const xlsxBytes = buildXlsxBytes(EXAM_SHEET_NAME, EXAM_COLUMNS, sheetRows);
  const parsed = await readSpreadsheetInput(xlsxBytes, "Fall_2026_Computing_Datesheet.xlsx", EXAM_SHEET_NAME);
  assert.equal(parsed.sheetName, EXAM_SHEET_NAME);
  assert.equal(parsed.sheetWarning, null);

  const extracted = extractRowsFromSheet(parsed.rows, "exams");
  assert.equal(extracted.ok, true, `Extract failed: ${extracted.errors.join("; ")}`);
  assert.equal(extracted.rows.length, 136);

  const val = validateFacultyRows(extracted.rows, "computing", "exams", null, {
    skippedEmptyRows: extracted.skippedEmptyRows
  });
  assert.equal(val.isValid, true, `Validation failed: ${val.groupedErrors.map((g) => g.message).join("; ")}`);
  assert.equal(val.errors.length, 0);
  assert.equal(val.groupedErrors.length, 0);
  assert.equal(val.summary.totalRowsRead, 136);
  assert.equal(val.summary.acceptedRows, 136);
  assert.equal(val.summary.rejectedRows, 0);
  assert.equal(val.totalClasses, 18);

  // Verify breakdown counts sum to 136 in every dimension
  const sumProg = val.summary.byProgram.reduce((acc, x) => acc + x.count, 0);
  const sumSem = val.summary.bySemester.reduce((acc, x) => acc + x.count, 0);
  const sumSec = val.summary.bySection.reduce((acc, x) => acc + x.count, 0);
  assert.equal(sumProg, 136);
  assert.equal(sumSem, 136);
  assert.equal(sumSec, 136);

  // Verify SS1 and SS2 remain distinct sections in breakdown
  const sectionNames = val.summary.bySection.map((s) => s.section);
  assert.ok(sectionNames.includes("R"), "Must include R");
  assert.ok(sectionNames.includes("SS"), "Must include SS");
  assert.ok(sectionNames.includes("SS1"), "Must keep SS1 separate");
  assert.ok(sectionNames.includes("SS2"), "Must keep SS2 separate");

  // Build Firestore payload and verify Ordin Android app format is preserved identically
  const payload = buildFacultyExamPayload("computing", val.classes, null, {
    examTitle: rawJson.title,
    sourceFileName: "Fall_2026_Computing_Datesheet.xlsx"
  });
  assert.equal(payload.facultyId, "computing");
  assert.equal(payload.totalClasses, 18);
  assert.equal(payload.totalPapers, 136);
  assert.equal(payload.examData.classes.length, 18);

  // Exam semesters saved as ordinals ("1st", "2nd", "3rd") just as FirestoreExamParser expects
  const savedSems = [...new Set(payload.examData.classes.map((c) => c.semester))].sort();
  assert.deepEqual(savedSems, ["1st", "2nd", "3rd"]);

  // Exam sections SS1 and SS2 preserved separately in payload
  const savedSecs = [...new Set(payload.examData.classes.map((c) => c.section))].sort();
  assert.deepEqual(savedSecs, ["R", "SS", "SS1", "SS2"]);

  // Every paper has YYYY-MM-DD date, HH:MM start/end, boolean starred
  for (const cls of payload.examData.classes) {
    for (const p of cls.papers) {
      assert.match(p.date, /^\d{4}-\d{2}-\d{2}$/);
      assert.match(p.start, /^\d{2}:\d{2}$/);
      assert.match(p.end, /^\d{2}:\d{2}$/);
      assert.equal(typeof p.starred, "boolean");
    }
  }
});

test("10. Copyable AI prompts on all faculty pages document the updated standard formats", () => {
  for (const fac of FACULTIES) {
    const ttPrompt = buildTimetablePrompt(fac);
    const exPrompt = buildExamPrompt(fac);

    for (const p of [ttPrompt, exPrompt]) {
      assert.ok(p.includes("Semester"), `Prompt for ${fac.name} must mention Semester`);
      assert.ok(p.includes("SS1"), `Prompt for ${fac.name} must mention keeping SS1/SS2 separate`);
      assert.ok(p.includes("HH:MM") && p.includes("24-hour"), `Prompt for ${fac.name} must specify 24-hour HH:MM time`);
      assert.ok(p.includes("COMP-5101") || p.includes("hyphen"), `Prompt for ${fac.name} must specify Course Code format`);
      assert.ok(p.includes("Department") && p.includes('"All"'), `Prompt for ${fac.name} must mention Department "All"`);
    }
    assert.ok(exPrompt.includes("YYYY-MM-DD"), `Exam prompt for ${fac.name} must specify YYYY-MM-DD date`);
    assert.ok(exPrompt.includes("Yes") && exPrompt.includes("No"), `Exam prompt for ${fac.name} must specify Yes/No for Starred`);
  }
});
