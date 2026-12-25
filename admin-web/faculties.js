// Single editable configuration for Ordin Admin faculties, columns, examples, and prompts.
// Update faculties or departments here — the entire website reads from this file.

export const HEADER_SUBTITLE = "Timetable and Exam Publisher";

export const TIMETABLE_SHEET_NAME = "Timetable";
export const EXAM_SHEET_NAME = "Exams";

export const TIMETABLE_COLUMNS = [
  "Faculty",
  "Department",
  "Program",
  "Semester",
  "Section",
  "Day",
  "Start",
  "End",
  "Course Code",
  "Course Title",
  "Teacher",
  "Room",
  "Type",
  "Frequency",
  "Note"
];

export const EXAM_COLUMNS = [
  "Faculty",
  "Department",
  "Program",
  "Semester",
  "Section",
  "Date",
  "Start",
  "End",
  "Course Code",
  "Course Title",
  "Teacher",
  "Room",
  "Starred",
  "Note"
];

export const VALID_DAYS = [
  "Monday",
  "Tuesday",
  "Wednesday",
  "Thursday",
  "Friday",
  "Saturday",
  "Sunday"
];

export const VALID_TYPES = ["Lecture", "Lab", "Tutorial", "Practical"];
export const VALID_FREQUENCIES = ["Weekly", "Alternate"];

const OTHER_FACULTY_NOTE =
  "Other faculties: no sample layout is known, so read headers and legends carefully and ask me if the layout is unclear.";

