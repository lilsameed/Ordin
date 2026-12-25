import test from "node:test";
import assert from "node:assert/strict";

import {
  createLoginAttemptTracker,
  validateUploadFileMeta,
  isTrashItemRecoverable,
  formatTrashDaysLeft
} from "./admin-auth.js";

import {
  validateFacultyRows,
  buildFacultyTimetablePayload,
  buildFacultyExamPayload,
  deleteClassesFromTimetableDoc,
  deleteClassesFromExamDoc,
  restoreDeletedClassesToTimetableDoc,
  restoreDeletedClassesToExamDoc,
  listPublishedClasses
} from "./faculty-engine.js";

import {
  getInitials,
  filterInboxMessages,
  countUnreadInboxMessages,
  formatInboxPreview,
  formatInboxBadgeCount,
  getAuditActionMeta
} from "./inbox-utils.js";

const SAMPLE_TIMETABLE_ROWS = [
  {
    Faculty: "Computing",
    Department: "Computer Science & Information Technology",
    Program: "BSAI",
    Semester: "1",
    Section: "R",
    Day: "Monday",
    Start: "08:00",
    End: "09:30",
    "Course Code": "COMP-5101",
    "Course Title": "Programming Fundamentals",
    Teacher: "Mr. Jahanzaib Ali Khan",
    Room: "R18",
    Type: "Lecture",
    Frequency: "Weekly",
    Note: ""
  },
  {
    Faculty: "Computing",
    Department: "Computer Science & Information Technology",
    Program: "BSCS",
    Semester: "3",
    Section: "R",
    Day: "Tuesday",
    Start: "10:00",
    End: "11:30",
    "Course Code": "COMP-5202",
    "Course Title": "Data Structures",
    Teacher: "Dr. Sana Tariq",
    Room: "R20",
    Type: "Lecture",
    Frequency: "Weekly",
    Note: ""
  },
  {
    Faculty: "Computing",
    Department: "Computer Science & Information Technology",
    Program: "BSIT",
    Semester: "5",
    Section: "SS",
    Day: "Wednesday",
    Start: "13:30",
    End: "15:00",
    "Course Code": "IT-6101",
    "Course Title": "Network Security",
    Teacher: "Mr. Bilal Ahmed",
    Room: "CL2",
    Type: "Lab",
    Frequency: "Weekly",
    Note: ""
  }
];

const SAMPLE_EXAM_ROWS = [
  {
    Faculty: "Computing",
    Department: "Computer Science & Information Technology",
    Program: "BSAI",
    Semester: "1",
    Section: "R",
    Date: "2026-06-08",
    Start: "09:00",
    End: "11:00",
    "Course Code": "GENR-5103",
    "Course Title": "Functional English",
    Teacher: "Ms. Saman Ayesha",
    Room: "R110",
    Starred: "No",
    Note: ""
  },
  {
    Faculty: "Computing",
    Department: "Computer Science & Information Technology",
    Program: "BSCS",
    Semester: "3",
    Section: "R",
    Date: "2026-06-09",
    Start: "09:00",
    End: "11:00",
    "Course Code": "COMP-5202",
    "Course Title": "Data Structures",
    Teacher: "Dr. Sana Tariq",
    Room: "R112",
    Starred: "Yes",
    Note: "Bring calculator"
  }
];

