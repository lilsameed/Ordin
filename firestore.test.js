const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_AUTH_DOMAIN = "admin.ordin.local";

const OWNER_UID = "owner_uid_1";
const OWNER_USERNAME = "sameed.owner";
const GOOGLE_OWNER_UID = "google_owner_uid_9";
const MISMATCHED_USERNAME_UID = "mismatch_uid_8";
const SUBADMIN_UID = "subadmin_uid_2";
const SUBADMIN_USERNAME = "faculty_sub";
const LEGACY_ADMIN_UID = "legacy_admin_uid_6";
const LEGACY_ADMIN_USERNAME = "legacy_admin";
const DISABLED_SUBADMIN_UID = "disabled_subadmin_uid_3";
const DISABLED_SUBADMIN_USERNAME = "disabled_sub";
const STUDENT_UID = "student_uid_4";
const OTHER_UID = "other_uid_5";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function adminAuthContext(uid, username) {
  return testEnv
    .authenticatedContext(uid, {
      email: `${username}@${ADMIN_AUTH_DOMAIN}`,
      firebase: { sign_in_provider: "password" }
    })
    .firestore();
}

function googleAuthContext(uid, email) {
  return testEnv
    .authenticatedContext(uid, {
      email,
      firebase: { sign_in_provider: "google.com" }
    })
    .firestore();
}

async function seedAdmins() {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("admins").doc(OWNER_UID).set({
      username: OWNER_USERNAME,
      name: "Ordin Owner",
      role: "owner",
      active: true
    });
    // Even if a Google user somehow had an admins doc, Google sign-in must NEVER get admin access
    await db.collection("admins").doc(GOOGLE_OWNER_UID).set({
      username: "google_impostor",
      name: "Google Account",
      role: "owner",
      active: true
    });
    await db.collection("admins").doc(MISMATCHED_USERNAME_UID).set({
      username: "expected_user",
      name: "Mismatched User",
      role: "subadmin",
      active: true
    });
    await db.collection("admins").doc(SUBADMIN_UID).set({
      username: SUBADMIN_USERNAME,
      name: "Faculty Sub Admin",
      role: "subadmin",
      active: true
    });
    await db.collection("admins").doc(LEGACY_ADMIN_UID).set({
      username: LEGACY_ADMIN_USERNAME,
      name: "Legacy Admin",
      role: "admin",
      active: true
    });
    await db.collection("admins").doc(DISABLED_SUBADMIN_UID).set({
      username: DISABLED_SUBADMIN_USERNAME,
      name: "Disabled Sub Admin",
      role: "subadmin",
      active: false
    });
  });
}

function validHolidayPayload(overrides = {}) {
  const now = Date.now();
  return {
    title: "Kashmir Day",
    startDate: "2027-02-05",
    endDate: "2027-02-05",
    scopeType: "university",
    facultyId: null,
    facultyName: null,
    department: null,
    program: null,
    createdByName: "Faculty Sub Admin",
    createdByUid: SUBADMIN_UID,
    updatedByName: "Faculty Sub Admin",
    updatedByUid: SUBADMIN_UID,
    createdAtMillis: now,
    updatedAtMillis: now,
    ...overrides
  };
}

function validTimetablePayload(version = "V1.7", facultyId = "computing") {
  return {
    facultyId,
    facultyName: "Computing",
    version,
    updatedAtMillis: Date.now(),
    totalClasses: 1,
    totalLectures: 1,
    sourceFileName: "TT_DCSIT_FALL_2026_V_1_7.xlsx",
    publishedBy: "Faculty Sub Admin",
    timetableData: {
      meta: {
        version,
        sheetName: `Timetable Fall 2026 (${version})`,
        department: "Computer Science & Information Technology",
        source: "TT_DCSIT_FALL_2026_V_1_7.xlsx",
        note: null
      },
      timeSlots: [{ start: "08:00", end: "10:00" }],
      days: ["Monday"],
      classes: [
        {
          id: "BSCS-1-R",
          label: "BSCS 1ST R",
          programCode: "BSCS",
          program: "BSCS",
          semester: 1,
          shift: "regular",
          section: "R"
        }
      ],
      timetable: {
        "BSCS-1-R": {
          Monday: [
            {
              start: "08:00",
              end: "10:00",
              subject: "Programming Fundamentals",
              code: "COMP-5101",
              type: "lecture",
              teacher: "Mr. Jahanzaib Ali Khan",
              teacherKey: "mr jahanzaib ali khan",
              room: "R110"
            }
          ]
        }
      }
    }
  };
}

