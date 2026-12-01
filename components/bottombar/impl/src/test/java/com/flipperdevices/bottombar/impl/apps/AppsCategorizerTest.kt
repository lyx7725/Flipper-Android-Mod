package com.flipperdevices.bottombar.impl.apps

import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsCategorizerTest {

    @Test
    fun `about and settings go to System at the very end`() {
        val apps = listOf(
            FapApp("About", "/ext/apps/About/about.fap".toPath(), "About"),
            FapApp("2048", "/ext/apps/Games/2048.fap".toPath(), "Games"),
            FapApp("SubGHz_Analyzer", "/ext/apps/Sub-GHz/analyzer.fap".toPath(), "Sub-GHz"),
            FapApp("NFC_Magic", "/ext/apps/NFC/nfc_magic.fap".toPath(), "NFC"),
            FapApp("RandomTool", "/ext/apps/Unknown/random.fap".toPath(), "Unknown")
        )

        val grouped = groupAllAppsByCategory(apps)
        assertEquals(
            listOf("Sub-GHz", "NFC", "Games", "Misc", "System"),
            grouped.map { it.first }
        )
        assertEquals(listOf("About"), grouped.last().second.map { it.name })
    }

    @Test
    fun `usb category name is plain USB without BadUSB`() {
        val apps = listOf(
            FapApp("USB_HID", "/ext/apps/USB/usb_hid.fap".toPath(), "USB"),
            FapApp("BadKB", "/ext/apps/BadUSB/badkb.fap".toPath(), "BadUSB")
        )

        val grouped = groupAllAppsByCategory(apps)
        assertEquals(listOf("USB"), grouped.map { it.first })
        assertEquals(2, grouped.first().second.size)
        assertFalse(CATEGORY_ORDER.any { it.contains("BadUSB", ignoreCase = true) })
    }

    @Test
    fun `alphabetical grouping puts pinned first and numbers under hash at end`() {
        val nfcPath = "/ext/apps/NFC/nfc_magic.fap"
        val apps = listOf(
            FapApp("2048", "/ext/apps/Games/2048.fap".toPath(), "Games"),
            FapApp("NFC_Magic", nfcPath.toPath(), "NFC"),
            FapApp("alpha_tool", "/ext/apps/Tools/alpha.fap".toPath(), "Tools")
        )

        val grouped = groupAppsAlphabetically(apps, favoritePaths = setOf(nfcPath))
        assertEquals(listOf("★", "A", "N", "#"), grouped.map { it.first })
        assertEquals(listOf("NFC_Magic"), grouped.first().second.map { it.name })
    }

    @Test
    fun `display name formatting cleans underscores while preserving acronyms`() {
        assertEquals("NFC Magic", formatAppDisplayName("NFC_Magic"))
        assertEquals("USB HID", formatAppDisplayName("USB_HID"))
        assertEquals("Subghz Analyzer", formatAppDisplayName("subghz_analyzer"))
        assertEquals("2048", formatAppDisplayName("2048"))
    }

    @Test
    fun `search filters by app name, formatted name, folder, or category`() {
        val apps = listOf(
            FapApp("Mifare_Nested", "/ext/apps/NFC/mifare.fap".toPath(), "NFC"),
            FapApp("Snake", "/ext/apps/Games/snake.fap".toPath(), "Games"),
            FapApp("USB_Mouse", "/ext/apps/USB/mouse.fap".toPath(), "USB")
        )

        assertEquals(listOf("Mifare_Nested"), filterAppsByQuery(apps, "nfc").map { it.name })
        assertEquals(listOf("Mifare_Nested"), filterAppsByQuery(apps, "mifare nested").map { it.name })
        assertEquals(listOf("Snake"), filterAppsByQuery(apps, "sna").map { it.name })
        assertEquals(listOf("USB_Mouse"), filterAppsByQuery(apps, "usb").map { it.name })
    }

    @Test
    fun `ibutton and hidden folders are skipped during scan`() {
        assertTrue(shouldSkipFolder("ibutton"))
        assertTrue(shouldSkipFolder("iButton"))
        assertTrue(shouldSkipFolder(".git"))
        assertTrue(shouldSkipFolder("assets"))
        assertFalse(shouldSkipFolder("NFC"))
        assertFalse(shouldSkipFolder("USB"))
    }
}
