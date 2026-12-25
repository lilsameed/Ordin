package com.example

import androidx.compose.ui.geometry.Offset
import com.example.ui.components.clampCropOffset
import com.example.ui.screens.splitFullName
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountSettingsLogicTest {

    @Test
    fun splitFullName_singleNameLeavesLastNameEmpty() {
        val (first, last) = splitFullName("Sameed")
        assertEquals("Sameed", first)
        assertEquals("", last)
    }

    @Test
    fun splitFullName_twoPartNameSplitsFirstAndLast() {
        val (first, last) = splitFullName("Sameed Javed")
        assertEquals("Sameed", first)
        assertEquals("Javed", last)
    }

    @Test
    fun splitFullName_multiPartNameKeepsRemainingAsLastName() {
        val (first, last) = splitFullName("Muhammad Ali Khan")
        assertEquals("Muhammad", first)
        assertEquals("Ali Khan", last)
    }

    @Test
    fun splitFullName_accountPlaceholderReturnsEmptyPair() {
        val (first, last) = splitFullName("Account")
        assertEquals("", first)
        assertEquals("", last)
    }

    @Test
    fun clampCropOffset_unzoomedSquareAllowsNoPan() {
        val result = clampCropOffset(
            offset = Offset(120f, -80f),
            imageWidth = 1000f,
            imageHeight = 1000f,
            cropDiameter = 500f,
            scale = 1f
        )
        assertEquals(0f, result.x, 0.01f)
        assertEquals(0f, result.y, 0.01f)
    }

    @Test
    fun clampCropOffset_zoomedSquareClampsToEdges() {
        val result = clampCropOffset(
            offset = Offset(500f, -500f),
            imageWidth = 1000f,
            imageHeight = 1000f,
            cropDiameter = 500f,
            scale = 2f
        )
        // Drawn size = 1000, crop = 500 => max pan = (1000 - 500) / 2 = 250
        assertEquals(250f, result.x, 0.01f)
        assertEquals(-250f, result.y, 0.01f)
    }

    @Test
    fun clampCropOffset_landscapeImageAllowsHorizontalPanAt1x() {
        val result = clampCropOffset(
            offset = Offset(400f, 100f),
            imageWidth = 2000f,
            imageHeight = 1000f,
            cropDiameter = 500f,
            scale = 1f
        )
        // Base scale = 0.5 => drawn = 1000 x 500 => maxPanX = 250, maxPanY = 0
        assertEquals(250f, result.x, 0.01f)
        assertEquals(0f, result.y, 0.01f)
    }
}