export const FACULTIES = [
  {
    id: "computing",
    name: "Computing",
    departments: ["Computer Science & Information Technology"],
    departmentAliases: [
      "Department of Computer Science & IT",
      "Computer Science & IT",
      "CS & IT",
      "Department of Computer Science & Information Technology",
      "Computer Science and Information Technology"
    ],
    facultyAliases: ["Faculty of Computing", "Computing"],
    facultyNotes:
      "Computing: sections can be R, SS, SS1, SS2. Rooms such as CL, R16 and R18 are labs or halls. (L) means lab or lecture depending on the room, (T) means tutorial. Room wise sheets repeat lectures: use them only for checking.",
    timetableRules: [
      "One row per lecture. Days: Monday to Sunday. Skip completely empty rows.",
      "Times: 24-hour HH:MM text (for example 08:30, 14:00) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Computing\". Department is \"Computer Science & Information Technology\" or \"All\".",
      "Semester: 1 to 12 (for example 1, 1st, Semester 1, or I). Section: R, SS, SS1, SS2 (never merge SS1/SS2 into SS).",
      "Course Code: CODE-NUMBER (for example COMP-5101). Type: Lecture, Lab, Tutorial, Practical or blank. Frequency: Weekly or Alternate."
    ],
    examRules: [
      "One row per paper per class. Date: YYYY-MM-DD (for example 2026-12-28) or DD/MM/YYYY.",
      "Times: 24-hour HH:MM (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Computing\". Department is \"Computer Science & Information Technology\" or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Starred: Yes or No (or blank). Remove any leading * from Course Title. Note may be blank."
    ],
    timetableExamples: [
      [
        "Computing",
        "Computer Science & Information Technology",
        "BSCS",
        "1",
        "R",
        "Monday",
        "08:30",
        "10:00",
        "COMP-5101",
        "Programming Fundamentals",
        "Mr. Jahanzaib Ali Khan",
        "R16",
        "Lecture",
        "Weekly",
        ""
      ],
      [
        "Computing",
        "Computer Science & Information Technology",
        "BSIT",
        "5",
        "SS1",
        "Tuesday",
        "14:00",
        "16:00",
        "IT-5504",
        "Computer Networks (Lab)",
        "Ms. Ayesha Noor",
        "CL-2",
        "Lab",
        "Weekly",
        ""
      ]
    ],
    examExamples: [
      [
        "Computing",
        "Computer Science & Information Technology",
        "BSCS",
        "1",
        "R",
        "2026-12-28",
        "09:00",
        "11:00",
        "COMP-5101",
        "Programming Fundamentals",
        "Mr. Jahanzaib Ali Khan",
        "R16",
        "No",
        ""
      ],
      [
        "Computing",
        "Computer Science & Information Technology",
        "BSIT",
        "5",
        "SS1",
        "2026-12-29",
        "14:00",
        "16:00",
        "IT-5504",
        "Computer Networks",
        "Ms. Ayesha Noor",
        "R18",
        "Yes",
        "Repeaters included"
      ]
    ]
  },
  {
    id: "sciences",
    name: "Sciences",
    departments: [
      "Chemistry",
      "Biological Sciences",
      "Mathematics",
      "Statistics",
      "Physics"
    ],
    departmentAliases: [
      "Department of Chemistry",
      "Department of Biological Sciences",
      "Department of Mathematics",
      "Department of Statistics",
      "Department of Physics"
    ],
    facultyAliases: ["Faculty of Sciences", "Sciences"],
    facultyNotes:
      "Sciences: each department and semester may be a separate page, with days as rows and times as columns. Use the course list on the page for titles. Alternate week practicals need Frequency \"Alternate\". R and SS may share one cell.",
    timetableRules: [
      "One row per lecture. Use separate rows if R and SS share one cell. Skip completely empty rows.",
      "Times: 24-hour HH:MM text (for example 09:00, 14:00) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Sciences\". Department must match one of the 5 Sciences departments or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "For alternate week practicals set Type to Practical and Frequency to Alternate. Course Code: CODE-NUMBER."
    ],
    examRules: [
      "One row per paper per class. Date: YYYY-MM-DD (for example 2026-12-30) or DD/MM/YYYY.",
      "Times: 24-hour HH:MM (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Sciences\". Department must be a Sciences department or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Starred: Yes or No (or blank). Remove any leading * from Course Title. Check year changes carefully."
    ],
    timetableExamples: [
      [
        "Sciences",
        "Chemistry",
        "BS Chemistry",
        "3",
        "R",
        "Wednesday",
        "09:00",
        "10:30",
        "CHEM-5201",
        "Physical Chemistry",
        "Dr. Sana Tariq",
        "Chem-Lab 1",
        "Lecture",
        "Weekly",
        ""
      ],
      [
        "Sciences",
        "Physics",
        "BS Physics",
        "5",
        "SS",
        "Friday",
        "14:00",
        "16:00",
        "PHYS-5502",
        "Optics Practical",
        "Dr. Usman Raza",
        "Optics Lab",
        "Practical",
        "Alternate",
        "Alternate week practical"
      ]
    ],
    examExamples: [
      [
        "Sciences",
        "Chemistry",
        "BS Chemistry",
        "3",
        "R",
        "2026-12-30",
        "09:00",
        "11:00",
        "CHEM-5201",
        "Physical Chemistry",
        "Dr. Sana Tariq",
        "Room S-4",
        "No",
        ""
      ],
      [
        "Sciences",
        "Mathematics",
        "BS Mathematics",
        "7",
        "R",
        "2027-01-02",
        "09:00",
        "11:00",
        "MATH-5701",
        "Functional Analysis",
        "Dr. Kamran Iqbal",
        "Hall B",
        "No",
        ""
      ]
    ]
  },
  {
    id: "management",
    name: "Management & Administrative Sciences",
    departments: ["Business Administration", "Commerce", "Economics"],
    departmentAliases: [
      "Department of Business Administration",
      "Department of Commerce",
      "Department of Economics"
    ],
    facultyAliases: [
      "Faculty of Management & Administrative Sciences",
      "Management & Administrative Sciences"
    ],
    facultyNotes: OTHER_FACULTY_NOTE,
    timetableRules: [
      "One row per lecture. Days: Monday to Sunday. Skip completely empty rows.",
      "Times: 24-hour HH:MM text (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Management & Administrative Sciences\". Department: Business Administration, Commerce, Economics, or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Course Code: CODE-NUMBER. Type: Lecture, Lab, Tutorial, Practical or blank. Frequency: Weekly or Alternate."
    ],
    examRules: [
      "One row per paper per class. Date: YYYY-MM-DD (for example 2026-12-28) or DD/MM/YYYY.",
      "Times: 24-hour HH:MM (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Management & Administrative Sciences\". Department can be a listed department or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Starred: Yes or No (or blank). Remove any leading * from Course Title. Never guess missing details."
    ],
    timetableExamples: [
      [
        "Management & Administrative Sciences",
        "Business Administration",
        "BBA",
        "2",
        "R",
        "Monday",
        "09:00",
        "10:30",
        "BBA-5103",
        "Principles of Accounting",
        "Mr. Bilal Ahmed",
        "M-101",
        "Lecture",
        "Weekly",
        ""
      ],
      [
        "Management & Administrative Sciences",
        "Economics",
        "BS Economics",
        "4",
        "SS",
        "Thursday",
        "13:30",
        "15:00",
        "ECON-5402",
        "Macroeconomics",
        "Ms. Hina Malik",
        "M-104",
        "Lecture",
        "Weekly",
        ""
      ]
    ],
    examExamples: [
      [
        "Management & Administrative Sciences",
        "Business Administration",
        "BBA",
        "2",
        "R",
        "2026-12-28",
        "09:00",
        "11:00",
        "BBA-5103",
        "Principles of Accounting",
        "Mr. Bilal Ahmed",
        "M-101",
        "No",
        ""
      ],
      [
        "Management & Administrative Sciences",
        "Commerce",
        "BS Commerce",
        "6",
        "R",
        "2026-12-30",
        "13:30",
        "15:30",
        "COMM-5601",
        "Auditing",
        "Mr. Salman Saeed",
        "M-102",
        "No",
        ""
      ]
    ]
  },
  {
    id: "arts",
    name: "Arts & Humanities",
    departments: [
      "Communication & Media Studies",
      "English",
      "Islamic Studies",
      "Sports Sciences",
      "Urdu"
    ],
    departmentAliases: [
      "Department of Communication & Media Studies",
      "Department of English",
      "Department of Islamic Studies",
      "Department of Sports Sciences",
      "Department of Urdu"
    ],
    facultyAliases: ["Faculty of Arts & Humanities", "Arts & Humanities"],
    facultyNotes: OTHER_FACULTY_NOTE,
    timetableRules: [
      "One row per lecture. Days: Monday to Sunday. Skip completely empty rows.",
      "Times: 24-hour HH:MM text (for example 08:30, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Arts & Humanities\". Department must match one of the 5 Arts & Humanities departments or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Course Code: CODE-NUMBER. Type: Lecture, Lab, Tutorial, Practical or blank. Frequency: Weekly or Alternate."
    ],
    examRules: [
      "One row per paper per class. Date: YYYY-MM-DD (for example 2026-12-28) or DD/MM/YYYY.",
      "Times: 24-hour HH:MM (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Arts & Humanities\". Department can be a listed department or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Starred: Yes or No (or blank). Remove any leading * from Course Title. Never guess missing details."
    ],
    timetableExamples: [
      [
        "Arts & Humanities",
        "English",
        "BS English",
        "1",
        "R",
        "Monday",
        "08:30",
        "10:00",
        "ENG-5101",
        "Introduction to Linguistics",
        "Ms. Sadia Bibi",
        "A-201",
        "Lecture",
        "Weekly",
        ""
      ],
      [
        "Arts & Humanities",
        "Communication & Media Studies",
        "BS Media Studies",
        "3",
        "R",
        "Tuesday",
        "11:00",
        "12:30",
        "CMS-5302",
        "Broadcast Journalism",
        "Mr. Tariq Mehmood",
        "Media Lab",
        "Lab",
        "Weekly",
        ""
      ]
    ],
    examExamples: [
      [
        "Arts & Humanities",
        "English",
        "BS English",
        "1",
        "R",
        "2026-12-28",
        "09:00",
        "11:00",
        "ENG-5101",
        "Introduction to Linguistics",
        "Ms. Sadia Bibi",
        "A-201",
        "No",
        ""
      ],
      [
        "Arts & Humanities",
        "Urdu",
        "BS Urdu",
        "5",
        "R",
        "2026-12-31",
        "09:00",
        "11:00",
        "URDU-5501",
        "Classical Urdu Poetry",
        "Dr. Nadia Parveen",
        "A-205",
        "No",
        ""
      ]
    ]
  },
  {
    id: "social",
    name: "Social Sciences",
    departments: ["Education", "International Relations", "Psychology"],
    departmentAliases: [
      "Department of Education",
      "Department of International Relations",
      "Department of Psychology"
    ],
    facultyAliases: ["Faculty of Social Sciences", "Social Sciences"],
    facultyNotes: OTHER_FACULTY_NOTE,
    timetableRules: [
      "One row per lecture. Days: Monday to Sunday. Skip completely empty rows.",
      "Times: 24-hour HH:MM text (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Social Sciences\". Department: Education, International Relations, Psychology, or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Course Code: CODE-NUMBER. Type: Lecture, Lab, Tutorial, Practical or blank. Frequency: Weekly or Alternate."
    ],
    examRules: [
      "One row per paper per class. Date: YYYY-MM-DD (for example 2026-12-28) or DD/MM/YYYY.",
      "Times: 24-hour HH:MM (for example 09:00, 13:30) or explicit AM/PM (1:30 PM). End must be after Start.",
      "Faculty must be \"Social Sciences\". Department can be a listed department or \"All\".",
      "Semester: 1 to 12 (for example 1 or 1st). Section: R, SS, SS1, SS2 (keep SS1 and SS2 separate).",
      "Starred: Yes or No (or blank). Remove any leading * from Course Title. Never guess missing details."
    ],
    timetableExamples: [
      [
        "Social Sciences",
        "Psychology",
        "BS Psychology",
        "2",
        "R",
        "Monday",
        "10:00",
        "11:30",
        "PSY-5201",
        "Developmental Psychology",
        "Dr. Rabia Hassan",
        "SS-12",
        "Lecture",
        "Weekly",
        ""
      ],
      [
        "Social Sciences",
        "Education",
        "B.Ed",
        "4",
        "SS",
        "Wednesday",
        "13:00",
        "14:30",
        "EDU-5403",
        "Curriculum Development",
        "Ms. Farzana Kausar",
        "SS-15",
        "Lecture",
        "Weekly",
        ""
      ]
    ],
    examExamples: [
      [
        "Social Sciences",
        "Psychology",
        "BS Psychology",
        "2",
        "R",
        "2026-12-28",
        "09:00",
        "11:00",
        "PSY-5201",
        "Developmental Psychology",
        "Dr. Rabia Hassan",
        "SS-12",
        "No",
        ""
      ],
      [
        "Social Sciences",
        "International Relations",
        "BS IR",
        "6",
        "R",
        "2026-12-29",
        "13:00",
        "15:00",
        "IR-5602",
        "Foreign Policy of Pakistan",
        "Dr. Asif Nawaz",
        "SS-18",
        "No",
        ""
      ]
    ]
  }
];

