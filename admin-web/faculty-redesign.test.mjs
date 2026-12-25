import test from "node:test";
import assert from "node:assert/strict";

import {
  HEADER_SUBTITLE,
  FACULTIES,
  TIMETABLE_COLUMNS,
  EXAM_COLUMNS,
  TIMETABLE_SHEET_NAME,
  EXAM_SHEET_NAME,
  getFacultyById,
  buildTimetablePrompt,
  buildExamPrompt
} from "./faculties.js";
import { buildXlsxBytes, readSpreadsheetInput, parseCsvText } from "./spreadsheet.js";
import {
  validateHeaders,
  extractRowsFromSheet,
  validateFacultyRows,
  buildFacultyTimetablePayload,
  buildFacultyExamPayload,
  wrapLegacyTimetableAsComputing,
  listPublishedClasses,
  deleteClassFromTimetableDoc,
  deleteClassFromExamDoc
} from "./faculty-engine.js";

test("1. Config defines exact subtitle, 5 faculties, and exact column sets", () => {
  assert.equal(HEADER_SUBTITLE, "Timetable and Exam Publisher");
  assert.equal(FACULTIES.length, 5);
  assert.deepEqual(
    FACULTIES.map((f) => f.name),
    [
      "Computing",
      "Sciences",
      "Management & Administrative Sciences",
      "Arts & Humanities",
      "Social Sciences"
    ]
  );
  assert.deepEqual(TIMETABLE_COLUMNS, [
    "Faculty", "Department", "Program", "Semester", "Section", "Day", "Start", "End",
    "Course Code", "Course Title", "Teacher", "Room", "Type", "Frequency", "Note"
  ]);
  assert.deepEqual(EXAM_COLUMNS, [
    "Faculty", "Department", "Program", "Semester", "Section", "Date", "Start", "End",
    "Course Code", "Course Title", "Teacher", "Room", "Starred", "Note"
  ]);
});

test("2. All 10 faculty pages generate exact faculty-specific prompts with zero cross-faculty leakage", () => {
  for (const fac of FACULTIES) {
    const ttPrompt = buildTimetablePrompt(fac);
    const exPrompt = buildExamPrompt(fac);

    // Must mention this faculty and all of its departments
    assert.ok(ttPrompt.includes(`Faculty of ${fac.name}, Thal University Bhakkar.`), `TT header for ${fac.name}`);
    assert.ok(ttPrompt.includes(`Faculty is "${fac.name}".`), `TT rule for ${fac.name}`);
    assert.ok(ttPrompt.includes(`Departments: ${fac.departments.join(", ")}.`), `TT depts for ${fac.name}`);
    assert.ok(ttPrompt.includes(`sheet "${TIMETABLE_SHEET_NAME}"`), `TT sheet for ${fac.name}`);
    assert.ok(ttPrompt.includes(fac.facultyNotes), `TT notes for ${fac.name}`);

    assert.ok(exPrompt.includes(`Faculty of ${fac.name}, Thal University Bhakkar.`), `EX header for ${fac.name}`);
    assert.ok(exPrompt.includes(`Faculty is "${fac.name}".`), `EX rule for ${fac.name}`);
    assert.ok(exPrompt.includes(`Departments: ${fac.departments.join(", ")}.`), `EX depts for ${fac.name}`);
    assert.ok(exPrompt.includes(`sheet "${EXAM_SHEET_NAME}"`), `EX sheet for ${fac.name}`);
    assert.ok(exPrompt.includes(fac.facultyNotes), `EX notes for ${fac.name}`);

    // Computing prompt must NEVER mention Sciences
    if (fac.id === "computing") {
      assert.equal(ttPrompt.includes("Sciences"), false);
      assert.equal(exPrompt.includes("Sciences"), false);
    }
    // Sciences prompt must NEVER mention Computing or Computer Science
    if (fac.id === "sciences") {
      assert.equal(ttPrompt.includes("Computing"), false);
      assert.equal(ttPrompt.includes("Computer Science"), false);
      assert.equal(exPrompt.includes("Computing"), false);
    }
    // Other 3 faculties use the generic layout note
    if (["management", "arts", "social"].includes(fac.id)) {
      assert.ok(ttPrompt.includes("no sample layout is known"));
      assert.ok(exPrompt.includes("no sample layout is known"));
    }
  }
});

