package com.example

import com.example.model.ClassInfo
import com.example.ui.components.buildShiftOptionsForClasses
import com.example.ui.components.formatReadableProgramName
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassStepWizardLogicTest {

    @Test
    fun formatReadableProgramName_convertsUnderscoreCodesToReadableNames() {
        assertEquals("BS Chemistry", formatReadableProgramName("BS_CHEMISTRY", "BS_CHEMISTRY"))
        assertEquals("BS Chemistry", formatReadableProgramName("", "BS_CHEMISTRY"))
        assertEquals("BS Chemistry", formatReadableProgramName("BS Chemistry", "BS_CHEMISTRY"))
        assertEquals("BS Computer Science", formatReadableProgramName("BSCS", "BSCS"))
        assertEquals("BS Computer Science", formatReadableProgramName("BS Computer Science", "BSCS"))
        assertEquals("BS Biological Sciences", formatReadableProgramName("BS_BIOLOGICAL_SCIENCES", "BS_BIOLOGICAL_SCIENCES"))
        assertEquals("BBA", formatReadableProgramName("BBA", "BBA"))
        assertEquals("BS Organic Chemistry", formatReadableProgramName("BS_ORGANIC_CHEMISTRY", "BS_ORGANIC_CHEMISTRY"))
    }

    @Test
    fun buildShiftOptions_onlyFirstTime_returnsSingleOptionForAutoSelect() {
        val classes = listOf(
            ClassInfo(
                id = "BS_CHEMISTRY-1-R",
                label = "BS Chemistry 1st R",
                programCode = "BS_CHEMISTRY",
                program = "BS Chemistry",
                semester = 1,
                shift = "regular",
                section = "R",
                faculty = "Sciences",
                department = "Chemistry"
            )
        )

        val options = buildShiftOptionsForClasses(classes)
        assertEquals(1, options.size)
        assertEquals("regular", options[0].shift)
        assertEquals("R", options[0].section)
        assertEquals("First Time", options[0].title)
    }

    @Test
    fun buildShiftOptions_onlySecondTime_returnsSingleOptionForAutoSelect() {
        val classes = listOf(
            ClassInfo(
                id = "BS_PHYSICS-3-SS",
                label = "BS Physics 3rd SS",
                programCode = "BS_PHYSICS",
                program = "BS Physics",
                semester = 3,
                shift = "second",
                section = "SS",
                faculty = "Sciences",
                department = "Physics"
            )
        )

        val options = buildShiftOptionsForClasses(classes)
        assertEquals(1, options.size)
        assertEquals("second", options[0].shift)
        assertEquals("SS", options[0].section)
        assertEquals("Second Time (SS)", options[0].title)
    }

    @Test
    fun buildShiftOptions_bothShifts_returnsBothInOrder() {
        val classes = listOf(
            ClassInfo(
                id = "BSCS-1-SS",
                label = "BSCS 1ST SS",
                programCode = "BSCS",
                program = "BS Computer Science",
                semester = 1,
                shift = "second",
                section = "SS",
                faculty = "Computing",
                department = "Computer Science & Information Technology"
            ),
            ClassInfo(
                id = "BSCS-1-R",
                label = "BSCS 1ST R",
                programCode = "BSCS",
                program = "BS Computer Science",
                semester = 1,
                shift = "regular",
                section = "R",
                faculty = "Computing",
                department = "Computer Science & Information Technology"
            )
        )

        val options = buildShiftOptionsForClasses(classes)
        assertEquals(2, options.size)
        assertEquals("regular", options[0].shift)
        assertEquals("First Time", options[0].title)
        assertEquals("second", options[1].shift)
        assertEquals("Second Time (SS)", options[1].title)
    }

    @Test
    fun buildShiftOptions_multipleSecondTimeSections_listsEachSectionDirectly() {
        val classes = listOf(
            ClassInfo(
                id = "BSCS-5-R",
                label = "BSCS 5TH R",
                programCode = "BSCS",
                program = "BS Computer Science",
                semester = 5,
                shift = "regular",
                section = "R",
                faculty = "Computing",
                department = "Computer Science & Information Technology"
            ),
            ClassInfo(
                id = "BSCS-5-SS1",
                label = "BSCS 5TH SS1",
                programCode = "BSCS",
                program = "BS Computer Science",
                semester = 5,
                shift = "second",
                section = "SS1",
                faculty = "Computing",
                department = "Computer Science & Information Technology"
            ),
            ClassInfo(
                id = "BSCS-5-SS2",
                label = "BSCS 5TH SS2",
                programCode = "BSCS",
                program = "BS Computer Science",
                semester = 5,
                shift = "second",
                section = "SS2",
                faculty = "Computing",
                department = "Computer Science & Information Technology"
            )
        )

        val options = buildShiftOptionsForClasses(classes)
        assertEquals(3, options.size)
        assertEquals("First Time", options[0].title)
        assertEquals("Second Time (SS1)", options[1].title)
        assertEquals("SS1", options[1].section)
        assertEquals("Second Time (SS2)", options[2].title)
        assertEquals("SS2", options[2].section)
    }
}