export const FACULTY_IDS = FACULTIES.map((f) => f.id);

export function getFacultyById(id) {
  return FACULTIES.find((f) => f.id === id) || null;
}

export function normalizeFacultyName(raw) {
  const clean = String(raw ?? "").replace(/\s+/g, " ").trim().toLowerCase();
  if (!clean) return null;
  for (const f of FACULTIES) {
    if (f.id === clean || f.name.toLowerCase() === clean) return f;
    if ((f.facultyAliases || []).some((a) => a.toLowerCase() === clean)) return f;
    if (clean === `faculty of ${f.name.toLowerCase()}`) return f;
  }
  return null;
}

export function matchDepartmentInFaculty(faculty, rawDept) {
  const clean = String(rawDept ?? "").replace(/\s+/g, " ").trim().toLowerCase();
  if (!clean || !faculty) return null;
  for (const dept of faculty.departments) {
    if (dept.toLowerCase() === clean) return dept;
    if (`department of ${dept.toLowerCase()}` === clean) return dept;
  }
  // Check aliases for legacy CS & IT naming
  if (faculty.id === "computing") {
    const compAliases = (faculty.departmentAliases || []).map((a) => a.toLowerCase());
    if (compAliases.includes(clean)) return faculty.departments[0];
  } else {
    for (const dept of faculty.departments) {
      const stripped = clean.replace(/^department of\s+/, "").trim();
      if (stripped === dept.toLowerCase()) return dept;
    }
  }
  return null;
}