function validExamPayload(version = "Exam V1.0", numericVersion = 1, facultyId = "computing") {
  return {
    facultyId,
    facultyName: "Computing",
    version,
    updatedAtMillis: Date.now(),
    totalClasses: 1,
    totalPapers: 1,
    sourceFileName: "Fall_2026_Computing_Datesheet.xlsx",
    publishedBy: "Faculty Sub Admin",
    classesContinueDuringExams: false,
    examData: {
      title: "Computing Exam Date Sheet",
      version: numericVersion,
      classes: [
        {
          program: "BSAI",
          semester: "1st",
          section: "R",
          room: "R110",
          papers: [
            {
              date: "2026-12-28",
              start: "09:00",
              end: "11:00",
              code: "COMP-5101",
              title: "Programming Fundamentals",
              teacher: "Mr. Jahanzaib Ali Khan",
              starred: false
            }
          ]
        }
      ]
    }
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort
    }
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("1. Students (Google accounts) and guests can ONLY read live timetables, exams, and holidays; cannot write, delete, or read history/admins", async () => {
  await seedAdmins();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("timetableFaculties").doc("computing").set(validTimetablePayload("V1.0"));
    await db.collection("timetableFaculties").doc("computing").collection("versions").doc("v_1").set(validTimetablePayload("V1.0"));
    await db.collection("examFaculties").doc("computing").set(validExamPayload("Exam V1.0", 1));
    await db.collection("examFaculties").doc("computing").collection("versions").doc("e_1").set(validExamPayload("Exam V1.0", 1));
    await db.collection("holidays").doc("hol_1").set(validHolidayPayload());
  });

  const guestDb = testEnv.unauthenticatedContext().firestore();
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");

  for (const db of [guestDb, studentDb]) {
    await assertSucceeds(db.collection("timetableFaculties").doc("computing").get());
    await assertSucceeds(db.collection("examFaculties").doc("computing").get());
    await assertSucceeds(db.collection("holidays").get());
    await assertSucceeds(db.collection("holidays").doc("hol_1").get());

    await assertFails(db.collection("timetableFaculties").doc("computing").set(validTimetablePayload("Hacked")));
    await assertFails(db.collection("timetableFaculties").doc("computing").delete());
    await assertFails(db.collection("examFaculties").doc("computing").set(validExamPayload("Hacked", 9)));
    await assertFails(db.collection("holidays").doc("hol_new").set(validHolidayPayload()));
    await assertFails(db.collection("holidays").doc("hol_1").delete());

    await assertFails(db.collection("timetableFaculties").doc("computing").collection("versions").get());
    await assertFails(db.collection("examFaculties").doc("computing").collection("versions").get());

    await assertFails(db.collection("admins").get());
    await assertFails(db.collection("admins").doc(OWNER_UID).get());
    await assertFails(db.collection("admins").doc(STUDENT_UID).set({
      username: "fake_sub",
      name: "Fake Sub Admin",
      role: "subadmin",
      active: true
    }));
  }

  await assertSucceeds(studentDb.collection("admins").doc(STUDENT_UID).get());
  await assertFails(guestDb.collection("admins").doc(STUDENT_UID).get());
});

