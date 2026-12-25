// Spreadsheet diffing, grouping, summary breakdown, and per-faculty Firestore payload builder
// for Ordin Admin. Delegates ALL value normalization and validation to ./normalizer.js.

import {
  VALID_DAYS,
  getFacultyById,
  matchDepartmentInFaculty
} from "./faculties.js";

import {
  cleanText,
  normKeyPart,
  ordinal,
  validateHeaders,
  extractRawRowsFromSheet,
  normalizeSemester,
  normalizeSection,
  deriveShift,
  deriveProgramCode,
  normalizeProgram,
  normalizeDate,
  normalizeTime,
  normalizeCourseCode,
  canonicalCourseCodeKey,
  normalizeRoom,
  canonicalRoomKey,
  normalizeYesNo,
  isValidTime,
  timeToMinutes,
  isValidDate,
  normalizeAndValidateRow,
  groupValidationErrors,
  formatSingleRowError
} from "./normalizer.js";

export {
  validateHeaders,
  deriveShift,
  deriveProgramCode,
  ordinal,
  isValidTime,
  timeToMinutes,
  isValidDate,
  groupValidationErrors
};

export function normSection(val) {
  const res = normalizeSection(val);
  return res.ok ? res.value : cleanText(val).toUpperCase();
}

export function extractRowsFromSheet(rawRows, kind) {
  return extractRawRowsFromSheet(rawRows, kind);
}

export function normalizeTeacherKey(raw) {
  const s = cleanText(raw).toLowerCase();
  if (!s) return null;
  return s.replace(/[.]/g, " ").replace(/\s+/g, " ").trim() || null;
}

function timesOverlap(startA, endA, startB, endB) {
  const a1 = timeToMinutes(startA);
  const a2 = timeToMinutes(endA);
  const b1 = timeToMinutes(startB);
  const b2 = timeToMinutes(endB);
  if (a1 < 0 || a2 < 0 || b1 < 0 || b2 < 0) return false;
  return a1 < b2 && b1 < a2;
}

export function makeClassKey(department, program, semester, section) {
  const progNorm = normalizeProgram(program);
  const semNorm = normalizeSemester(semester);
  const secNorm = normalizeSection(section);
  return [
    normKeyPart(department),
    normKeyPart(progNorm.ok ? progNorm.value : program),
    String(semNorm.ok ? semNorm.value : cleanText(semester)),
    (secNorm.ok ? secNorm.value : cleanText(section)).toLowerCase()
  ].join("|");
}

function makeClassId(facultyId, department, program, semester, section, existingIds) {
  const progCode = deriveProgramCode(program);
  const semNorm = normalizeSemester(semester);
  const sem = semNorm.ok ? semNorm.value : cleanText(semester);
  const sec = normSection(section) || "R";
  const base = `${progCode}-${sem}-${sec}`;
  if (!existingIds || !existingIds.has(base)) return base;
  const deptSlug = cleanText(department).toUpperCase().replace(/[^A-Z0-9]+/g, "").slice(0, 6) || "DEPT";
  const qualified = `${base}-${deptSlug}`;
  if (!existingIds.has(qualified)) return qualified;
  const facSlug = String(facultyId || "FAC").toUpperCase().slice(0, 4);
  return `${base}-${facSlug}-${deptSlug}`;
}

export function nextVersionString(currentVersion, isExam = false) {
  const raw = cleanText(currentVersion);
  if (!raw) return isExam ? "Exam V1.0" : "V1.0";
  const m = raw.match(/^(.*?)(\d+)\.(\d+)$/);
  if (m) {
    return `${m[1]}${m[2]}.${parseInt(m[3], 10) + 1}`;
  }
  const intMatch = raw.match(/^(.*?)(\d+)$/);
  if (intMatch) {
    return `${intMatch[1]}${parseInt(intMatch[2], 10) + 1}`;
  }
  return isExam ? "Exam V1.0" : "V1.0";
}

export function nextNumericVersion(liveData) {
  const prev = parseInt(liveData?.version, 10);
  if (Number.isFinite(prev) && prev >= 1) return prev + 1;
  return 1;
}

function capitalizeLabel(val) {
  const lower = cleanText(val).toLowerCase();
  if (!lower || lower === "unspecified") return "";
  return lower.charAt(0).toUpperCase() + lower.slice(1);
}

// --- Convert Live Firestore Timetable/Exam Docs into Maps of Classes ---

