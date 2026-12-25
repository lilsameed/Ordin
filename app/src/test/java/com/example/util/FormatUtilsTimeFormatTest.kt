package com.example.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatUtilsTimeFormatTest {

    @Test
    fun formatDisplayTime_24HourFormat() {
        assertEquals("00:00", FormatUtils.formatDisplayTime("00:00", is24Hour = true))
        assertEquals("08:30", FormatUtils.formatDisplayTime("8:30", is24Hour = true))
        assertEquals("12:00", FormatUtils.formatDisplayTime("12:00", is24Hour = true))
        assertEquals("13:45", FormatUtils.formatDisplayTime("13:45", is24Hour = true))
        assertEquals("23:59", FormatUtils.formatDisplayTime("23:59", is24Hour = true))
    }

    @Test
    fun formatDisplayTime_12HourFormat() {
        assertEquals("12:00 AM", FormatUtils.formatDisplayTime("00:00", is24Hour = false))
        assertEquals("8:30 AM", FormatUtils.formatDisplayTime("08:30", is24Hour = false))
        assertEquals("12:00 PM", FormatUtils.formatDisplayTime("12:00", is24Hour = false))
        assertEquals("12:50 PM", FormatUtils.formatDisplayTime("12:50", is24Hour = false))
        assertEquals("1:10 PM", FormatUtils.formatDisplayTime("13:10", is24Hour = false))
        assertEquals("11:59 PM", FormatUtils.formatDisplayTime("23:59", is24Hour = false))
    }

    @Test
    fun formatDisplayTime_invalidInputReturnsOriginal() {
        assertEquals("TBA", FormatUtils.formatDisplayTime("TBA", is24Hour = false))
        assertEquals("25:00", FormatUtils.formatDisplayTime("25:00", is24Hour = true))
    }

    @Test
    fun formatHourLabel_respectsClockSetting() {
        assertEquals("00:00", FormatUtils.formatHourLabel(0, is24Hour = true))
        assertEquals("09:00", FormatUtils.formatHourLabel(9, is24Hour = true))
        assertEquals("14:00", FormatUtils.formatHourLabel(14, is24Hour = true))

        assertEquals("12 AM", FormatUtils.formatHourLabel(0, is24Hour = false))
        assertEquals("9 AM", FormatUtils.formatHourLabel(9, is24Hour = false))
        assertEquals("12 PM", FormatUtils.formatHourLabel(12, is24Hour = false))
        assertEquals("2 PM", FormatUtils.formatHourLabel(14, is24Hour = false))
    }
}