test("2. Active username-based subadmin can publish, restore, delete timetables/exams and manage all 4 holiday scopes, but CANNOT access or modify admins", async () => {
  await seedAdmins();
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);

  // Can read own doc, cannot list/read/write/delete any other admins
  await assertSucceeds(subDb.collection("admins").doc(SUBADMIN_UID).get());
  await assertFails(subDb.collection("admins").get());
  await assertFails(subDb.collection("admins").doc(OWNER_UID).get());
  await assertFails(subDb.collection("admins").doc("new_sub").set({
    username: "new_sub",
    name: "New",
    role: "subadmin",
    active: true
  }));
  await assertFails(subDb.collection("admins").doc(DISABLED_SUBADMIN_UID).delete());

  // Can publish, read history, and delete faculty timetables & exams
  const tt = validTimetablePayload("V1.0", "sciences");
  await assertSucceeds(subDb.collection("timetableFaculties").doc("sciences").set(tt));
  await assertSucceeds(subDb.collection("timetableFaculties").doc("sciences").collection("versions").doc("v_1").set(tt));
  await assertSucceeds(subDb.collection("timetableFaculties").doc("sciences").collection("versions").get());
  await assertSucceeds(subDb.collection("timetableFaculties").doc("sciences").delete());

  const ex = validExamPayload("Exam V1.0", 1, "sciences");
  await assertSucceeds(subDb.collection("examFaculties").doc("sciences").set(ex));
  await assertSucceeds(subDb.collection("examFaculties").doc("sciences").collection("versions").doc("e_1").set(ex));
  await assertSucceeds(subDb.collection("examFaculties").doc("sciences").delete());

  // Can create, edit, and delete holidays across all 4 scopes
  await assertSucceeds(subDb.collection("holidays").doc("h_univ").set(validHolidayPayload({
    title: "Independence Day",
    startDate: "2027-08-14",
    endDate: "2027-08-14",
    scopeType: "university"
  })));
  await assertSucceeds(subDb.collection("holidays").doc("h_fac").set(validHolidayPayload({
    title: "Computing Open House",
    startDate: "2027-03-10",
    endDate: "2027-03-12",
    scopeType: "faculty",
    facultyId: "computing",
    facultyName: "Computing"
  })));
  await assertSucceeds(subDb.collection("holidays").doc("h_dept").set(validHolidayPayload({
    title: "Chemistry Lab Maintenance",
    startDate: "2027-04-01",
    endDate: "2027-04-02",
    scopeType: "department",
    facultyId: "sciences",
    facultyName: "Sciences",
    department: "Chemistry"
  })));
  await assertSucceeds(subDb.collection("holidays").doc("h_prog").set(validHolidayPayload({
    title: "BSAI Seminar Day",
    startDate: "2027-05-05",
    endDate: "2027-05-05",
    scopeType: "program",
    facultyId: "computing",
    facultyName: "Computing",
    department: "Computer Science & Information Technology",
    program: "BSAI"
  })));
  await assertSucceeds(subDb.collection("holidays").doc("h_prog").update({
    title: "BSAI Annual Seminar",
    updatedAtMillis: Date.now()
  }));
  await assertSucceeds(subDb.collection("holidays").doc("h_prog").delete());
});

test("3. Holiday validation rejects To < From, invalid scope, missing scope fields, and ghost fields", async () => {
  await seedAdmins();
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);

  await assertFails(subDb.collection("holidays").doc("bad_dates").set(validHolidayPayload({
    startDate: "2027-05-10",
    endDate: "2027-05-09"
  })));
  await assertFails(subDb.collection("holidays").doc("bad_fmt").set(validHolidayPayload({
    startDate: "10-05-2027",
    endDate: "12-05-2027"
  })));
  await assertFails(subDb.collection("holidays").doc("bad_fac").set(validHolidayPayload({
    scopeType: "faculty",
    facultyId: null
  })));
  await assertFails(subDb.collection("holidays").doc("bad_dept").set(validHolidayPayload({
    scopeType: "department",
    facultyId: "sciences",
    department: ""
  })));
  await assertFails(subDb.collection("holidays").doc("bad_prog").set(validHolidayPayload({
    scopeType: "program",
    facultyId: "computing",
    program: ""
  })));
  await assertFails(subDb.collection("holidays").doc("bad_scope").set(validHolidayPayload({
    scopeType: "section"
  })));
  await assertFails(subDb.collection("holidays").doc("bad_ghost").set(validHolidayPayload({
    extraSecretField: true
  })));
});