export function getLiveTimetableClassMap(liveTimetableData, facultyObj) {
  const map = new Map();
  if (!liveTimetableData || !Array.isArray(liveTimetableData.classes)) return map;
  const defaultDept = facultyObj?.departments?.[0] || "Computer Science & Information Technology";

  for (const cls of liveTimetableData.classes) {
    const rawDept = cleanText(cls.department || liveTimetableData.meta?.department || defaultDept);
    const matchedDept =
      rawDept.toLowerCase() === "all"
        ? "All"
        : facultyObj
          ? matchDepartmentInFaculty(facultyObj, rawDept) || rawDept
          : rawDept;
    const rawProg = cleanText(cls.program || cls.programCode);
    const progRes = normalizeProgram(rawProg);
    const program = progRes.ok ? progRes.value : rawProg;
    const semRes = normalizeSemester(cls.semester);
    const semester = semRes.ok ? semRes.value : 1;
    const section = normSection(cls.section || (cls.shift === "second" ? "SS" : "R"));
    const key = makeClassKey(matchedDept, program, semester, section);
    const daysObj = liveTimetableData.timetable?.[cls.id] || {};
    const entries = [];
    for (const [day, list] of Object.entries(daysObj)) {
      if (!Array.isArray(list)) continue;
      for (const lec of list) {
        const startNorm = normalizeTime(lec.start);
        const endNorm = normalizeTime(lec.end);
        entries.push({
          Faculty: facultyObj?.name || cleanText(cls.faculty),
          Department: matchedDept,
          Program: program,
          Semester: String(semester),
          Section: section,
          Day: cleanText(day),
          Start: startNorm.ok ? startNorm.value : cleanText(lec.start),
          End: endNorm.ok ? endNorm.value : cleanText(lec.end),
          "Course Code": normalizeCourseCode(lec.code),
          "Course Title": cleanText(lec.subject || lec.title),
          Teacher: cleanText(lec.teacher),
          Room: normalizeRoom(lec.room),
          Type: capitalizeLabel(cleanText(lec.type)),
          Frequency: capitalizeLabel(cleanText(lec.frequency || "Weekly")),
          Note: cleanText(lec.note)
        });
      }
    }
    map.set(key, {
      key,
      legacyId: cls.id,
      department: matchedDept,
      program,
      programDisplay: cleanText(cls.program) || program,
      semester,
      section,
      shift: cls.shift || deriveShift(section),
      entries
    });
  }
  return map;
}

export function getLiveExamClassMap(liveExamData, facultyObj) {
  const map = new Map();
  if (!liveExamData || !Array.isArray(liveExamData.classes)) return map;
  const defaultDept = facultyObj?.departments?.[0] || "All";

  for (const cls of liveExamData.classes) {
    const rawDept = cleanText(cls.department || liveExamData.department || defaultDept);
    const matchedDept =
      rawDept.toLowerCase() === "all"
        ? "All"
        : facultyObj
          ? matchDepartmentInFaculty(facultyObj, rawDept) || rawDept
          : rawDept;
    const rawProg = cleanText(cls.program);
    const progRes = normalizeProgram(rawProg);
    const program = progRes.ok ? progRes.value : rawProg;
    const semRes = normalizeSemester(cls.semester);
    const semester = semRes.ok ? semRes.value : 1;
    const section = normSection(cls.section || "R");
    const key = makeClassKey(matchedDept, program, semester, section);
    const papers = (cls.papers || []).map((p) => {
      const dateNorm = normalizeDate(p.date);
      const startNorm = normalizeTime(p.start);
      const endNorm = normalizeTime(p.end);
      const starredNorm = normalizeYesNo(p.starred ? "Yes" : "No");
      return {
        Faculty: facultyObj?.name || cleanText(cls.faculty),
        Department: matchedDept,
        Program: program,
        Semester: String(semester),
        Section: section,
        Date: dateNorm.ok ? dateNorm.value : cleanText(p.date),
        Start: startNorm.ok ? startNorm.value : cleanText(p.start),
        End: endNorm.ok ? endNorm.value : cleanText(p.end),
        "Course Code": normalizeCourseCode(p.code),
        "Course Title": cleanText(p.title),
        Teacher: cleanText(p.teacher),
        Room: normalizeRoom(p.room || cls.room),
        Starred: starredNorm.value,
        Note: cleanText(p.note)
      };
    });
    map.set(key, {
      key,
      department: matchedDept,
      program,
      semester,
      section,
      room: normalizeRoom(cls.room),
      papers
    });
  }
  return map;
}

function timetableRowSig(r) {
  const semRes = normalizeSemester(r.Semester);
  return [
    normKeyPart(r.Department),
    normKeyPart(r.Program),
    String(semRes.ok ? semRes.value : cleanText(r.Semester)),
    normSection(r.Section).toLowerCase(),
    normKeyPart(r.Day),
    cleanText(r.Start),
    cleanText(r.End),
    canonicalCourseCodeKey(r["Course Code"]),
    normKeyPart(r["Course Title"]),
    normKeyPart(r.Teacher),
    canonicalRoomKey(r.Room),
    normKeyPart(r.Type),
    normKeyPart(r.Frequency),
    normKeyPart(r.Note)
  ].join("||");
}

function examRowSig(r) {
  const semRes = normalizeSemester(r.Semester);
  return [
    normKeyPart(r.Department),
    normKeyPart(r.Program),
    String(semRes.ok ? semRes.value : cleanText(r.Semester)),
    normSection(r.Section).toLowerCase(),
    cleanText(r.Date),
    cleanText(r.Start),
    cleanText(r.End),
    canonicalCourseCodeKey(r["Course Code"]),
    normKeyPart(r["Course Title"]),
    normKeyPart(r.Teacher),
    canonicalRoomKey(r.Room),
    normKeyPart(r.Starred) === "yes" ? "1" : "0",
    normKeyPart(r.Note)
  ].join("||");
}

function canonicalClassRows(rows, kind) {
  const fn = kind === "exams" ? examRowSig : timetableRowSig;
  return rows.map(fn).sort().join("\n");
}

function isCompletelyEmptyRowObj(row) {
  if (!row || typeof row !== "object") return true;
  for (const [k, v] of Object.entries(row)) {
    if (k.startsWith("_")) continue;
    if (cleanText(v) !== "") return false;
  }
  return true;
}

// --- Full Row Normalization, Validation, Clash Detection, Grouping, Breakdown, and Live Diff ---

