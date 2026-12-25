// Firebase web configuration for Ordin Admin Portal (free Spark plan, no AI, no secrets).
// Targets the same named Firestore database configured in app/src/main/res/values/firebase_applet_config.xml
// and firebase.json so the admin website and Android app always read and write the exact same database.

export const FIREBASE_CONFIG = {
  apiKey: "AIzaSyDi074xMKWTu-W14EcBw9BGG7nv8cgiRpE",
  authDomain: "gen-lang-client-0616557004.firebaseapp.com",
  projectId: "gen-lang-client-0616557004",
  storageBucket: "gen-lang-client-0616557004.firebasestorage.app",
  messagingSenderId: "285656176496",
  appId: "1:285656176496:web:664c8aac0088b61aaba1b5"
};

export const FIRESTORE_DATABASE_ID =
  "ai-studio-android-classflo-ac36b2d1-5cc5-4c7f-bd18-031dbd05e4ab";

export const ADMIN_AUTH_DOMAIN = "admin.ordin.local";

export const ADMINS_COLLECTION = "admins";
export const HOLIDAYS_COLLECTION = "holidays";
export const CAMPUS_NOTICES_COLLECTION = "campusNotices";
export const CAMPUS_NOTICE_DOC_ID = "current";

// Separate per-faculty collections (publishing Sciences never touches Computing)
export const TIMETABLE_FACULTIES_COLLECTION = "timetableFaculties";
export const EXAM_FACULTIES_COLLECTION = "examFaculties";
export const VERSIONS_SUBCOLLECTION = "versions";

// Legacy collections kept strictly for reading/migrating existing live CS & IT data (V1.18, 36 classes, 498 lectures)
export const LEGACY_TIMETABLE_COLLECTION = "timetableVersions";
export const LEGACY_EXAM_COLLECTION = "examDateSheets";
export const LEGACY_LATEST_DOC_ID = "latest";

export const MAX_HISTORY_VERSIONS = 5;