test("4. Google accounts (even with an admins doc), disabled subadmins, legacy 'admin', and mismatched usernames are ALL blocked", async () => {
  await seedAdmins();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("timetableFaculties").doc("computing").set(validTimetablePayload("V1.0"));
  });

  const googleOwnerDb = googleAuthContext(GOOGLE_OWNER_UID, "sameedjaved86@gmail.com");
  const googleImpostorEmailDb = testEnv.authenticatedContext(GOOGLE_OWNER_UID, {
    email: "google_impostor@admin.ordin.local",
    firebase: { sign_in_provider: "google.com" }
  }).firestore();
  const gmailPasswordDb = testEnv.authenticatedContext(GOOGLE_OWNER_UID, {
    email: "sameedjaved86@gmail.com",
    firebase: { sign_in_provider: "password" }
  }).firestore();
  const mismatchDb = adminAuthContext(MISMATCHED_USERNAME_UID, "wrong_user");
  const disabledDb = adminAuthContext(DISABLED_SUBADMIN_UID, DISABLED_SUBADMIN_USERNAME);
  const legacyAdminDb = adminAuthContext(LEGACY_ADMIN_UID, LEGACY_ADMIN_USERNAME);

  for (const db of [googleOwnerDb, googleImpostorEmailDb, gmailPasswordDb, mismatchDb, disabledDb, legacyAdminDb]) {
    await assertFails(db.collection("timetableFaculties").doc("computing").set(validTimetablePayload("V2.0")));
    await assertFails(db.collection("timetableFaculties").doc("computing").delete());
    await assertFails(db.collection("holidays").doc("h_bad").set(validHolidayPayload()));
    await assertFails(db.collection("admins").get());
  }
});

