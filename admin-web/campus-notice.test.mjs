import test from "node:test";
import assert from "node:assert/strict";

import {
  validateCampusNoticeInput,
  isCampusNoticeVisibleOnDate,
  buildAdminWidgetPreviewModel,
  listPreviewClassesForFaculty
} from "./campus-notice.js";

test("validateCampusNoticeInput enforces text, length, scope, and optional expiry date", () => {
  assert.equal(validateCampusNoticeInput({ text: "   ", scopeType: "university" }).ok, false);
  assert.equal(validateCampusNoticeInput({ text: "x".repeat(141), scopeType: "university" }).ok, false);
  assert.equal(validateCampusNoticeInput({ text: "Valid notice", scopeType: "faculty", facultyId: "" }).ok, false);
  assert.equal(
    validateCampusNoticeInput({ text: "Valid notice", scopeType: "university", expiresOn: "2026-02-30" }).ok,
    false
  );

  const okUni = validateCampusNoticeInput({
    text: "  Friday classes end at 12:30 PM  ",
    scopeType: "university",
    expiresOn: "2026-05-15"
  });
  assert.equal(okUni.ok, true);
  assert.equal(okUni.value.text, "Friday classes end at 12:30 PM");
  assert.equal(okUni.value.scopeType, "university");
  assert.equal(okUni.value.facultyId, null);
  assert.equal(okUni.value.expiresOn, "2026-05-15");

  const okFac = validateCampusNoticeInput({
    text: "Computing lab block moves to R-204",
    scopeType: "faculty",
    facultyId: "computing"
  });
  assert.equal(okFac.ok, true);
  assert.equal(okFac.value.facultyId, "computing");
  assert.equal(okFac.value.facultyName, "Computing");
});

test("isCampusNoticeVisibleOnDate respects expiry inclusive date and faculty scope", () => {
  const notice = {
    active: true,
    text: "Lab power maintenance",
    scopeType: "faculty",
    facultyId: "computing",
    expiresOn: "2026-05-10"
  };

  assert.equal(isCampusNoticeVisibleOnDate(notice, "2026-05-10", "computing"), true);
  assert.equal(isCampusNoticeVisibleOnDate(notice, "2026-05-11", "computing"), false);
  assert.equal(isCampusNoticeVisibleOnDate(notice, "2026-05-10", "sciences"), false);

  const uniNotice = { active: true, text: "Campus open", scopeType: "university", expiresOn: null };
  assert.equal(isCampusNoticeVisibleOnDate(uniNotice, "2026-05-10", "sciences"), true);
});

test("buildAdminWidgetPreviewModel handles live lecture, holiday, exam precedence, and campus notice", () => {
  const classInfo = {
    key: "BSCS-1-R",
    label: "BSCS 1ST R",
    department: "Computer Science & Information Technology",
    programCode: "BSCS",
    programName: "BS Computer Science",
    semester: 1,
    section: "R",
    timetableClassId: "BSCS-1-R"
  };

  const timetableDoc = {
    timetableData: {
      classes: [
        {
          id: "BSCS-1-R",
          label: "BSCS 1ST R",
          department: "Computer Science & Information Technology",
          programCode: "BSCS",
          program: "BS Computer Science",
          semester: 1,
          section: "R"
        }
      ],
      timetable: {
        "BSCS-1-R": {
          Monday: [
            { subject: "Programming Fundamentals", start: "08:00", end: "10:00", room: "R110", teacher: "Mr. Ali" },
            { subject: "Calculus", start: "10:30", end: "12:00", room: "R112", teacher: "Dr. Sara" }
          ]
        }
      }
    }
  };

  const notice = {
    active: true,
    text: "Bring student ID card today",
    scopeType: "university",
    expiresOn: "2026-05-20"
  };

  // 1. Live class on Monday 08:40 (520 min)
  const live = buildAdminWidgetPreviewModel({
    facultyId: "computing",
    classInfo,
    timetableDoc,
    notice,
    nowDateKey: "2026-05-04", // Monday
    nowMinutes: 8 * 60 + 40
  });
  assert.equal(live.badge, "NOW");
  assert.equal(live.isHeroHighlighted, true);
  assert.equal(live.heroTitle, "Programming Fundamentals");
  assert.equal(live.noticeText, "Bring student ID card today");
  assert.equal(live.upcomingRows.length, 1);
  assert.equal(live.upcomingRows[0].title, "Calculus");

  // 2. Holiday suppresses NOW card and lectures
  const holidays = [
    {
      id: "h1",
      title: "Labour Day",
      startDate: "2026-05-04",
      endDate: "2026-05-04",
      scopeType: "university"
    }
  ];
  const holidayPreview = buildAdminWidgetPreviewModel({
    facultyId: "computing",
    classInfo,
    timetableDoc,
    holidays,
    notice,
    nowDateKey: "2026-05-04",
    nowMinutes: 8 * 60 + 40
  });
  assert.equal(holidayPreview.badge, "HOLIDAY");
  assert.equal(holidayPreview.heroTitle, "Labour Day");
  assert.equal(holidayPreview.upcomingRows.length, 0);

  // 3. Exam paper takes precedence even on a holiday
  const examDoc = {
    examData: {
      classes: [
        {
          program: "BSCS",
          semester: "1st",
          section: "R",
          department: "Computer Science & Information Technology",
          papers: [
            { date: "2026-05-04", start: "09:00", end: "11:00", title: "Programming Fundamentals", code: "COMP-101", room: "Hall A" },
            { date: "2026-05-06", start: "09:00", end: "11:00", title: "Discrete Structures", code: "COMP-102", room: "Hall B" }
          ]
        }
      ]
    }
  };
  const examPreview = buildAdminWidgetPreviewModel({
    facultyId: "computing",
    classInfo,
    timetableDoc,
    examDoc,
    holidays,
    notice,
    nowDateKey: "2026-05-04",
    nowMinutes: 8 * 60 + 30
  });
  assert.equal(examPreview.badge, "EXAM");
  assert.equal(examPreview.isHeroHighlighted, true);
  assert.equal(examPreview.heroTitle, "Programming Fundamentals");
  assert.equal(examPreview.upcomingRows.length, 1);
  assert.equal(examPreview.upcomingRows[0].title, "Discrete Structures");

  // 4. listPreviewClassesForFaculty collects published classes
  const classes = listPreviewClassesForFaculty("computing", { computing: timetableDoc }, { computing: examDoc });
  assert.equal(classes.length, 1);
  assert.equal(classes[0].label, "BSCS 1ST R");
});