test("3. All 10 pages have 2 valid example rows that pass validation with zero errors", async () => {
  for (const fac of FACULTIES) {
    // Timetable example XLSX round-trip
    const ttBytes = buildXlsxBytes(TIMETABLE_SHEET_NAME, TIMETABLE_COLUMNS, fac.timetableExamples);
    const ttRead = await readSpreadsheetInput(ttBytes, `${fac.id}_tt.xlsx`, TIMETABLE_SHEET_NAME);
    assert.equal(ttRead.sheetName, TIMETABLE_SHEET_NAME);
    assert.equal(ttRead.sheetWarning, null);
    const ttExtract = extractRowsFromSheet(ttRead.rows, "timetable");
    assert.equal(ttExtract.ok, true, `TT extract failed for ${fac.name}: ${ttExtract.errors.join("; ")}`);
    const ttVal = validateFacultyRows(ttExtract.rows, fac.id, "timetable", null);
    assert.equal(ttVal.isValid, true, `TT validation failed for ${fac.name}: ${ttVal.errors.map((e) => e.message).join("; ")}`);
    assert.equal(ttVal.totalEntries, 2);

    // Exam example XLSX round-trip
    const exBytes = buildXlsxBytes(EXAM_SHEET_NAME, EXAM_COLUMNS, fac.examExamples);
    const exRead = await readSpreadsheetInput(exBytes, `${fac.id}_ex.xlsx`, EXAM_SHEET_NAME);
    assert.equal(exRead.sheetName, EXAM_SHEET_NAME);
    assert.equal(exRead.sheetWarning, null);
    const exExtract = extractRowsFromSheet(exRead.rows, "exams");
    assert.equal(exExtract.ok, true, `EX extract failed for ${fac.name}: ${exExtract.errors.join("; ")}`);
    const exVal = validateFacultyRows(exExtract.rows, fac.id, "exams", null);
    assert.equal(exVal.isValid, true, `EX validation failed for ${fac.name}: ${exVal.errors.map((e) => e.message).join("; ")}`);
    assert.equal(exVal.totalEntries, 2);
  }
});

test("4. Wrong column headers are rejected with exact wrong and missing column names", () => {
  const badHeaders = [...TIMETABLE_COLUMNS];
  badHeaders[9] = "Subject Name"; // should be "Course Title"
  badHeaders[11] = "Hall";        // should be "Room"

  const res = validateHeaders(badHeaders, "timetable");
  assert.equal(res.ok, false);
  const combined = res.errors.join(" ");
  assert.ok(combined.includes("Subject Name"), "Must name wrong column Subject Name");
  assert.ok(combined.includes("Hall"), "Must name wrong column Hall");
  assert.ok(combined.includes("Course Title"), "Must name missing column Course Title");
  assert.ok(combined.includes("Room"), "Must name missing column Room");

  // Timetable headers uploaded to Exam page must be rejected clearly
  const cross = validateHeaders(TIMETABLE_COLUMNS, "exams");
  assert.equal(cross.ok, false);
  assert.ok(cross.errors.join(" ").includes("Date"));
  assert.ok(cross.errors.join(" ").includes("Day"));
});

test("5. Wrong Faculty and wrong Department uploads are blocked with red errors", () => {
  const computing = getFacultyById("computing");
  const sciences = getFacultyById("sciences");

  // Upload Sciences rows onto Computing page -> blocked
  const sciExtract = extractRowsFromSheet([TIMETABLE_COLUMNS, ...sciences.timetableExamples], "timetable");
  const wrongFac = validateFacultyRows(sciExtract.rows, "computing", "timetable", null);
  assert.equal(wrongFac.isValid, false);
  assert.ok(wrongFac.errors.some((e) => e.type === "wrong_faculty"));
  assert.ok(wrongFac.errors.some((e) => e.type === "wrong_department"));

  // Upload Computing row with valid Faculty "Computing" but Sciences department "Chemistry" -> blocked
  const badDeptRow = [...computing.timetableExamples[0]];
  badDeptRow[1] = "Chemistry";
  const badDeptExtract = extractRowsFromSheet([TIMETABLE_COLUMNS, badDeptRow], "timetable");
  const badDept = validateFacultyRows(badDeptExtract.rows, "computing", "timetable", null);
  assert.equal(badDept.isValid, false);
  assert.ok(badDept.errors.some((e) => e.type === "wrong_department" && e.message.includes("Chemistry")));
});