export function validateFacultyRows(rows, facultyId, kind, liveData = null, options = {}) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  const isExam = kind === "exams";

  const errors = [];
  const warnings = [];
  const rowErrors = new Map();   // rowIndex -> string[]
  const rowWarnings = new Map(); // rowIndex -> string[]
  const seenSigs = new Map();    // sig -> firstRowNumber
  const classMap = new Map();    // classKey -> { key, department, program, semester, section, shift, rows: [] }

  const recordError = (errObj) => {
    errors.push(errObj);
    if (errObj.rowIndex >= 0) {
      if (!rowErrors.has(errObj.rowIndex)) rowErrors.set(errObj.rowIndex, []);
      rowErrors.get(errObj.rowIndex).push(errObj.message);
    }
  };
  const recordWarning = (warnObj) => {
    warnings.push(warnObj);
    if (warnObj.rowIndex >= 0) {
      if (!rowWarnings.has(warnObj.rowIndex)) rowWarnings.set(warnObj.rowIndex, []);
      rowWarnings.get(warnObj.rowIndex).push(warnObj.message);
    }
  };

  const normalizedRows = [];
  const rowMeta = []; // parallel array storing { row, semNum, hasValidClassIdentity }
  let skippedEmptyRows = Number(options.skippedEmptyRows) || 0;

  for (let i = 0; i < rows.length; i++) {
    const raw = rows[i];
    if (isCompletelyEmptyRowObj(raw)) {
      skippedEmptyRows++;
      continue;
    }

    const result = normalizeAndValidateRow(raw, i, faculty, kind);
    for (const err of result.errors) recordError(err);
    for (const warn of result.warnings) recordWarning(warn);

    const normalizedRow = result.row;
    normalizedRows.push(normalizedRow);
    rowMeta.push(result);

    // Duplicate row check (after normalization so "COMP 5101" == "COMP-5101" and "BS AI" == "BSAI")
    const sig = isExam ? examRowSig(normalizedRow) : timetableRowSig(normalizedRow);
    if (seenSigs.has(sig)) {
      const firstRow = seenSigs.get(sig);
      const dupValue = `${normalizedRow.Program || "?"} ${normalizedRow.Semester || "?"} ${normalizedRow.Section || "?"}, ${normalizedRow["Course Title"] || ""}`.trim();
      recordError({
        rowIndex: i,
        rowNumber: normalizedRow._rowNumber,
        column: "Row",
        type: "duplicate",
        value: dupValue,
        reason: `duplicate of row ${firstRow}`,
        example: "Remove the duplicate row or fix its time/section",
        message: formatSingleRowError({
          rowNumber: normalizedRow._rowNumber,
          column: "Row",
          value: dupValue,
          reason: `duplicate of row ${firstRow}`,
          example: "Remove the duplicate row or fix its time/section"
        })
      });
    } else {
      seenSigs.set(sig, normalizedRow._rowNumber);
    }
  }

  // Separate accepted vs rejected rows and build class groups (never silently dropping rejected rows!)
  const acceptedRows = [];
  const rejectedRows = [];
  const ungroupedRejectedRows = [];

  for (const meta of rowMeta) {
    const r = meta.row;
    const isRejected = rowErrors.has(r._rowIndex);
    if (isRejected) {
      rejectedRows.push(r);
    } else {
      acceptedRows.push(r);
    }

    if (meta.hasValidClassIdentity) {
      const cKey = makeClassKey(r.Department, r.Program, meta.semNum, r.Section);
      if (!classMap.has(cKey)) {
        classMap.set(cKey, {
          key: cKey,
          department: r.Department,
          program: r.Program,
          semester: meta.semNum,
          section: r.Section,
          shift: meta.shift,
          rows: []
        });
      }
      classMap.get(cKey).rows.push(r);
    } else if (isRejected) {
      ungroupedRejectedRows.push(r);
    }
  }

  // Clash detection (room clash, teacher clash, class overlap)
  const slotKeyProp = isExam ? "Date" : "Day";
  const byBucket = new Map();
  for (const r of normalizedRows) {
    const slotVal = r[slotKeyProp];
    if (!slotVal || !isValidTime(r.Start) || !isValidTime(r.End)) continue;
    const bKey = normKeyPart(slotVal);
    if (!byBucket.has(bKey)) byBucket.set(bKey, []);
    byBucket.get(bKey).push(r);
  }

  for (const list of byBucket.values()) {
    for (let a = 0; a < list.length; a++) {
      const ra = list[a];
      for (let b = a + 1; b < list.length; b++) {
        const rb = list[b];
        if (!timesOverlap(ra.Start, ra.End, rb.Start, rb.End)) continue;
        const labelA = `${ra.Program} ${ra.Semester} ${ra.Section}`;
        const labelB = `${rb.Program} ${rb.Semester} ${rb.Section}`;
        const sameClass =
          normKeyPart(ra.Department) === normKeyPart(rb.Department) &&
          normKeyPart(ra.Program) === normKeyPart(rb.Program) &&
          ra.Semester === rb.Semester &&
          ra.Section === rb.Section;

        if (sameClass) {
          recordWarning({
            rowIndex: rb._rowIndex,
            rowNumber: rb._rowNumber,
            type: "class_overlap",
            message: `Time overlap for ${labelA} on ${ra[slotKeyProp]}: ${ra.Start}-${ra.End} "${ra["Course Title"]}" overlaps ${rb.Start}-${rb.End} "${rb["Course Title"]}".`
          });
        } else {
          const roomA = canonicalRoomKey(ra.Room);
          const roomB = canonicalRoomKey(rb.Room);
          if (roomA && roomB && roomA === roomB) {
            recordWarning({
              rowIndex: rb._rowIndex,
              rowNumber: rb._rowNumber,
              type: "room_clash",
              message: `Room clash in "${ra.Room}" on ${ra[slotKeyProp]} (${ra.Start}-${ra.End} & ${rb.Start}-${rb.End}): ${labelA} and ${labelB}.`
            });
          }
          const tA = normalizeTeacherKey(ra.Teacher);
          const tB = normalizeTeacherKey(rb.Teacher);
          if (tA && tB && tA === tB) {
            recordWarning({
              rowIndex: rb._rowIndex,
              rowNumber: rb._rowNumber,
              type: "teacher_clash",
              message: `Teacher clash for "${ra.Teacher}" on ${ra[slotKeyProp]} (${ra.Start}-${ra.End} & ${rb.Start}-${rb.End}): ${labelA} and ${labelB}.`
            });
          }
        }
      }
    }
  }

  // Diff vs THIS faculty's live data
  const liveMap = isExam
    ? getLiveExamClassMap(liveData, faculty)
    : getLiveTimetableClassMap(liveData, faculty);

  const uploadedDeptsMap = new Map();
  for (const cls of classMap.values()) {
    const dk = normKeyPart(cls.department);
    if (!uploadedDeptsMap.has(dk)) uploadedDeptsMap.set(dk, cls.department);
  }
  const coversAllDepartments = uploadedDeptsMap.has("all");

  const diff = {
    added: [],
    changed: [],
    unchanged: [],
    missingFromUpload: [],
    preservedDepartments: []
  };

  for (const [key, cls] of classMap.entries()) {
    const liveCls = liveMap.get(key);
    if (!liveCls) {
      diff.added.push({ ...cls, rowCount: cls.rows.length });
    } else {
      const liveRows = isExam ? liveCls.papers : liveCls.entries;
      const oldSig = canonicalClassRows(liveRows, kind);
      const newSig = canonicalClassRows(cls.rows, kind);
      if (oldSig === newSig) {
        diff.unchanged.push({ ...cls, rowCount: cls.rows.length, liveCount: liveRows.length });
      } else {
        diff.changed.push({ ...cls, rowCount: cls.rows.length, liveCount: liveRows.length });
        if (liveRows.length >= 4 && cls.rows.length < liveRows.length * 0.5) {
          recordWarning({
            rowIndex: -1,
            rowNumber: 0,
            type: "fewer_entries",
            message: `${cls.program} ${cls.semester} ${cls.section} has far fewer entries than live (${cls.rows.length} vs ${liveRows.length}).`
          });
        }
      }
    }
  }

  const preservedByDept = new Map();
  for (const [key, liveCls] of liveMap.entries()) {
    if (classMap.has(key)) continue;
    const liveRows = isExam ? liveCls.papers : liveCls.entries;
    const deptKey = normKeyPart(liveCls.department);
    const sameUploadedDept = coversAllDepartments || uploadedDeptsMap.has(deptKey);

    if (sameUploadedDept) {
      diff.missingFromUpload.push({
        key,
        department: liveCls.department,
        program: liveCls.program,
        semester: liveCls.semester,
        section: liveCls.section,
        liveCount: liveRows.length
      });
      recordWarning({
        rowIndex: -1,
        rowNumber: 0,
        type: "missing_live_class",
        message: `Live class "${liveCls.department} / ${liveCls.program} ${liveCls.semester} ${liveCls.section}" (${liveRows.length} entries) is missing from this upload. It will be KEPT unless you tick it for removal.`
      });
    } else {
      if (!preservedByDept.has(deptKey)) {
        preservedByDept.set(deptKey, {
          department: liveCls.department,
          classes: 0,
          entries: 0
        });
      }
      const p = preservedByDept.get(deptKey);
      p.classes += 1;
      p.entries += liveRows.length;
    }
  }
  diff.preservedDepartments = Array.from(preservedByDept.values()).sort((a, b) =>
    a.department.localeCompare(b.department)
  );

  // Department summary counts
  const deptCounts = new Map();
  for (const cls of classMap.values()) {
    if (!deptCounts.has(cls.department)) {
      deptCounts.set(cls.department, { department: cls.department, classes: 0, entries: 0 });
    }
    const dc = deptCounts.get(cls.department);
    dc.classes++;
    dc.entries += cls.rows.length;
  }

  // Breakdown counts per Program, Semester, and Section (from accepted rows)
  const programCounts = new Map();
  const semesterCounts = new Map();
  const sectionCounts = new Map();

  for (const r of acceptedRows) {
    if (r.Program) {
      programCounts.set(r.Program, (programCounts.get(r.Program) || 0) + 1);
    }
    const semNum = parseInt(r.Semester, 10);
    if (Number.isFinite(semNum) && semNum >= 1 && semNum <= 12) {
      semesterCounts.set(semNum, (semesterCounts.get(semNum) || 0) + 1);
    }
    if (r.Section) {
      sectionCounts.set(r.Section, (sectionCounts.get(r.Section) || 0) + 1);
    }
  }

  const programClassCounts = new Map();
  for (const cls of classMap.values()) {
    const validInClass = cls.rows.some((r) => !rowErrors.has(r._rowIndex));
    if (validInClass) {
      programClassCounts.set(cls.program, (programClassCounts.get(cls.program) || 0) + 1);
    }
  }

  const byProgram = Array.from(programCounts.entries())
    .sort((a, b) => a[0].localeCompare(b[0]))
    .map(([program, count]) => ({
      program,
      count,
      classes: programClassCounts.get(program) || 0
    }));

  const bySemester = Array.from(semesterCounts.entries())
    .sort((a, b) => a[0] - b[0])
    .map(([semester, count]) => ({
      semester,
      label: ordinal(semester),
      count
    }));

  const sectionOrder = (sec) => {
    if (sec === "R") return "00_R";
    if (sec === "SS") return "10_SS";
    if (/^SS\d+$/.test(sec)) return `11_${sec.padStart(5, "0")}`;
    return `20_${sec}`;
  };
  const bySection = Array.from(sectionCounts.entries())
    .sort((a, b) => sectionOrder(a[0]).localeCompare(sectionOrder(b[0])))
    .map(([section, count]) => ({ section, count }));

  const groupedErrors = groupValidationErrors(errors);
  const tree = buildPreviewTree(Array.from(classMap.values()), diff, isExam);

  return {
    isValid: errors.length === 0,
    faculty,
    kind,
    rows: normalizedRows,
    classes: Array.from(classMap.values()).sort(sortClasses),
    totalClasses: classMap.size,
    totalEntries: normalizedRows.length,
    acceptedRows,
    rejectedRows,
    ungroupedRejectedRows,
    summary: {
      totalRowsRead: normalizedRows.length,
      skippedEmptyRows,
      acceptedRows: acceptedRows.length,
      rejectedRows: rejectedRows.length,
      byProgram,
      bySemester,
      bySection
    },
    errors,
    groupedErrors,
    warnings,
    rowErrors,
    rowWarnings,
    diff,
    uploadedDepartments: Array.from(uploadedDeptsMap.values()).sort(),
    departmentTotals: Array.from(deptCounts.values()).sort((a, b) => a.department.localeCompare(b.department)),
    tree
  };
}

