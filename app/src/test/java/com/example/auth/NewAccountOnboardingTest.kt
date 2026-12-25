package com.example.auth

import com.example.viewmodel.hasSavedUserClassProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewAccountOnboardingTest {

    @Test
    fun missingDatabaseDocumentRequiresFacultySelectionOnboarding() {
        assertFalse(
            "User not in database before must go to faculty selection",
            hasSavedUserClassProfile(
                docExists = false,
                role = "student",
                department = "Faculty of Computing",
                programCode = "BSAI",
                teacherKey = null
            )
        )
    }

    @Test
    fun accountDocWithoutSavedRoleRequiresFacultySelectionOnboarding() {
        assertFalse(
            "Account doc with only email/photo and no role must go to faculty selection",
            hasSavedUserClassProfile(
                docExists = true,
                role = null,
                department = null,
                programCode = null,
                teacherKey = null
            )
        )
        assertFalse(
            "Student doc missing programCode must go to faculty selection",
            hasSavedUserClassProfile(
                docExists = true,
                role = "student",
                department = "Faculty of Computing",
                programCode = "",
                teacherKey = null
            )
        )
        assertFalse(
            "Teacher doc missing teacherKey must go to faculty selection",
            hasSavedUserClassProfile(
                docExists = true,
                role = "teacher",
                department = "Faculty of Computing",
                programCode = null,
                teacherKey = "   "
            )
        )
    }

    @Test
    fun existingAccountDocWithStudentOrTeacherProfileSkipsOnboarding() {
        assertTrue(
            "Existing student in database with faculty and program skips onboarding",
            hasSavedUserClassProfile(
                docExists = true,
                role = "student",
                department = "Faculty of Computing",
                programCode = "BSAI",
                teacherKey = null
            )
        )
        assertTrue(
            "Existing teacher in database with teacherKey skips onboarding",
            hasSavedUserClassProfile(
                docExists = true,
                role = "teacher",
                department = "Faculty of Computing",
                programCode = null,
                teacherKey = "dr_asma_rana"
            )
        )
    }
}
