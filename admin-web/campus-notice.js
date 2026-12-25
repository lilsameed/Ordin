// Pure Campus Notice validation, scope matching, and Live Android Widget Preview builder.
// Zero DOM / Firebase imports so it can be unit-tested directly with Node.

import { getFacultyById } from "./faculties.js";
import {
  isValidIsoDate,
  getKarachiTodayDateKey,
  normalizeCompactKey,
  normalizeDepartmentKey,
  formatHolidayDateSummary,
  formatShortDateKey,
  DEFAULT_PROGRAMS_BY_FACULTY
} from "./holidays.js";

export const CAMPUS_NOTICE_MAX_LENGTH = 140;

export function validateCampusNoticeInput(input) {
  const text = String(input?.text || "").trim().replace(/\s+/g, " ");
  const scopeType = String(input?.scopeType || "university").trim().toLowerCase();
  const expiresOnRaw = String(input?.expiresOn || "").trim();

  if (!text) {
    return { ok: false, error: "Please enter a short campus notice (1 to 140 characters)." };
  }
  if (text.length > CAMPUS_NOTICE_MAX_LENGTH) {
    return { ok: false, error: `Campus notice must be ${CAMPUS_NOTICE_MAX_LENGTH} characters or fewer.` };
  }

  let facultyId = null;
  let facultyName = null;
  if (scopeType === "university") {
    // Whole university
  } else if (scopeType === "faculty") {
    const fac = getFacultyById(input?.facultyId);
    if (!fac) {
      return { ok: false, error: "Please choose a faculty for this notice." };
    }
    facultyId = fac.id;
    facultyName = fac.name;
  } else {
    return { ok: false, error: "Please choose a valid notice scope." };
  }

  let expiresOn = null;
  if (expiresOnRaw) {
    if (!isValidIsoDate(expiresOnRaw)) {
      return { ok: false, error: "Please choose a valid expiry date or leave it blank." };
    }
    expiresOn = expiresOnRaw;
  }

  return {
    ok: true,
    value: {
      active: true,
      text,
      scopeType,
      facultyId,
      facultyName,
      expiresOn
    }
  };
}

export function isCampusNoticeVisibleOnDate(notice, dateKey = getKarachiTodayDateKey(), facultyId = null) {
  if (!notice || !notice.active) return false;
  const text = String(notice.text || "").trim();
  if (!text) return false;
  const exp = String(notice.expiresOn || "").trim();
  if (exp && isValidIsoDate(exp) && dateKey > exp) return false;
  if (notice.scopeType === "faculty") {
    const target = String(notice.facultyId || "").trim().toLowerCase();
    const current = String(facultyId || "").trim().toLowerCase();
    if (!target || !current) return false;
    return target === current;
  }
  return true;
}

export function formatCampusNoticeScope(notice) {
  if (!notice) return "Whole university";
  if (notice.scopeType === "faculty") {
    const name = notice.facultyName || getFacultyById(notice.facultyId)?.name || notice.facultyId || "Faculty";
    return `Faculty: ${name}`;
  }
  return "Whole university";
}

function parseMinutes(hhmm) {
  const parts = String(hhmm || "").trim().split(":");
  if (parts.length !== 2) return -1;
  const h = Number(parts[0]);
  const m = Number(parts[1]);
  if (!Number.isFinite(h) || !Number.isFinite(m) || h < 0 || h > 23 || m < 0 || m > 59) return -1;
  return h * 60 + m;
}

function formatDurationMinutes(totalMinutes) {
  const mins = Math.max(0, Math.round(totalMinutes));
  if (mins < 60) return `${mins} min`;
  const h = Math.floor(mins / 60);
  const rem = mins % 60;
  return rem === 0 ? `${h} hr` : `${h} hr ${rem} min`;
}

function dayNameFromIsoDate(dateKey) {
  if (!isValidIsoDate(dateKey)) return "Monday";
  const [y, m, d] = dateKey.split("-").map(Number);
  const dow = new Date(Date.UTC(y, m - 1, d)).getUTCDay();
  const names = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"];
  return names[dow] || "Monday";
}