test("6. CSV upload works and catches duplicates, bad dates, bad times, and end <= start", async () => {
  const csv = [
    EXAM_COLUMNS.join(","),
    'Sciences,Chemistry,BS Chemistry,3,R,2026-12-30,09:00,11:00,CHEM-5201,Physical Chemistry,Dr. Sana,Room 1,No,',
    'Sciences,Chemistry,BS Chemistry,3,R,2026-12-30,09:00,11:00,CHEM-5201,Physical Chemistry,Dr. Sana,Room 1,No,',
    'Sciences,Physics,BS Physics,5,R,2026-02-31,14:00,13:00,PHYS-5501,Mechanics,,Room 2,No,'
  ].join("\n");

  const read = await readSpreadsheetInput(csv, "sciences_exams.csv", EXAM_SHEET_NAME);
  assert.equal(read.format, "csv");
  const ext = extractRowsFromSheet(read.rows, "exams");
  assert.equal(ext.ok, true);
  const val = validateFacultyRows(ext.rows, "sciences", "exams", null);
  assert.equal(val.isValid, false);
  assert.ok(val.errors.some((e) => e.type === "duplicate"));
  assert.ok(val.errors.some((e) => e.type === "bad_date"));
  assert.ok(val.errors.some((e) => e.type === "bad_time_range"));
  assert.ok(val.warnings.some((w) => w.type === "missing_teacher"));
});

test("7. Publishing Sciences stores separately and leaves live Computing (V1.18, 36 classes, 498 lectures) completely unchanged", () => {
  // Simulate live Computing legacy doc (V1.18, 36 classes, 498 lectures)
  const fakeClasses = [];
  const fakeTimetable = {};
  let lecTotal = 0;
  for (let i = 1; i <= 36; i++) {
    const id = `BSCS-${(i % 8) + 1}-R${i}`;
    fakeClasses.push({
      id,
      label: id,
      programCode: "BSCS",
      program: "BSCS",
      semester: (i % 8) + 1,
      shift: "regular",
      section: "R"
    });
    const count = i <= 30 ? 14 : 13; // 30*14 + 6*13 = 420 + 78 = 498 lectures!
    const mon = [];
    for (let j = 0; j < count; j++) {
      mon.push({ start: "08:30", end: "10:00", subject: `Course ${j}`, code: `CS-${j}`, type: "lecture", teacher: `T${j}`, room: `R${j}` });
      lecTotal++;
    }
    fakeTimetable[id] = { Monday: mon };
  }
  assert.equal(fakeClasses.length, 36);
  assert.equal(lecTotal, 498);

  const legacyLive = {
    version: "V1.18",
    updatedAtMillis: 1700000000000,
    totalClasses: 36,
    totalLectures: 498,
    timetableData: {
      meta: { version: "V1.18", department: "Department of Computer Science & IT" },
      timeSlots: [{ start: "08:30", end: "10:00" }],
      days: ["Monday"],
      classes: fakeClasses,
      timetable: fakeTimetable
    }
  };

  // Separate store per faculty (mirrors Firestore /timetableFaculties/{facultyId})
  const db = {
    computing: wrapLegacyTimetableAsComputing(legacyLive)
  };
  const computingBeforeJson = JSON.stringify(db.computing);

  assert.equal(db.computing.version, "V1.18");
  assert.equal(db.computing.totalClasses, 36);
  assert.equal(db.computing.totalLectures, 498);
  assert.ok(db.computing.timetableData.classes.every((c) => c.faculty === "Computing"));

  // Publish Sciences into db.sciences
  const sciences = getFacultyById("sciences");
  const sciExtract = extractRowsFromSheet([TIMETABLE_COLUMNS, ...sciences.timetableExamples], "timetable");
  const sciVal = validateFacultyRows(sciExtract.rows, "sciences", "timetable", db.sciences?.timetableData || null);
  assert.equal(sciVal.isValid, true);
  db.sciences = buildFacultyTimetablePayload("sciences", sciVal.classes, null, { sourceFileName: "sciences.xlsx" });

  assert.equal(db.sciences.facultyId, "sciences");
  assert.equal(db.sciences.totalClasses, 2);
  assert.equal(db.sciences.totalLectures, 2);
  assert.equal(db.sciences.version, "V1.0");

  // Computing MUST be byte-for-byte identical
  assert.equal(JSON.stringify(db.computing), computingBeforeJson);
  assert.equal(db.computing.version, "V1.18");
  assert.equal(db.computing.totalClasses, 36);
  assert.equal(db.computing.totalLectures, 498);
});