test("5. Owner (resolved purely from admins doc + username) manages subadmins, validates usernames, and NOBODY can create another owner or store passwords", async () => {
  await seedAdmins();
  const ownerDb = adminAuthContext(OWNER_UID, OWNER_USERNAME);

  await assertSucceeds(ownerDb.collection("admins").get());

  // Owner CAN add a new subadmin with valid username
  await assertSucceeds(ownerDb.collection("admins").doc("new_subadmin_uid").set({
    username: "ayesha.khan",
    name: "Ayesha Khan",
    role: "subadmin",
    active: true,
    createdAtMillis: Date.now(),
    updatedAtMillis: Date.now()
  }));

  // Reject invalid usernames (too short, uppercase, spaces, @email, leading/trailing/double dots) and password field
  await assertFails(ownerDb.collection("admins").doc("bad_u1").set({
    username: "ab",
    name: "Short",
    role: "subadmin",
    active: true
  }));
  await assertFails(ownerDb.collection("admins").doc("bad_u2").set({
    username: "Ayesha",
    name: "Upper",
    role: "subadmin",
    active: true
  }));
  await assertFails(ownerDb.collection("admins").doc("bad_u3").set({
    username: "ayesha@gmail.com",
    name: "Email",
    role: "subadmin",
    active: true
  }));
  await assertFails(ownerDb.collection("admins").doc("bad_u4").set({
    username: "ayesha..khan",
    name: "Double Dot",
    role: "subadmin",
    active: true
  }));
  await assertFails(ownerDb.collection("admins").doc("bad_pw").set({
    username: "ayesha_pw",
    name: "With Password",
    role: "subadmin",
    active: true,
    password: "secret123"
  }));
  await assertFails(ownerDb.collection("admins").doc("bad_email_field").set({
    email: "ayesha@admin.ordin.local",
    username: "ayesha_em",
    name: "With Email",
    role: "subadmin",
    active: true
  }));

  // Owner CANNOT create another owner or legacy 'admin' role or promote a subadmin
  await assertFails(ownerDb.collection("admins").doc("second_owner_uid").set({
    username: "second_owner",
    name: "Second Owner",
    role: "owner",
    active: true
  }));
  await assertFails(ownerDb.collection("admins").doc("legacy_role_uid").set({
    username: "legacy_new",
    name: "Legacy",
    role: "admin",
    active: true
  }));
  await assertFails(ownerDb.collection("admins").doc(SUBADMIN_UID).update({
    role: "owner",
    updatedAtMillis: Date.now()
  }));

  // Owner CANNOT change a subadmin's username on update
  await assertFails(ownerDb.collection("admins").doc(SUBADMIN_UID).update({
    username: "renamed_sub",
    updatedAtMillis: Date.now()
  }));

  // Owner CAN convert an existing legacy 'admin' document to 'subadmin'
  await assertSucceeds(ownerDb.collection("admins").doc(LEGACY_ADMIN_UID).update({
    role: "subadmin",
    updatedAtMillis: Date.now()
  }));

  // Owner CAN disable and remove a subadmin
  await assertSucceeds(ownerDb.collection("admins").doc(SUBADMIN_UID).update({ active: false, updatedAtMillis: Date.now() }));
  await assertSucceeds(ownerDb.collection("admins").doc(SUBADMIN_UID).delete());

  // Owner CANNOT delete, disable, demote, or rename themselves
  await assertFails(ownerDb.collection("admins").doc(OWNER_UID).delete());
  await assertFails(ownerDb.collection("admins").doc(OWNER_UID).update({ active: false }));
  await assertFails(ownerDb.collection("admins").doc(OWNER_UID).update({ role: "subadmin" }));
  await assertFails(ownerDb.collection("admins").doc(OWNER_UID).update({ username: "other_owner" }));

  // Owner CAN update own display name while keeping role=owner, active=true, and username unchanged
  await assertSucceeds(ownerDb.collection("admins").doc(OWNER_UID).update({ name: "Ordin Owner Updated" }));

  // Owner CAN manage holidays too
  await assertSucceeds(ownerDb.collection("holidays").doc("owner_hol").set(validHolidayPayload({
    createdByName: "Ordin Owner",
    createdByUid: OWNER_UID,
    updatedByName: "Ordin Owner",
    updatedByUid: OWNER_UID
  })));
});

test("6. Existing users/{userId} owner-only isolation remains enforced for Google app users", async () => {
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");
  const otherDb = googleAuthContext(OTHER_UID, "other@gmail.com");
  const guestDb = testEnv.unauthenticatedContext().firestore();

  await assertSucceeds(
    studentDb.collection("users").doc(STUDENT_UID).set({
      role: "student",
      programCode: "BSCS",
      semester: 1
    })
  );
  await assertSucceeds(studentDb.collection("users").doc(STUDENT_UID).get());
  await assertFails(otherDb.collection("users").doc(STUDENT_UID).get());
  await assertFails(otherDb.collection("users").doc(STUDENT_UID).set({ role: "hijack" }));
  await assertFails(guestDb.collection("users").doc(STUDENT_UID).get());
});