function formatWidgetDateLabel(dateKey) {
  if (!isValidIsoDate(dateKey)) return String(dateKey || "");
  const [y, m, d] = dateKey.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  try {
    return new Intl.DateTimeFormat("en-GB", {
      timeZone: "UTC",
      weekday: "short",
      day: "numeric",
      month: "short"
    }).format(dt);
  } catch {
    return dateKey;
  }
}

export function getKarachiNowMinutes(nowMillis = Date.now()) {
  try {
    const parts = new Intl.DateTimeFormat("en-GB", {
      timeZone: "Asia/Karachi",
      hour: "2-digit",
      minute: "2-digit",
      hour12: false
    }).formatToParts(new Date(nowMillis));
    const h = Number(parts.find((p) => p.type === "hour")?.value);
    const m = Number(parts.find((p) => p.type === "minute")?.value);
    if (Number.isFinite(h) && Number.isFinite(m)) return (h % 24) * 60 + m;
  } catch {
    // fallback
  }
  const dt = new Date(nowMillis + 5 * 60 * 60 * 1000);
  return dt.getUTCHours() * 60 + dt.getUTCMinutes();
}

function doesHolidayCoverPreviewClass(holiday, classInfo, facultyId, dateKey) {
  if (!holiday || !dateKey) return false;
  if (dateKey < holiday.startDate || dateKey > holiday.endDate) return false;
  if (holiday.scopeType === "university") return true;

  const targetFac = String(holiday.facultyId || "").trim().toLowerCase();
  const curFac = String(facultyId || "").trim().toLowerCase();
  if (!targetFac || targetFac !== curFac) return false;
  if (holiday.scopeType === "faculty") return true;

  if (holiday.scopeType === "department") {
    const targetDept = normalizeDepartmentKey(targetFac, holiday.department);
    const curDept = normalizeDepartmentKey(curFac, classInfo?.department);
    return targetDept.toLowerCase() === curDept.toLowerCase();
  }

  if (holiday.scopeType === "program") {
    const targetProg = normalizeCompactKey(holiday.program);
    const curCode = normalizeCompactKey(classInfo?.programCode);
    const curName = normalizeCompactKey(classInfo?.programName);
    if (targetProg && (targetProg === curCode || targetProg === curName)) return true;

    const defaults = DEFAULT_PROGRAMS_BY_FACULTY[curFac] || [];
    const matched = defaults.find(
      (p) => normalizeCompactKey(p.code) === targetProg || normalizeCompactKey(p.name) === targetProg
    );
    if (matched) {
      const mCode = normalizeCompactKey(matched.code);
      const mName = normalizeCompactKey(matched.name);
      return curCode === mCode || curName === mName || curCode === mName || curName === mCode;
    }
  }
  return false;
}

/**
 * Collects published classes for the Live Widget Preview selector.
 */
export function listPreviewClassesForFaculty(
  facultyId,
  timetableDocs = {},
  examDocs = {},
  legacyTimetableDoc = null,
  legacyExamDoc = null
) {
  const ttDoc = timetableDocs?.[facultyId] || (facultyId === "computing" ? legacyTimetableDoc : null);
  const exDoc = examDocs?.[facultyId] || (facultyId === "computing" ? legacyExamDoc : null);
  const byKey = new Map();

  const makeClassDedupKey = (prog, sem, sec) => {
    const p = normalizeCompactKey(prog);
    const s = parseInt(String(sem || "").replace(/[^0-9]/g, ""), 10) || 0;
    const sc = normalizeCompactKey(sec || "R") || "r";
    return `${p}|${s}|${sc}`;
  };

  const ttClasses = ttDoc?.timetableData?.classes || ttDoc?.classes || [];
  for (const cls of ttClasses) {
    const id = String(cls.id || "").trim();
    if (!id) continue;
    const label = String(cls.label || cls.id).trim();
    const progCode = cls.programCode || cls.program || "";
    const semNum = Number(cls.semester || 0);
    const secStr = cls.section || (cls.shift === "second" ? "SS" : "R");
    byKey.set(makeClassDedupKey(progCode, semNum, secStr), {
      key: id,
      label,
      department: cls.department || "",
      programCode: progCode,
      programName: cls.program || progCode,
      semester: semNum,
      section: cls.section || "",
      shift: cls.shift || "regular",
      timetableClassId: id
    });
  }

  const exClasses = exDoc?.examData?.classes || exDoc?.classes || [];
  for (const cls of exClasses) {
    const label = [cls.program, cls.semester, cls.section].filter(Boolean).join(" ").trim();
    if (!label) continue;
    const semNum = parseInt(String(cls.semester || "").replace(/[^0-9]/g, ""), 10) || 0;
    const dedup = makeClassDedupKey(cls.program, semNum, cls.section);
    if (!byKey.has(dedup)) {
      byKey.set(dedup, {
        key: label,
        label,
        department: cls.department || "",
        programCode: cls.program || "",
        programName: cls.program || "",
        semester: semNum,
        section: cls.section || "",
        shift: "regular",
        timetableClassId: null
      });
    }
  }

  return Array.from(byKey.values()).sort((a, b) => a.label.localeCompare(b.label));
}