function sortClasses(a, b) {
  return (
    a.department.localeCompare(b.department) ||
    a.program.localeCompare(b.program) ||
    a.semester - b.semester ||
    a.section.localeCompare(b.section)
  );
}

function buildPreviewTree(classes, diff, isExam) {
  const statusMap = new Map();
  for (const c of diff.added) statusMap.set(c.key, "added");
  for (const c of diff.changed) statusMap.set(c.key, "changed");
  for (const c of diff.unchanged) statusMap.set(c.key, "unchanged");

  const tree = new Map();
  for (const cls of classes) {
    if (!tree.has(cls.department)) tree.set(cls.department, new Map());
    const progMap = tree.get(cls.department);
    if (!progMap.has(cls.program)) progMap.set(cls.program, new Map());
    const semMap = progMap.get(cls.program);
    if (!semMap.has(cls.semester)) semMap.set(cls.semester, []);
    semMap.get(cls.semester).push({
      ...cls,
      status: statusMap.get(cls.key) || "added",
      rows: [...cls.rows].sort((a, b) => {
        if (isExam) {
          return a.Date.localeCompare(b.Date) || a.Start.localeCompare(b.Start);
        }
        return VALID_DAYS.indexOf(a.Day) - VALID_DAYS.indexOf(b.Day) || a.Start.localeCompare(b.Start);
      })
    });
  }
  return tree;
}