test("7. Campus notice banner allows public read of 'current', active owner/subadmin writes, and rejects invalid payloads or student writes", async () => {
  await seedAdmins();
  const ownerDb = adminAuthContext(OWNER_UID, OWNER_USERNAME);
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");
  const guestDb = testEnv.unauthenticatedContext().firestore();

  const validNotice = {
    active: true,
    text: "Room R110 lectures moved to Lab 2 today.",
    scopeType: "faculty",
    facultyId: "computing",
    facultyName: "Computing",
    expiresOn: "2026-12-28",
    updatedByName: "Faculty Sub Admin",
    updatedByUid: SUBADMIN_UID,
    updatedAtMillis: Date.now()
  };

  // Subadmin and owner can write 'current'
  await assertSucceeds(subDb.collection("campusNotices").doc("current").set(validNotice));
  await assertSucceeds(ownerDb.collection("campusNotices").doc("current").set({
    ...validNotice,
    scopeType: "university",
    facultyId: null,
    facultyName: null,
    expiresOn: null,
    updatedByName: "Ordin Owner",
    updatedByUid: OWNER_UID
  }));

  // Students and guests can read 'current' but cannot write or delete
  await assertSucceeds(studentDb.collection("campusNotices").doc("current").get());
  await assertSucceeds(guestDb.collection("campusNotices").doc("current").get());
  await assertFails(studentDb.collection("campusNotices").doc("current").set(validNotice));
  await assertFails(guestDb.collection("campusNotices").doc("current").delete());

  // Non-'current' doc IDs are blocked
  await assertFails(subDb.collection("campusNotices").doc("other").set(validNotice));

  // Invalid payloads rejected: active with empty text, >140 chars, missing facultyId for faculty scope, bad date, ghost field
  await assertFails(subDb.collection("campusNotices").doc("current").set({ ...validNotice, text: "" }));
  await assertFails(subDb.collection("campusNotices").doc("current").set({ ...validNotice, text: "x".repeat(141) }));
  await assertFails(subDb.collection("campusNotices").doc("current").set({ ...validNotice, facultyId: null }));
  await assertFails(subDb.collection("campusNotices").doc("current").set({ ...validNotice, expiresOn: "28-12-2026" }));
  await assertFails(subDb.collection("campusNotices").doc("current").set({ ...validNotice, extra: true }));

  // Clearing (delete or active=false) succeeds for active admin
  await assertSucceeds(subDb.collection("campusNotices").doc("current").set({
    ...validNotice,
    active: false,
    text: ""
  }));
  await assertSucceeds(ownerDb.collection("campusNotices").doc("current").delete());
});

test("8. Admin Inbox allows signed-in app users to create unread messages for themselves, while ONLY active admins can read, mark read, or delete", async () => {
  await seedAdmins();
  const ownerDb = adminAuthContext(OWNER_UID, OWNER_USERNAME);
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);
  const disabledDb = adminAuthContext(DISABLED_SUBADMIN_UID, DISABLED_SUBADMIN_USERNAME);
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");
  const guestDb = testEnv.unauthenticatedContext().firestore();

  const validMsg = {
    senderUid: STUDENT_UID,
    senderName: "Ali Raza",
    senderEmail: "student@gmail.com",
    userClass: "BSAI 1st R",
    category: "Suggestion",
    subject: "Add room map",
    message: "Please add a quick room locator for Block B labs.",
    read: false,
    createdAtMillis: Date.now(),
    appVersion: "1.0",
    deviceInfo: "Google Pixel"
  };

  // Signed-in student can create a message with their own senderUid
  await assertSucceeds(studentDb.collection("inboxMessages").doc("msg_1").set(validMsg));

  // Unauthenticated guest cannot create or read
  await assertFails(guestDb.collection("inboxMessages").doc("msg_guest").set(validMsg));
  await assertFails(guestDb.collection("inboxMessages").get());

  // Spoofing another UID or pre-marking read=true or too-short message is rejected
  await assertFails(studentDb.collection("inboxMessages").doc("msg_spoof").set({ ...validMsg, senderUid: OTHER_UID }));
  await assertFails(studentDb.collection("inboxMessages").doc("msg_read").set({ ...validMsg, read: true }));
  await assertFails(studentDb.collection("inboxMessages").doc("msg_short").set({ ...validMsg, message: "hi" }));

  // Students and disabled subadmins cannot read, update, or delete inbox messages
  await assertFails(studentDb.collection("inboxMessages").get());
  await assertFails(studentDb.collection("inboxMessages").doc("msg_1").get());
  await assertFails(studentDb.collection("inboxMessages").doc("msg_1").update({ read: true }));
  await assertFails(studentDb.collection("inboxMessages").doc("msg_1").delete());
  await assertFails(disabledDb.collection("inboxMessages").get());

  // Active subadmin and owner can list, read, mark read/unread, and delete
  await assertSucceeds(subDb.collection("inboxMessages").get());
  await assertSucceeds(ownerDb.collection("inboxMessages").doc("msg_1").get());
  await assertSucceeds(subDb.collection("inboxMessages").doc("msg_1").update({
    read: true,
    readAtMillis: Date.now(),
    readByUid: SUBADMIN_UID
  }));
  // Admins cannot tamper with original message text on update
  await assertFails(subDb.collection("inboxMessages").doc("msg_1").update({
    message: "Tampered text",
    read: true
  }));
  await assertSucceeds(ownerDb.collection("inboxMessages").doc("msg_1").delete());
});