test("createLoginAttemptTracker enforces progressive lockout after 5 failures and resets on success", () => {
  const tracker = createLoginAttemptTracker({
    maxAttempts: 5,
    baseLockoutMs: 60_000,
    maxLockoutMs: 300_000
  });
  let now = 1_000_000;

  for (let i = 1; i <= 4; i++) {
    const res = tracker.recordFailure(now);
    assert.equal(res.locked, false);
    assert.equal(res.failedCount, i);
    assert.equal(res.remainingAttempts, 5 - i);
  }

  const fifth = tracker.recordFailure(now);
  assert.equal(fifth.locked, true);
  assert.equal(fifth.remainingMs, 60_000);
  assert.equal(tracker.isLocked(now + 10_000), true);
  assert.equal(tracker.getLockoutRemainingMs(now + 10_000), 50_000);
  assert.equal(tracker.isLocked(now + 60_001), false);

  // Second lockout doubles duration to 120s
  now += 61_000;
  for (let i = 0; i < 4; i++) tracker.recordFailure(now);
  const secondLockout = tracker.recordFailure(now);
  assert.equal(secondLockout.locked, true);
  assert.equal(secondLockout.remainingMs, 120_000);

  // Successful sign-in clears all counters and lockout
  tracker.recordSuccess();
  assert.equal(tracker.isLocked(now), false);
  assert.equal(tracker.getFailedCount(), 0);
});

