import { test } from "node:test";
import assert from "node:assert/strict";
import {
  validateHolidayInput,
  findOverlappingExamPapers,
  splitUpcomingAndPastHolidays,
  formatHolidayDateSummary,
  formatHolidayScopeLabel
} from "./holidays.js";

test("One-day holiday and date-range holiday validation, rejecting To < From", () => {
  const single = validateHolidayInput({
    title: "  Kashmir   Day ",
    dateMode: "single",
    startDate: "2027-02-05",
    scopeType: "university"
  });
  assert.equal(single.ok, true);
  assert.equal(single.value.title, "Kashmir Day");
  assert.equal(single.value.startDate, "2027-02-05");
  assert.equal(single.value.endDate, "2027-02-05");
  assert.equal(single.value.scopeType, "university");

  const range = validateHolidayInput({
    title: "Eid Holidays",
    dateMode: "range",
    startDate: "2027-03-10",
    endDate: "2027-03-12",
    scopeType: "faculty",
    facultyId: "computing"
  });
  assert.equal(range.ok, true);
  assert.equal(range.value.startDate, "2027-03-10");
  assert.equal(range.value.endDate, "2027-03-12");
  assert.equal(range.value.facultyId, "computing");
  assert.equal(range.value.facultyName, "Computing");
  assert.match(formatHolidayDateSummary("2027-03-10", "2027-03-12"), /3 days, inclusive/);

  // Reject To < From
  const invalidRange = validateHolidayInput({
    title: "Bad Range",
    dateMode: "range",
    startDate: "2027-03-12",
    endDate: "2027-03-10",
    scopeType: "university"
  });
  assert.equal(invalidRange.ok, false);
  assert.match(invalidRange.error, /earlier than the From date/i);
});

test("All four scopes validate and format correctly", () => {
  const univ = validateHolidayInput({
    title: "Pakistan Day",
    dateMode: "single",
    startDate: "2027-03-23",
    scopeType: "university"
  });
  assert.equal(univ.ok, true);
  assert.equal(formatHolidayScopeLabel(univ.value), "Whole university");

  const fac = validateHolidayInput({
    title: "Sciences Exhibition",
    dateMode: "single",
    startDate: "2027-04-01",
    scopeType: "faculty",
    facultyId: "sciences"
  });
  assert.equal(fac.ok, true);
  assert.equal(formatHolidayScopeLabel(fac.value), "Faculty: Sciences");

  const dept = validateHolidayInput({
    title: "Chemistry Lab Maintenance",
    dateMode: "range",
    startDate: "2027-04-02",
    endDate: "2027-04-03",
    scopeType: "department",
    facultyId: "sciences",
    department: "Chemistry"
  });
  assert.equal(dept.ok, true);
  assert.equal(formatHolidayScopeLabel(dept.value), "Department: Chemistry (Sciences)");

  const prog = validateHolidayInput({
    title: "BSAI Seminar",
    dateMode: "single",
    startDate: "2027-04-05",
    scopeType: "program",
    facultyId: "computing",
    department: "Computer Science & Information Technology",
    program: "BSAI"
  });
  assert.equal(prog.ok, true);
  assert.equal(formatHolidayScopeLabel(prog.value), "Program: BSAI (Computing)");
});

test("Exam overlap detection respects date range and all four scopes", () => {
  const examDocs = {
    computing: {
      examData: {
        title: "Computing Exams",
        version: 1,
        classes: [
          {
            department: "Computer Science & Information Technology",
            program: "BSAI",
            semester: "1st",
            section: "R",
            papers: [
              { date: "2026-12-28", start: "09:00", end: "11:00", code: "COMP-5101", title: "Programming Fundamentals" }
            ]
          },
          {
            department: "Computer Science & Information Technology",
            program: "BSCS",
            semester: "1st",
            section: "R",
            papers: [
              { date: "2026-12-28", start: "09:00", end: "11:00", code: "COMP-5101", title: "Programming Fundamentals" }
            ]
          }
        ]
      }
    },
    sciences: {
      examData: {
        title: "Sciences Exams",
        version: 1,
        classes: [
          {
            department: "Chemistry",
            program: "BS Chemistry",
            semester: "1st",
            section: "R",
            papers: [
              { date: "2026-12-29", start: "09:00", end: "11:00", code: "CHEM-101", title: "Organic Chemistry" }
            ]
          },
          {
            department: "Physics",
            program: "BS Physics",
            semester: "1st",
            section: "R",
            papers: [
              { date: "2026-12-29", start: "09:00", end: "11:00", code: "PHYS-101", title: "Mechanics" }
            ]
          }
        ]
      }
    }
  };

  // Whole university across 28..29 Dec catches all 4 papers
  const univOverlaps = findOverlappingExamPapers(
    { startDate: "2026-12-28", endDate: "2026-12-29", scopeType: "university" },
    examDocs
  );
  assert.equal(univOverlaps.length, 4);

  // Faculty: Computing only catches BSAI + BSCS
  const facOverlaps = findOverlappingExamPapers(
    { startDate: "2026-12-28", endDate: "2026-12-29", scopeType: "faculty", facultyId: "computing" },
    examDocs
  );
  assert.equal(facOverlaps.length, 2);

  // Department: Chemistry in Sciences only catches Organic Chemistry
  const deptOverlaps = findOverlappingExamPapers(
    { startDate: "2026-12-28", endDate: "2026-12-29", scopeType: "department", facultyId: "sciences", department: "Chemistry" },
    examDocs
  );
  assert.equal(deptOverlaps.length, 1);
  assert.equal(deptOverlaps[0].code, "CHEM-101");

  // Program: BSAI in Computing only catches BSAI paper
  const progOverlaps = findOverlappingExamPapers(
    { startDate: "2026-12-28", endDate: "2026-12-29", scopeType: "program", facultyId: "computing", program: "BSAI" },
    examDocs
  );
  assert.equal(progOverlaps.length, 1);
  assert.equal(progOverlaps[0].program, "BSAI");
});

test("Upcoming and past holiday splitting", () => {
  const { upcoming, past } = splitUpcomingAndPastHolidays(
    [
      { id: "1", title: "Past Holiday", startDate: "2026-12-10", endDate: "2026-12-11" },
      { id: "2", title: "Active Range", startDate: "2026-12-23", endDate: "2026-12-25" },
      { id: "3", title: "Future Day", startDate: "2027-02-05", endDate: "2027-02-05" }
    ],
    "2026-12-24"
  );
  assert.deepEqual(upcoming.map((h) => h.id), ["2", "3"]);
  assert.deepEqual(past.map((h) => h.id), ["1"]);
});