test("9. Deleted items (30-day recovery trash) are strictly admin-only, immutable on update, and validate retention window", async () => {
  await seedAdmins();
  const ownerDb = adminAuthContext(OWNER_UID, OWNER_USERNAME);
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");

  const now = Date.now();
  const thirtyDaysMs = 30 * 24 * 60 * 60 * 1000;
  const validTrash = {
    kind: "timetable",
    facultyId: "computing",
    facultyName: "Computing",
    itemCount: 2,
    summary: "BSCS 1st R, BSAI 1st R",
    deletedAtMillis: now,
    expiresAtMillis: now + thirtyDaysMs,
    deletedByUid: SUBADMIN_UID,
    deletedByName: "Faculty Sub Admin",
    deletedByUsername: SUBADMIN_USERNAME,
    sourceVersion: "V1.8",
    classes: [
      { key: "cs|bscs|1|r", program: "BSCS", semester: 1, section: "R", entries: [] }
    ]
  };

  // Students blocked completely
  await assertFails(studentDb.collection("deletedItems").doc("trash_1").set(validTrash));
  await assertFails(studentDb.collection("deletedItems").get());

  // Active subadmin can create, read, and delete (restore/purge)
  await assertSucceeds(subDb.collection("deletedItems").doc("trash_1").set(validTrash));
  await assertSucceeds(ownerDb.collection("deletedItems").get());

  // Updating trash item is forbidden (immutable snapshot)
  await assertFails(ownerDb.collection("deletedItems").doc("trash_1").update({ summary: "Edited" }));

  // Spoofed deletedByUid or >31 day retention rejected
  await assertFails(subDb.collection("deletedItems").doc("trash_bad_uid").set({ ...validTrash, deletedByUid: OWNER_UID }));
  await assertFails(subDb.collection("deletedItems").doc("trash_bad_exp").set({ ...validTrash, expiresAtMillis: now + 90 * 24 * 60 * 60 * 1000 }));

  // Active admin can delete on restore/purge
  await assertSucceeds(ownerDb.collection("deletedItems").doc("trash_1").delete());
});

test("10. Audit logs are append-only for active admins; nobody can update or delete logs and students are blocked", async () => {
  await seedAdmins();
  const ownerDb = adminAuthContext(OWNER_UID, OWNER_USERNAME);
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");

  const validLog = {
    action: "publish",
    targetType: "timetable",
    targetSummary: "Published Computing V1.9 (36 classes)",
    facultyId: "computing",
    itemCount: 36,
    actorUid: SUBADMIN_UID,
    actorName: "Faculty Sub Admin",
    actorUsername: SUBADMIN_USERNAME,
    actorRole: "subadmin",
    createdAtMillis: Date.now()
  };

  // Students blocked
  await assertFails(studentDb.collection("auditLogs").doc("log_s").set(validLog));
  await assertFails(studentDb.collection("auditLogs").get());

  // Active admin can append & read
  await assertSucceeds(subDb.collection("auditLogs").doc("log_1").set(validLog));
  await assertSucceeds(ownerDb.collection("auditLogs").get());

  // Spoofed actorUid rejected
  await assertFails(subDb.collection("auditLogs").doc("log_spoof").set({ ...validLog, actorUid: OWNER_UID }));

  // Neither subadmin nor owner can update or delete audit logs
  await assertFails(subDb.collection("auditLogs").doc("log_1").update({ targetSummary: "Tampered" }));
  await assertFails(ownerDb.collection("auditLogs").doc("log_1").update({ targetSummary: "Tampered" }));
  await assertFails(subDb.collection("auditLogs").doc("log_1").delete());
  await assertFails(ownerDb.collection("auditLogs").doc("log_1").delete());
});