export function buildTimetablePrompt(faculty) {
  const fac = typeof faculty === "string" ? getFacultyById(faculty) : faculty;
  if (!fac) throw new Error(`Unknown faculty: ${faculty}`);
  const departments = fac.departments.join(", ");
  const sampleProgram = fac.timetableExamples?.[0]?.[2] || "BS";
  const sampleCode = fac.timetableExamples?.[0]?.[8] || "CODE-5101";
  return `You are preparing the class timetable for the Faculty of ${fac.name}, Thal University Bhakkar. Departments: ${departments}. Use only data for this faculty. If a file belongs to another faculty, stop and tell me.
${fac.facultyNotes}
I attached one or more files and a template. Return exactly ONE .xlsx file, however many files I attached, with one sheet "Timetable" and these columns: Faculty, Department, Program, Semester, Section, Day, Start, End, Course Code, Course Title, Teacher, Room, Type, Frequency, Note.
Standard formats:
- Faculty is "${fac.name}". Department must be one of the listed departments above, or "All" if the sheet covers the whole faculty.
- Program: consistent short code or full name (for example "${sampleProgram}").
- Semester: integer 1 to 12 (for example 1, 2, 3).
- Section: "R" for Regular / First Time, "SS" for Self Support / Second Time, and keep "SS1" and "SS2" separate (never merge SS1/SS2 into SS).
- Day: Monday to Sunday.
- Start and End: 24-hour HH:MM text (for example 09:00, 13:30) with End after Start. Never write ambiguous 12-hour times without AM/PM (write 13:30 or 1:30 PM, never bare 1:30).
- Course Code: hyphenated uppercase format (for example "${sampleCode}"), with no extra spaces. Room: trim extra spaces.
- Type: Lecture, Lab, Tutorial, Practical, or blank. Frequency: Weekly or Alternate. Note: optional (may be blank).
Rules: one row per lecture. Join consecutive periods of the same lecture, never across a break. Do not leave blank spacer rows. Never guess or invent: leave the cell blank and report it. Keep names and codes accurate and report suspected typos.
Method: list every file, page, sheet and class first. Use code to read tables and merged cells if you can, and also look at PDF pages visually.
Double check before answering:
1. Re-read the sources from the start, separately from your first pass, and compare every class, day and time.
2. Confirm every filled source cell is represented and no row lacks a source.
3. Check duplicates, clashes, missing classes and counts per program, semester and section.
4. Fix all differences and check again.
Then give the single file and a short report: files read, classes, lectures, counts per program/semester/section, and everything unclear. If you cannot finish every class, say so and do not call the file complete.`;
}