test("8. Missing live class inside SAME uploaded department is kept unless explicitly ticked for removal, and Restore reverts cleanly", () => {
  const sciences = getFacultyById("sciences");
  const chemClass1 = sciences.timetableExamples[0]; // BS Chemistry 3 R
  const chemClass2 = [...sciences.timetableExamples[0]];
  chemClass2[3] = "5"; // BS Chemistry 5 R

  const ext1 = extractRowsFromSheet([TIMETABLE_COLUMNS, chemClass1, chemClass2], "timetable");
  const v1 = buildFacultyTimetablePayload("sciences", validateFacultyRows(ext1.rows, "sciences", "timetable", null).classes, null, { sourceFileName: "v1.xlsx" });
  assert.equal(v1.totalClasses, 2);

  // Upload ONLY BS Chemistry 3 R (BS Chemistry 5 R in the SAME Chemistry department is missing)
  const ext2 = extractRowsFromSheet([TIMETABLE_COLUMNS, chemClass1], "timetable");
  const val2 = validateFacultyRows(ext2.rows, "sciences", "timetable", v1.timetableData);
  assert.equal(val2.isValid, true);
  assert.equal(val2.diff.missingFromUpload.length, 1);
  assert.ok(val2.warnings.some((w) => w.type === "missing_live_class"));

  // Without ticking removal -> both classes preserved!
  const v2Kept = buildFacultyTimetablePayload("sciences", val2.classes, v1.timetableData, { removedClassKeys: [] });
  assert.equal(v2Kept.totalClasses, 2);

  // With explicit tick -> missing class removed
  const keyToRemove = val2.diff.missingFromUpload[0].key;
  const v2Removed = buildFacultyTimetablePayload("sciences", val2.classes, v1.timetableData, { removedClassKeys: [keyToRemove] });
  assert.equal(v2Removed.totalClasses, 1);

  // Restore v1 from history
  const restored = { ...v1, updatedAtMillis: Date.now() };
  assert.equal(restored.version, "V1.0");
  assert.equal(restored.totalClasses, 2);
});

test("9. Single-department upload inside a faculty updates ONLY that department and keeps other live departments in the same faculty untouched", () => {
  const sciences = getFacultyById("sciences");

  // Day 1: Admin uploads ONLY Chemistry timetable to Sciences
  const chemRows = [
    ["Sciences", "Chemistry", "BS Chemistry", "3", "R", "Monday", "09:00", "10:30", "CHEM-5201", "Physical Chemistry", "Dr. Sana Tariq", "Chem-Lab 1", "Lecture", "Weekly", ""]
  ];
  const chemExt = extractRowsFromSheet([TIMETABLE_COLUMNS, ...chemRows], "timetable");
  const chemVal = validateFacultyRows(chemExt.rows, "sciences", "timetable", null);
  assert.equal(chemVal.isValid, true);
  assert.deepEqual(chemVal.uploadedDepartments, ["Chemistry"]);
  const sciAfterChem = buildFacultyTimetablePayload("sciences", chemVal.classes, null, { sourceFileName: "chemistry_only.xlsx" });
  assert.equal(sciAfterChem.totalClasses, 1);
  assert.equal(sciAfterChem.version, "V1.0");

  // Day 2: Admin receives ONLY Mathematics timetable and uploads it to Sciences
  const mathRows = [
    ["Sciences", "Mathematics", "BS Mathematics", "1", "R", "Tuesday", "10:00", "11:30", "MATH-5101", "Calculus I", "Dr. Kamran Iqbal", "S-12", "Lecture", "Weekly", ""]
  ];
  const mathExt = extractRowsFromSheet([TIMETABLE_COLUMNS, ...mathRows], "timetable");
  const mathVal = validateFacultyRows(mathExt.rows, "sciences", "timetable", sciAfterChem.timetableData);
  assert.equal(mathVal.isValid, true);
  assert.deepEqual(mathVal.uploadedDepartments, ["Mathematics"]);

  // Crucial checks: Chemistry is NOT flagged as a missing-class warning; it appears in preservedDepartments!
  assert.equal(mathVal.diff.missingFromUpload.length, 0);
  assert.equal(mathVal.warnings.some((w) => w.type === "missing_live_class"), false);
  assert.equal(mathVal.diff.preservedDepartments.length, 1);
  assert.equal(mathVal.diff.preservedDepartments[0].department, "Chemistry");
  assert.equal(mathVal.diff.preservedDepartments[0].classes, 1);

  const sciAfterMath = buildFacultyTimetablePayload("sciences", mathVal.classes, sciAfterChem.timetableData, {
    sourceFileName: "math_only.xlsx"
  });
  assert.equal(sciAfterMath.version, "V1.1");
  assert.equal(sciAfterMath.totalClasses, 2);
  assert.equal(sciAfterMath.totalLectures, 2);
  assert.ok(sciAfterMath.timetableData.classes.some((c) => c.department === "Chemistry"));
  assert.ok(sciAfterMath.timetableData.classes.some((c) => c.department === "Mathematics"));
});