test("11. app_config/android allows public read and active admin validated writes, blocking students/guests/invalid URLs/checksums", async () => {
  await seedAdmins();
  const ownerDb = adminAuthContext(OWNER_UID, OWNER_USERNAME);
  const subDb = adminAuthContext(SUBADMIN_UID, SUBADMIN_USERNAME);
  const disabledDb = adminAuthContext(DISABLED_SUBADMIN_UID, DISABLED_SUBADMIN_USERNAME);
  const studentDb = googleAuthContext(STUDENT_UID, "student@gmail.com");
  const guestDb = testEnv.unauthenticatedContext().firestore();

  const validSha256 = "a".repeat(64);
  const validUpdateConfig = {
    latestVersionCode: 105,
    latestVersionName: "1.2.0",
    apkUrl: "https://github.com/lilsameed/Ordin/releases/download/v105/app-release.apk",
    fileSizeBytes: 24500000,
    sha256: validSha256,
    notes: "Bug fixes and faster schedule sync."
  };

  // Guests, signed-in students, and disabled admins cannot write app_config/android
  await assertFails(guestDb.collection("app_config").doc("android").set(validUpdateConfig));
  await assertFails(studentDb.collection("app_config").doc("android").set(validUpdateConfig));
  await assertFails(disabledDb.collection("app_config").doc("android").set(validUpdateConfig));

  // Invalid payloads (non-https URL, invalid sha256, zero size, non-positive version code, wrong doc id) are rejected
  await assertFails(ownerDb.collection("app_config").doc("android").set({ ...validUpdateConfig, apkUrl: "http://insecure.example.com/app.apk" }));
  await assertFails(ownerDb.collection("app_config").doc("android").set({ ...validUpdateConfig, apkUrl: "javascript:alert(1)" }));
  await assertFails(ownerDb.collection("app_config").doc("android").set({ ...validUpdateConfig, sha256: "not-a-valid-sha256" }));
  await assertFails(ownerDb.collection("app_config").doc("android").set({ ...validUpdateConfig, fileSizeBytes: 0 }));
  await assertFails(ownerDb.collection("app_config").doc("android").set({ ...validUpdateConfig, latestVersionCode: 0 }));
  await assertFails(ownerDb.collection("app_config").doc("other").set(validUpdateConfig));

  // Active owner and subadmin can create/update app_config/android
  await assertSucceeds(ownerDb.collection("app_config").doc("android").set(validUpdateConfig));
  await assertSucceeds(subDb.collection("app_config").doc("android").set({
    latestVersionCode: 106,
    latestVersionName: "1.2.1",
    apkUrl: "https://github.com/lilsameed/Ordin/releases/download/v106/app-release.apk",
    fileSizeBytes: 25100000,
    sha256: "0123456789abcdef".repeat(4),
    notes: "New widget layout."
  }));

  // Anyone (unauthenticated guest or signed-in student) can read app_config/android
  await assertSucceeds(guestDb.collection("app_config").doc("android").get());
  await assertSucceeds(studentDb.collection("app_config").doc("android").get());
  await assertFails(guestDb.collection("app_config").doc("other").get());

  // Students cannot delete; active admin can delete
  await assertFails(studentDb.collection("app_config").doc("android").delete());
  await assertSucceeds(ownerDb.collection("app_config").doc("android").delete());
});