// --- Build Per-Faculty Firestore Payloads (exact schema already read by the Ordin Android app) ---

export function buildFacultyTimetablePayload(
  facultyId,
  validatedClasses,
  liveTimetableData,
  {
    removedClassKeys = [],
    nextVersion = null,
    sourceFileName = "",
    publishedBy = "",
    updatedAtMillis = Date.now()
  } = {}
) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  const versionStr = nextVersion || nextVersionString(liveTimetableData?.meta?.version, false);

  const removeSet = new Set(removedClassKeys);
  const liveMap = getLiveTimetableClassMap(liveTimetableData, faculty);
  const uploadMap = new Map(validatedClasses.map((c) => [c.key, c]));

  const combined = new Map();
  for (const [key, cls] of liveMap.entries()) {
    if (removeSet.has(key)) continue;
    if (uploadMap.has(key)) continue;
    combined.set(key, cls);
  }
  for (const [key, cls] of uploadMap.entries()) {
    const existingLegacyId = liveMap.get(key)?.legacyId || null;
    combined.set(key, {
      ...cls,
      legacyId: existingLegacyId,
      entries: cls.rows
    });
  }

  const usedIds = new Set();
  const daysSet = new Set();
  const slotsMap = new Map();
  const classesArr = [];
  const timetableObj = {};
  let totalLectures = 0;

  const sortedCombined = Array.from(combined.values()).sort(sortClasses);
  for (const cls of sortedCombined) {
    const id =
      cls.legacyId && !usedIds.has(cls.legacyId)
        ? cls.legacyId
        : makeClassId(faculty.id, cls.department, cls.program, cls.semester, cls.section, usedIds);
    usedIds.add(id);

    const progCode = deriveProgramCode(cls.program);
    classesArr.push({
      id,
      label: `${cls.program} ${ordinal(cls.semester)} ${cls.section}`.toUpperCase(),
      programCode: progCode,
      program: cls.programDisplay || cls.program,
      semester: cls.semester,
      shift: cls.shift || deriveShift(cls.section),
      section: cls.section,
      faculty: faculty.name,
      department: cls.department
    });

    const dayGrid = {};
    for (const r of cls.entries || []) {
      const day = cleanText(r.Day);
      if (!day) continue;
      daysSet.add(day);
      if (isValidTime(r.Start) && isValidTime(r.End)) {
        slotsMap.set(`${r.Start}-${r.End}`, { start: r.Start, end: r.End });
      }
      if (!dayGrid[day]) dayGrid[day] = [];
      const typeLower = cleanText(r.Type).toLowerCase() || "unspecified";
      const freqLower = cleanText(r.Frequency).toLowerCase() || "weekly";
      dayGrid[day].push({
        start: r.Start,
        end: r.End,
        subject: r["Course Title"],
        code: r["Course Code"] || null,
        type: typeLower,
        frequency: freqLower,
        teacher: r.Teacher || null,
        teacherKey: normalizeTeacherKey(r.Teacher),
        room: r.Room || null,
        note: r.Note || null,
        source: sourceFileName || null
      });
      totalLectures++;
    }
    for (const d of Object.keys(dayGrid)) {
      dayGrid[d].sort((a, b) => a.start.localeCompare(b.start));
    }
    timetableObj[id] = dayGrid;
  }

  const orderedDays = VALID_DAYS.filter((d) => daysSet.has(d));
  const finalDays =
    orderedDays.length > 0 ? orderedDays : ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday"];
  for (const cls of classesArr) {
    for (const d of finalDays) {
      if (!timetableObj[cls.id][d]) timetableObj[cls.id][d] = [];
    }
  }

  const timeSlots = Array.from(slotsMap.values()).sort((a, b) => a.start.localeCompare(b.start));
  const depts = [...new Set(classesArr.map((c) => c.department).filter(Boolean))];

  return {
    facultyId: faculty.id,
    facultyName: faculty.name,
    version: versionStr,
    updatedAtMillis,
    totalClasses: classesArr.length,
    totalLectures,
    sourceFileName: String(sourceFileName || "").slice(0, 200),
    publishedBy: String(publishedBy || "").slice(0, 120),
    timetableData: {
      meta: {
        version: versionStr,
        sheetName: `${faculty.name} Timetable (${versionStr})`,
        department: depts.length === 1 ? depts[0] : `${faculty.name} (${depts.length} departments)`,
        faculty: faculty.name,
        source: String(sourceFileName || "").slice(0, 200),
        note: null
      },
      timeSlots,
      days: finalDays,
      classes: classesArr,
      timetable: timetableObj
    }
  };
}