test("validateUploadFileMeta accepts valid spreadsheets and blocks unsafe/oversized files", () => {
  assert.equal(
    validateUploadFileMeta({ name: "Fall_2026_Timetable.xlsx", size: 51200, type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" }).valid,
    true
  );
  assert.equal(
    validateUploadFileMeta({ name: "exams.csv", size: 2048, type: "text/csv" }).valid,
    true
  );
  assert.equal(validateUploadFileMeta({ name: "malware.exe", size: 1024, type: "application/x-msdownload" }).valid, false);
  assert.equal(validateUploadFileMeta({ name: "page.html", size: 1024, type: "text/html" }).valid, false);
  assert.equal(validateUploadFileMeta({ name: "empty.xlsx", size: 0, type: "" }).valid, false);
  assert.equal(validateUploadFileMeta({ name: "huge.xlsx", size: 11 * 1024 * 1024, type: "" }).valid, false);
  assert.equal(validateUploadFileMeta({ name: "spoofed.csv", size: 1024, type: "text/html" }).valid, false);
  assert.equal(validateUploadFileMeta({ name: "bad<name>.csv", size: 1024, type: "text/csv" }).valid, false);
});

test("bulk delete & 30-day trash restore work for both partial selection and Delete all on Timetable", () => {
  const validated = validateFacultyRows(SAMPLE_TIMETABLE_ROWS, "computing", "timetable");
  assert.equal(validated.isValid, true);
  const liveDoc = buildFacultyTimetablePayload("computing", validated.classes, null, {
    publishedBy: "owner",
    updatedAtMillis: 10_000
  });
  const listed = listPublishedClasses("computing", "timetable", liveDoc);
  assert.equal(listed.length, 3);

  // Partial bulk delete (2 of 3 classes)
  const partialRes = deleteClassesFromTimetableDoc(
    "computing",
    liveDoc,
    [listed[0].key, listed[1].key],
    { publishedBy: "subadmin", updatedAtMillis: 20_000 }
  );
  assert.equal(partialRes.deletedAll, false);
  assert.equal(partialRes.deletedClasses.length, 2);
  assert.equal(partialRes.deletedSnapshots.length, 2);
  assert.equal(partialRes.nextPayload.totalClasses, 1);

  // Restore the 2 deleted classes onto the remaining live doc
  const restoredPartial = restoreDeletedClassesToTimetableDoc(
    "computing",
    partialRes.nextPayload,
    partialRes.deletedSnapshots,
    { publishedBy: "owner", updatedAtMillis: 30_000 }
  );
  assert.equal(restoredPartial.totalClasses, 3);
  assert.equal(restoredPartial.totalLectures, 3);

  // Delete ALL classes
  const allRes = deleteClassesFromTimetableDoc(
    "computing",
    restoredPartial,
    listed.map((c) => c.key),
    { publishedBy: "owner", updatedAtMillis: 40_000 }
  );
  assert.equal(allRes.deletedAll, true);
  assert.equal(allRes.nextPayload, null);
  assert.equal(allRes.deletedSnapshots.length, 3);

  // Restore ALL classes onto an empty (null) faculty doc
  const restoredAll = restoreDeletedClassesToTimetableDoc(
    "computing",
    null,
    allRes.deletedSnapshots,
    { publishedBy: "owner", updatedAtMillis: 50_000 }
  );
  assert.equal(restoredAll.totalClasses, 3);
  assert.equal(restoredAll.totalLectures, 3);
});

test("bulk delete & 30-day trash restore work on Exam Date Sheet", () => {
  const validated = validateFacultyRows(SAMPLE_EXAM_ROWS, "computing", "exams");
  assert.equal(validated.isValid, true);
  const liveExam = buildFacultyExamPayload("computing", validated.classes, null, {
    publishedBy: "owner",
    updatedAtMillis: 10_000
  });
  const listed = listPublishedClasses("computing", "exams", liveExam);
  assert.equal(listed.length, 2);

  // Delete all exam classes
  const allRes = deleteClassesFromExamDoc(
    "computing",
    liveExam,
    listed.map((c) => c.key),
    { publishedBy: "owner", updatedAtMillis: 20_000 }
  );
  assert.equal(allRes.deletedAll, true);
  assert.equal(allRes.nextPayload, null);
  assert.equal(allRes.deletedSnapshots.length, 2);

  // Restore onto empty exam doc
  const restored = restoreDeletedClassesToExamDoc("computing", null, allRes.deletedSnapshots, {
    publishedBy: "owner",
    updatedAtMillis: 30_000
  });
  assert.equal(restored.totalClasses, 2);
  assert.equal(restored.totalPapers, 2);
});

test("30-day trash retention helpers distinguish recoverable vs expired backups", () => {
  const now = 1_700_000_000_000;
  const dayMs = 24 * 60 * 60 * 1000;
  assert.equal(isTrashItemRecoverable({ expiresAtMillis: now + 30 * dayMs }, now), true);
  assert.equal(isTrashItemRecoverable({ expiresAtMillis: now - 1 }, now), false);
  assert.equal(formatTrashDaysLeft(now + 15 * dayMs, now), "15 days left");
  assert.equal(formatTrashDaysLeft(now + 12 * 60 * 60 * 1000, now), "1 day left");
  assert.equal(formatTrashDaysLeft(now - 5000, now), "Expired");
});

test("inbox-utils filters, counts unread, formats previews/badges, and extracts initials", () => {
  const messages = [
    {
      id: "m1",
      senderName: "Ali Hassan",
      senderEmail: "ali@example.com",
      userClass: "BSAI 1st R",
      category: "Timetable Issue",
      subject: "Wrong room on Tuesday",
      message: "Programming Fundamentals shows R18 instead of Lab 3.",
      read: false
    },
    {
      id: "m2",
      senderName: "Sara Khan",
      senderEmail: "sara@example.com",
      userClass: "BSCS 3rd R",
      category: "Feature Suggestion",
      subject: "Dark mode widget",
      message: "Thanks for adding the home screen widget!",
      read: true
    }
  ];

  assert.equal(countUnreadInboxMessages(messages), 1);
  assert.equal(filterInboxMessages(messages, { filter: "unread" }).length, 1);
  assert.equal(filterInboxMessages(messages, { filter: "read" }).length, 1);
  assert.equal(filterInboxMessages(messages, { query: "Lab 3" }).length, 1);
  assert.equal(filterInboxMessages(messages, { query: "BSCS" })[0].id, "m2");
  assert.equal(formatInboxBadgeCount(0), "");
  assert.equal(formatInboxBadgeCount(7), "7");
  assert.equal(formatInboxBadgeCount(120), "99+");
  assert.equal(getInitials("Ali Hassan", "ali"), "AH");
  assert.equal(getInitials("", "owner"), "OW");
  assert.ok(formatInboxPreview("A".repeat(150), 40).endsWith("…"));
  assert.equal(getAuditActionMeta("publish").label, "Published");
});