function findMatchingExamClass(examDoc, classInfo) {
  const classes = examDoc?.examData?.classes || examDoc?.classes || [];
  if (!classes.length || !classInfo) return null;

  const targetProg = normalizeCompactKey(classInfo.programCode || classInfo.programName);
  const targetSem = Number(classInfo.semester || 0);
  const targetSec = normalizeCompactKey(classInfo.section || "");

  return (
    classes.find((cls) => {
      const prog = normalizeCompactKey(cls.program);
      const sem = parseInt(String(cls.semester || "").replace(/[^0-9]/g, ""), 10) || 0;
      const sec = normalizeCompactKey(cls.section || "");
      const progMatch = prog === targetProg || prog === normalizeCompactKey(classInfo.programName);
      if (!progMatch || sem !== targetSem) return false;
      if (!targetSec) return true;
      return !sec || sec === targetSec || sec.includes(targetSec) || targetSec.includes(sec);
    }) || null
  );
}

/**
 * Builds the exact preview model rendered inside Ordin Admin's Live Widget Preview card.
 * Mirrors Android WidgetStateBuilder: Exam precedence -> Holiday -> Weekend -> Live/Next/Done.
 */
export function buildAdminWidgetPreviewModel({
  facultyId,
  classInfo,
  timetableDoc = null,
  examDoc = null,
  holidays = [],
  notice = null,
  nowDateKey = getKarachiTodayDateKey(),
  nowMinutes = getKarachiNowMinutes()
}) {
  const facName = getFacultyById(facultyId)?.name || facultyId || "Ordin";
  const dateLabel = formatWidgetDateLabel(nowDateKey);
  const noticeText = isCampusNoticeVisibleOnDate(notice, nowDateKey, facultyId)
    ? String(notice.text).trim()
    : null;

  if (!classInfo) {
    return {
      headerTitle: facName,
      dateLabel,
      badge: "PREVIEW",
      statusText: "No published class yet",
      heroTitle: "Publish a timetable or exam date sheet",
      heroSubtitle: "Select a faculty with published classes to preview the live widget.",
      heroTime: "",
      heroRoom: "",
      isHeroHighlighted: false,
      noticeText,
      upcomingHeading: "Today",
      upcomingRows: []
    };
  }

  // 1. Check active Exam Period for this class (exams always take precedence over lectures & holidays)
  const matchedExam = findMatchingExamClass(examDoc, classInfo);
  if (matchedExam && Array.isArray(matchedExam.papers) && matchedExam.papers.length > 0) {
    const sortedPapers = [...matchedExam.papers]
      .filter((p) => isValidIsoDate(p.date))
      .sort((a, b) => (a.date !== b.date ? a.date.localeCompare(b.date) : (a.start || "").localeCompare(b.start || "")));

    if (sortedPapers.length > 0) {
      const firstDate = sortedPapers[0].date;
      const lastDate = sortedPapers[sortedPapers.length - 1].date;
      if (nowDateKey >= firstDate && nowDateKey <= lastDate) {
        const todaysPapers = sortedPapers.filter((p) => p.date === nowDateKey);
        const remainingPapers = sortedPapers.filter((p) => p.date > nowDateKey);

        if (todaysPapers.length > 0) {
          const primary = todaysPapers[0];
          const startMins = parseMinutes(primary.start);
          const endMins = parseMinutes(primary.end);
          let statusText = "Exam today";
          if (startMins >= 0 && endMins > startMins) {
            if (nowMinutes >= startMins && nowMinutes < endMins) {
              statusText = `${formatDurationMinutes(endMins - nowMinutes)} left`;
            } else if (nowMinutes < startMins) {
              statusText = `Starts in ${formatDurationMinutes(startMins - nowMinutes)}`;
            } else {
              statusText = "Completed today";
            }
          }

          const upcomingRows = [
            ...todaysPapers.slice(1).map((p) => ({
              time: p.start && p.end ? `${p.start} - ${p.end}` : p.start || "Exam",
              title: p.title || p.code || "Exam paper",
              meta: [p.room, "Today"].filter(Boolean).join(" · ")
            })),
            ...remainingPapers.slice(0, 4).map((p) => ({
              time: formatWidgetDateLabel(p.date),
              title: p.title || p.code || "Exam paper",
              meta: [p.start, p.room].filter(Boolean).join(" · ")
            }))
          ].slice(0, 4);

          return {
            headerTitle: classInfo.label,
            dateLabel,
            badge: "EXAM",
            statusText,
            heroTitle: primary.title || primary.code || "Exam paper",
            heroSubtitle: [primary.code, primary.teacher].filter(Boolean).join(" · ") || "Published exam paper",
            heroTime: primary.start && primary.end ? `${primary.start} - ${primary.end}` : primary.start || "",
            heroRoom: primary.room || "",
            isHeroHighlighted: true,
            noticeText,
            upcomingHeading: `Remaining papers (${remainingPapers.length})`,
            upcomingRows
          };
        }

        return {
          headerTitle: classInfo.label,
          dateLabel,
          badge: "EXAM",
          statusText: `${remainingPapers.length} paper${remainingPapers.length === 1 ? "" : "s"} left`,
          heroTitle: "No paper on this day",
          heroSubtitle: remainingPapers.length > 0
            ? `Next: ${remainingPapers[0].title || remainingPapers[0].code} (${formatShortDateKey(remainingPapers[0].date)})`
            : "Exam schedule active",
          heroTime: "",
          heroRoom: "",
          isHeroHighlighted: false,
          noticeText,
          upcomingHeading: `Remaining papers (${remainingPapers.length})`,
          upcomingRows: remainingPapers.slice(0, 4).map((p) => ({
            time: formatWidgetDateLabel(p.date),
            title: p.title || p.code || "Exam paper",
            meta: [p.start, p.room].filter(Boolean).join(" · ")
          }))
        };
      }
    }
  }

  // 2. Check Holiday covering this class
  const activeHoliday = (holidays || []).find((h) =>
    doesHolidayCoverPreviewClass(h, classInfo, facultyId, nowDateKey)
  );
  if (activeHoliday) {
    return {
      headerTitle: classInfo.label,
      dateLabel,
      badge: "HOLIDAY",
      statusText: "No lectures today",
      heroTitle: activeHoliday.title,
      heroSubtitle: formatHolidayDateSummary(activeHoliday.startDate, activeHoliday.endDate),
      heroTime: "",
      heroRoom: "",
      isHeroHighlighted: false,
      noticeText,
      upcomingHeading: "Holiday",
      upcomingRows: []
    };
  }

  // 3. Regular timetable (Monday-Friday)
  const dayName = dayNameFromIsoDate(nowDateKey);
  const ttMap = timetableDoc?.timetableData?.timetable || timetableDoc?.timetable || {};
  const classSchedule = classInfo.timetableClassId ? ttMap[classInfo.timetableClassId] || {} : {};

  if (dayName === "Saturday" || dayName === "Sunday") {
    const mondayLectures = [...(classSchedule.Monday || [])].sort(
      (a, b) => parseMinutes(a.start) - parseMinutes(b.start)
    );
    return {
      headerTitle: classInfo.label,
      dateLabel,
      badge: "WEEKEND",
      statusText: "Classes resume Monday",
      heroTitle: mondayLectures.length > 0 ? mondayLectures[0].subject : "Classes resume Monday",
      heroSubtitle: mondayLectures.length > 0
        ? `Monday first class · ${mondayLectures[0].teacher || "Regular schedule"}`
        : "No classes scheduled on weekends",
      heroTime: mondayLectures.length > 0 ? `${mondayLectures[0].start} - ${mondayLectures[0].end}` : "",
      heroRoom: mondayLectures.length > 0 ? mondayLectures[0].room || "" : "",
      isHeroHighlighted: false,
      noticeText,
      upcomingHeading: "Monday preview",
      upcomingRows: mondayLectures.slice(1, 5).map((lec) => ({
        time: `${lec.start} - ${lec.end}`,
        title: lec.subject || "Class",
        meta: [lec.room, lec.teacher].filter(Boolean).join(" · ")
      }))
    };
  }

  const todayLectures = [...(classSchedule[dayName] || [])].sort(
    (a, b) => parseMinutes(a.start) - parseMinutes(b.start)
  );

  if (todayLectures.length === 0) {
    return {
      headerTitle: classInfo.label,
      dateLabel,
      badge: "FREE DAY",
      statusText: `No classes on ${dayName}`,
      heroTitle: "No classes scheduled today",
      heroSubtitle: "Enjoy your free day.",
      heroTime: "",
      heroRoom: "",
      isHeroHighlighted: false,
      noticeText,
      upcomingHeading: "Schedule",
      upcomingRows: []
    };
  }

  const runningNow = todayLectures.find((lec) => {
    const s = parseMinutes(lec.start);
    const e = parseMinutes(lec.end);
    return s >= 0 && e > s && nowMinutes >= s && nowMinutes < e;
  });

  if (runningNow) {
    const endMins = parseMinutes(runningNow.end);
    const later = todayLectures.filter((lec) => parseMinutes(lec.start) >= endMins);
    return {
      headerTitle: classInfo.label,
      dateLabel,
      badge: "NOW",
      statusText: `${formatDurationMinutes(endMins - nowMinutes)} left`,
      heroTitle: runningNow.subject || "Class",
      heroSubtitle: [runningNow.teacher, runningNow.type].filter(Boolean).join(" · "),
      heroTime: `${runningNow.start} - ${runningNow.end}`,
      heroRoom: runningNow.room || "",
      isHeroHighlighted: true,
      noticeText,
      upcomingHeading: later.length > 0 ? `Up next today (${later.length})` : "Rest of today",
      upcomingRows: later.slice(0, 4).map((lec) => ({
        time: `${lec.start} - ${lec.end}`,
        title: lec.subject || "Class",
        meta: [lec.room, lec.teacher].filter(Boolean).join(" · ")
      }))
    };
  }

  const nextUp = todayLectures.find((lec) => parseMinutes(lec.start) > nowMinutes);
  if (nextUp) {
    const startMins = parseMinutes(nextUp.start);
    const afterNext = todayLectures.filter((lec) => lec !== nextUp && parseMinutes(lec.start) >= startMins);
    return {
      headerTitle: classInfo.label,
      dateLabel,
      badge: "NEXT",
      statusText: `Starts in ${formatDurationMinutes(startMins - nowMinutes)}`,
      heroTitle: nextUp.subject || "Class",
      heroSubtitle: [nextUp.teacher, nextUp.type].filter(Boolean).join(" · "),
      heroTime: `${nextUp.start} - ${nextUp.end}`,
      heroRoom: nextUp.room || "",
      isHeroHighlighted: false,
      noticeText,
      upcomingHeading: afterNext.length > 0 ? `Later today (${afterNext.length})` : "Rest of today",
      upcomingRows: afterNext.slice(0, 4).map((lec) => ({
        time: `${lec.start} - ${lec.end}`,
        title: lec.subject || "Class",
        meta: [lec.room, lec.teacher].filter(Boolean).join(" · ")
      }))
    };
  }

  return {
    headerTitle: classInfo.label,
    dateLabel,
    badge: "DONE",
    statusText: `${todayLectures.length} class${todayLectures.length === 1 ? "" : "es"} finished`,
    heroTitle: "All done for today",
    heroSubtitle: "Check Ordin to preview tomorrow's classes.",
    heroTime: "",
    heroRoom: "",
    isHeroHighlighted: false,
    noticeText,
    upcomingHeading: "Today",
    upcomingRows: []
  };
}