export function buildFacultyExamPayload(
  facultyId,
  validatedClasses,
  liveExamData,
  {
    removedClassKeys = [],
    nextVersion = null,
    numericVersion = null,
    examTitle = null,
    sourceFileName = "",
    publishedBy = "",
    classesContinueDuringExams = false,
    updatedAtMillis = Date.now()
  } = {}
) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  const verNum = numericVersion || nextNumericVersion(liveExamData);
  const versionStr = nextVersion || `Exam V${verNum}.0`;

  const removeSet = new Set(removedClassKeys);
  const liveMap = getLiveExamClassMap(liveExamData, faculty);
  const uploadMap = new Map(validatedClasses.map((c) => [c.key, c]));

  const combined = new Map();
  for (const [key, cls] of liveMap.entries()) {
    if (removeSet.has(key)) continue;
    if (uploadMap.has(key)) continue;
    combined.set(key, cls);
  }
  for (const [key, cls] of uploadMap.entries()) {
    combined.set(key, {
      ...cls,
      papers: cls.rows
    });
  }

  const classesArr = [];
  let totalPapers = 0;

  for (const cls of Array.from(combined.values()).sort(sortClasses)) {
    const rawPapers = cls.papers || [];
    const sortedPapers = [...rawPapers]
      .sort((a, b) => a.Date.localeCompare(b.Date) || a.Start.localeCompare(b.Start))
      .map((p) => {
        totalPapers++;
        return {
          date: p.Date,
          start: p.Start,
          end: p.End,
          code: p["Course Code"] || null,
          title: p["Course Title"],
          teacher: p.Teacher || null,
          room: p.Room || null,
          starred: normKeyPart(p.Starred) === "yes",
          note: p.Note || null,
          source: sourceFileName || null
        };
      });

    const roomCounts = new Map();
    for (const p of sortedPapers) {
      if (p.room) roomCounts.set(p.room, (roomCounts.get(p.room) || 0) + 1);
    }
    let defaultRoom = cls.room || null;
    if (!defaultRoom && roomCounts.size > 0) {
      defaultRoom = [...roomCounts.entries()].sort((a, b) => b[1] - a[1])[0][0];
    }

    classesArr.push({
      faculty: faculty.name,
      department: cls.department,
      program: cls.program,
      semester: `${ordinal(cls.semester)}`,
      section: cls.section,
      room: defaultRoom,
      papers: sortedPapers
    });
  }

  return {
    facultyId: faculty.id,
    facultyName: faculty.name,
    version: versionStr,
    updatedAtMillis,
    totalClasses: classesArr.length,
    totalPapers,
    sourceFileName: String(sourceFileName || "").slice(0, 200),
    publishedBy: String(publishedBy || "").slice(0, 120),
    classesContinueDuringExams: Boolean(classesContinueDuringExams),
    examData: {
      title: String(examTitle || `${faculty.name} Exam Date Sheet`).slice(0, 200),
      version: verNum,
      classes: classesArr
    }
  };
}