export function buildExamPrompt(faculty) {
  const fac = typeof faculty === "string" ? getFacultyById(faculty) : faculty;
  if (!fac) throw new Error(`Unknown faculty: ${faculty}`);
  const departments = fac.departments.join(", ");
  const sampleProgram = fac.examExamples?.[0]?.[2] || "BS";
  const sampleCode = fac.examExamples?.[0]?.[8] || "CODE-5101";
  return `You are preparing the exam date sheet for the Faculty of ${fac.name}, Thal University Bhakkar. Departments: ${departments}. Use only data for this faculty. If a file belongs to another faculty, stop and tell me.
${fac.facultyNotes}
I attached one or more files and a template. Return exactly ONE .xlsx file with one sheet "Exams" and these columns: Faculty, Department, Program, Semester, Section, Date, Start, End, Course Code, Course Title, Teacher, Room, Starred, Note.
Standard formats:
- Faculty is "${fac.name}". If the sheet covers the whole faculty, Department is "All"; otherwise use one of the listed departments above.
- Program: consistent short code or full name (for example "${sampleProgram}").
- Semester: integer 1 to 12 (for example 1, 2, 3).
- Section: "R" for Regular / First Time, "SS" for Self Support / Second Time, and keep "SS1" and "SS2" separate (never merge SS1/SS2 into SS).
- Date: YYYY-MM-DD text (for example 2026-12-28). Watch the year change carefully.
- Start and End: 24-hour HH:MM text (for example 09:00, 13:30) with End after Start. Never write ambiguous 12-hour times without AM/PM (write 13:30 or 1:30 PM, never bare 1:30).
- Course Code: hyphenated uppercase format (for example "${sampleCode}"), with no extra spaces. Room: trim extra spaces.
- Starred: "Yes" or "No" (or blank). A leading * in the source means Starred "Yes" and must be removed from Course Title. Note: optional (may be blank).
Rules: one row per paper per class. A time written in a header or cell overrides the general time. Empty cells must not shift dates. Never merge neighbouring cells. Do not leave blank spacer rows. Never guess: leave blank and report it.
Double check before answering: read the sources a second time from the start, match every filled cell to exactly one row, verify each date against its header, check counts per program, semester and section, fix differences and check again.
Then give the single file and a short report with classes, papers, counts per program/semester/section, and everything unclear. Never call an incomplete file complete.`;
}