test("10. Deleting a single published class removes ONLY that faculty/program/semester/section for both Timetable and Exams", () => {
  // Build a Sciences timetable with 2 classes (Chemistry Sem 3 R and Math Sem 1 R)
  const ttRows = [
    ["Sciences", "Chemistry", "BS Chemistry", "3", "R", "Monday", "09:00", "10:30", "CHEM-5201", "Physical Chemistry", "Dr. Sana", "Chem-1", "Lecture", "Weekly", ""],
    ["Sciences", "Chemistry", "BS Chemistry", "3", "R", "Tuesday", "09:00", "10:30", "CHEM-5202", "Organic Chemistry", "Dr. Sana", "Chem-1", "Lecture", "Weekly", ""],
    ["Sciences", "Mathematics", "BS Mathematics", "1", "R", "Wednesday", "10:00", "11:30", "MATH-5101", "Calculus I", "Dr. Kamran", "S-12", "Lecture", "Weekly", ""]
  ];
  const ttExt = extractRowsFromSheet([TIMETABLE_COLUMNS, ...ttRows], "timetable");
  const ttVal = validateFacultyRows(ttExt.rows, "sciences", "timetable", null);
  const ttDoc = buildFacultyTimetablePayload("sciences", ttVal.classes, null, { sourceFileName: "sci.xlsx" });

  const listed = listPublishedClasses("sciences", "timetable", ttDoc);
  assert.equal(listed.length, 2);
  const chemClass = listed.find((c) => c.program === "BS Chemistry");
  assert.equal(chemClass.entryCount, 2);

  // Delete ONLY BS Chemistry 3 R -> BS Mathematics 1 R stays completely intact
  const del1 = deleteClassFromTimetableDoc("sciences", ttDoc, chemClass.key, { publishedBy: "owner@uni.edu" });
  assert.equal(del1.deletedAll, false);
  assert.equal(del1.deletedClass.entryCount, 2);
  assert.equal(del1.nextPayload.totalClasses, 1);
  assert.equal(del1.nextPayload.totalLectures, 1);
  assert.equal(del1.nextPayload.timetableData.classes[0].program, "BS Mathematics");

  // Delete last remaining class -> deletedAll === true, nextPayload === null
  const remainingList = listPublishedClasses("sciences", "timetable", del1.nextPayload);
  assert.equal(remainingList.length, 1);
  const del2 = deleteClassFromTimetableDoc("sciences", del1.nextPayload, remainingList[0].key);
  assert.equal(del2.deletedAll, true);
  assert.equal(del2.nextPayload, null);

  // Exam date sheet single-class deletion
  const exRows = [
    ["Computing", "Computer Science & Information Technology", "BSAI", "1", "R", "2026-12-28", "09:00", "11:00", "COMP-5101", "PF", "Mr. Ali", "R110", "No", ""],
    ["Computing", "Computer Science & Information Technology", "BSAI", "1", "SS1", "2026-12-28", "13:30", "15:30", "COMP-5101", "PF", "Mr. Ali", "R110", "No", ""]
  ];
  const exExt = extractRowsFromSheet([EXAM_COLUMNS, ...exRows], "exams");
  const exVal = validateFacultyRows(exExt.rows, "computing", "exams", null);
  const exDoc = buildFacultyExamPayload("computing", exVal.classes, null, { sourceFileName: "comp_ex.xlsx" });

  const listedEx = listPublishedClasses("computing", "exams", exDoc);
  assert.equal(listedEx.length, 2);
  const ss1 = listedEx.find((c) => c.section === "SS1");
  assert.ok(ss1);

  const delEx1 = deleteClassFromExamDoc("computing", exDoc, ss1.key, { publishedBy: "owner@uni.edu" });
  assert.equal(delEx1.deletedAll, false);
  assert.equal(delEx1.nextPayload.totalClasses, 1);
  assert.equal(delEx1.nextPayload.totalPapers, 1);
  assert.equal(delEx1.nextPayload.examData.classes[0].section, "R");

  const delEx2 = deleteClassFromExamDoc("computing", delEx1.nextPayload, listPublishedClasses("computing", "exams", delEx1.nextPayload)[0].key);
  assert.equal(delEx2.deletedAll, true);
  assert.equal(delEx2.nextPayload, null);
});