// Wrap existing legacy CS & IT timetable doc (/timetableVersions/latest) as Computing faculty doc
export function wrapLegacyTimetableAsComputing(legacyDoc) {
  if (!legacyDoc || !legacyDoc.timetableData) return null;
  const td = legacyDoc.timetableData;
  const computing = getFacultyById("computing");
  const deptName = computing.departments[0];
  const classes = (td.classes || []).map((c) => ({
    ...c,
    faculty: computing.name,
    department: deptName
  }));
  const totalLectures =
    typeof legacyDoc.totalLectures === "number"
      ? legacyDoc.totalLectures
      : Object.values(td.timetable || {}).reduce(
          (sum, dayMap) =>
            sum +
            Object.values(dayMap || {}).reduce(
              (ds, list) => ds + (Array.isArray(list) ? list.length : 0),
              0
            ),
          0
        );
  return {
    facultyId: "computing",
    facultyName: computing.name,
    version: legacyDoc.version || td.meta?.version || "V1.0",
    updatedAtMillis: legacyDoc.updatedAtMillis || Date.now(),
    totalClasses: legacyDoc.totalClasses || classes.length,
    totalLectures,
    sourceFileName: legacyDoc.sourceFileName || "",
    publishedBy: legacyDoc.publishedBy || "",
    timetableData: {
      ...td,
      meta: {
        ...(td.meta || {}),
        faculty: computing.name,
        department: deptName
      },
      classes
    }
  };
}

export function wrapLegacyExamAsComputing(legacyDoc) {
  if (!legacyDoc || !legacyDoc.examData) return null;
  const ed = legacyDoc.examData;
  const computing = getFacultyById("computing");
  const deptName = computing.departments[0];
  const classes = (ed.classes || []).map((c) => ({
    ...c,
    faculty: computing.name,
    department: c.department || deptName
  }));
  const totalPapers =
    typeof legacyDoc.totalPapers === "number"
      ? legacyDoc.totalPapers
      : classes.reduce((sum, c) => sum + (Array.isArray(c.papers) ? c.papers.length : 0), 0);
  return {
    facultyId: "computing",
    facultyName: computing.name,
    version: legacyDoc.version || `Exam V${ed.version || 1}.0`,
    updatedAtMillis: legacyDoc.updatedAtMillis || Date.now(),
    totalClasses: legacyDoc.totalClasses || classes.length,
    totalPapers,
    sourceFileName: legacyDoc.sourceFileName || "",
    publishedBy: legacyDoc.publishedBy || "",
    classesContinueDuringExams: Boolean(legacyDoc.classesContinueDuringExams),
    examData: {
      ...ed,
      classes
    }
  };
}

// --- Per-Class Listing & Single-Class Deletion (never touches other classes or faculties) ---

export function listPublishedClasses(facultyId, kind, liveDoc) {
  const faculty = getFacultyById(facultyId);
  if (!faculty || !liveDoc) return [];
  const isExam = kind === "exams";
  const classMap = isExam
    ? getLiveExamClassMap(liveDoc.examData, faculty)
    : getLiveTimetableClassMap(liveDoc.timetableData, faculty);

  const items = [];
  for (const cls of classMap.values()) {
    const entries = isExam ? cls.papers || [] : cls.entries || [];
    items.push({
      key: cls.key,
      facultyId: faculty.id,
      facultyName: faculty.name,
      department: cls.department,
      program: cls.program,
      semester: cls.semester,
      section: cls.section,
      entryCount: entries.length,
      entryUnit: isExam ? "papers" : "lectures"
    });
  }
  return items.sort(sortClasses);
}

export function deleteClassesFromTimetableDoc(
  facultyId,
  liveDoc,
  targetClassKeys,
  { publishedBy = "", updatedAtMillis = Date.now() } = {}
) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  if (!liveDoc || !liveDoc.timetableData) {
    throw new Error("No published timetable found for this faculty.");
  }

  const keys = [...new Set(Array.isArray(targetClassKeys) ? targetClassKeys : [targetClassKeys])].filter(Boolean);
  if (keys.length === 0) {
    throw new Error("Please select at least one class to delete.");
  }

  const liveMap = getLiveTimetableClassMap(liveDoc.timetableData, faculty);
  const deletedClasses = [];
  const deletedSnapshots = [];

  for (const key of keys) {
    const target = liveMap.get(key);
    if (!target) continue;
    deletedClasses.push({
      key: target.key,
      facultyId: faculty.id,
      facultyName: faculty.name,
      department: target.department,
      program: target.program,
      semester: target.semester,
      section: target.section,
      entryCount: (target.entries || []).length,
      entryUnit: "lectures"
    });
    deletedSnapshots.push({
      key: target.key,
      legacyId: target.legacyId || null,
      department: target.department,
      program: target.program,
      programDisplay: target.programDisplay || target.program,
      semester: target.semester,
      section: target.section,
      shift: target.shift || deriveShift(target.section),
      entries: target.entries || []
    });
  }

  if (deletedClasses.length === 0) {
    throw new Error("Selected classes were not found in the published timetable.");
  }

  const deletedAll = deletedClasses.length >= liveMap.size;
  if (deletedAll) {
    return {
      deletedClasses,
      deletedClass: deletedClasses[0],
      deletedSnapshots,
      deletedAll: true,
      nextPayload: null
    };
  }

  const nextPayload = buildFacultyTimetablePayload(facultyId, [], liveDoc.timetableData, {
    removedClassKeys: deletedClasses.map((c) => c.key),
    nextVersion: nextVersionString(liveDoc.version || liveDoc.timetableData?.meta?.version, false),
    sourceFileName: liveDoc.sourceFileName || "",
    publishedBy,
    updatedAtMillis
  });

  return {
    deletedClasses,
    deletedClass: deletedClasses[0],
    deletedSnapshots,
    deletedAll: false,
    nextPayload
  };
}

export function deleteClassFromTimetableDoc(
  facultyId,
  liveDoc,
  targetClassKey,
  options = {}
) {
  return deleteClassesFromTimetableDoc(facultyId, liveDoc, [targetClassKey], options);
}

export function deleteClassesFromExamDoc(
  facultyId,
  liveDoc,
  targetClassKeys,
  { publishedBy = "", updatedAtMillis = Date.now() } = {}
) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  if (!liveDoc || !liveDoc.examData) {
    throw new Error("No published exam date sheet found for this faculty.");
  }

  const keys = [...new Set(Array.isArray(targetClassKeys) ? targetClassKeys : [targetClassKeys])].filter(Boolean);
  if (keys.length === 0) {
    throw new Error("Please select at least one class to delete.");
  }

  const liveMap = getLiveExamClassMap(liveDoc.examData, faculty);
  const deletedClasses = [];
  const deletedSnapshots = [];

  for (const key of keys) {
    const target = liveMap.get(key);
    if (!target) continue;
    deletedClasses.push({
      key: target.key,
      facultyId: faculty.id,
      facultyName: faculty.name,
      department: target.department,
      program: target.program,
      semester: target.semester,
      section: target.section,
      entryCount: (target.papers || []).length,
      entryUnit: "papers"
    });
    deletedSnapshots.push({
      key: target.key,
      department: target.department,
      program: target.program,
      semester: target.semester,
      section: target.section,
      room: target.room || null,
      papers: target.papers || []
    });
  }

  if (deletedClasses.length === 0) {
    throw new Error("Selected classes were not found in the published exam date sheet.");
  }

  const deletedAll = deletedClasses.length >= liveMap.size;
  if (deletedAll) {
    return {
      deletedClasses,
      deletedClass: deletedClasses[0],
      deletedSnapshots,
      deletedAll: true,
      nextPayload: null
    };
  }

  const nextNum = nextNumericVersion(liveDoc.examData);
  const nextPayload = buildFacultyExamPayload(facultyId, [], liveDoc.examData, {
    removedClassKeys: deletedClasses.map((c) => c.key),
    nextVersion: `Exam V${nextNum}.0`,
    numericVersion: nextNum,
    examTitle: liveDoc.examData?.title || `${faculty.name} Exam Date Sheet`,
    sourceFileName: liveDoc.sourceFileName || "",
    publishedBy,
    classesContinueDuringExams: Boolean(liveDoc.classesContinueDuringExams),
    updatedAtMillis
  });

  return {
    deletedClasses,
    deletedClass: deletedClasses[0],
    deletedSnapshots,
    deletedAll: false,
    nextPayload
  };
}

export function deleteClassFromExamDoc(
  facultyId,
  liveDoc,
  targetClassKey,
  options = {}
) {
  return deleteClassesFromExamDoc(facultyId, liveDoc, [targetClassKey], options);
}

export function restoreDeletedClassesToTimetableDoc(
  facultyId,
  liveDoc,
  deletedSnapshots,
  { publishedBy = "", updatedAtMillis = Date.now() } = {}
) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  const snapshots = Array.isArray(deletedSnapshots) ? deletedSnapshots : [];
  if (snapshots.length === 0) {
    throw new Error("No deleted classes found in this backup.");
  }

  const restoredClasses = snapshots.map((snap) => ({
    key: snap.key || makeClassKey(snap.department, snap.program, snap.semester, snap.section),
    department: snap.department,
    program: snap.program,
    programDisplay: snap.programDisplay || snap.program,
    semester: Number(snap.semester) || 1,
    section: snap.section || "R",
    shift: snap.shift || deriveShift(snap.section || "R"),
    rows: Array.isArray(snap.entries) ? snap.entries : []
  }));

  return buildFacultyTimetablePayload(facultyId, restoredClasses, liveDoc?.timetableData || null, {
    removedClassKeys: [],
    nextVersion: nextVersionString(liveDoc?.version || liveDoc?.timetableData?.meta?.version, false),
    sourceFileName: liveDoc?.sourceFileName || "Restored from Trash",
    publishedBy,
    updatedAtMillis
  });
}

export function restoreDeletedClassesToExamDoc(
  facultyId,
  liveDoc,
  deletedSnapshots,
  { publishedBy = "", updatedAtMillis = Date.now() } = {}
) {
  const faculty = getFacultyById(facultyId);
  if (!faculty) throw new Error(`Unknown faculty: ${facultyId}`);
  const snapshots = Array.isArray(deletedSnapshots) ? deletedSnapshots : [];
  if (snapshots.length === 0) {
    throw new Error("No deleted exam classes found in this backup.");
  }

  const restoredClasses = snapshots.map((snap) => ({
    key: snap.key || makeClassKey(snap.department, snap.program, snap.semester, snap.section),
    department: snap.department,
    program: snap.program,
    semester: Number(snap.semester) || 1,
    section: snap.section || "R",
    room: snap.room || null,
    rows: Array.isArray(snap.papers) ? snap.papers : []
  }));

  const nextNum = nextNumericVersion(liveDoc?.examData || null);
  return buildFacultyExamPayload(facultyId, restoredClasses, liveDoc?.examData || null, {
    removedClassKeys: [],
    nextVersion: `Exam V${nextNum}.0`,
    numericVersion: nextNum,
    examTitle: liveDoc?.examData?.title || `${faculty.name} Exam Date Sheet`,
    sourceFileName: liveDoc?.sourceFileName || "Restored from Trash",
    publishedBy,
    classesContinueDuringExams: Boolean(liveDoc?.classesContinueDuringExams),
    updatedAtMillis
  });
}


