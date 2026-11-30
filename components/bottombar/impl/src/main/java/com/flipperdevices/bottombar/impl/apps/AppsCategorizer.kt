package com.flipperdevices.bottombar.impl.apps

import androidx.annotation.DrawableRes
import com.flipperdevices.bottombar.impl.R
import com.flipperdevices.core.ui.res.R as DesignSystem

internal val CATEGORY_ORDER = listOf(
    "Sub-GHz",
    "NFC",
    "RFID",
    "Infrared",
    "GPIO",
    "USB",
    "Bluetooth",
    "Games",
    "Media",
    "Tools",
    "Misc",
    "System"
)

private val FOLDER_TO_CATEGORY = mapOf(
    "sub-ghz" to "Sub-GHz",
    "subghz" to "Sub-GHz",
    "nfc" to "NFC",
    "rfid" to "RFID",
    "lfrfid" to "RFID",
    "125khz" to "RFID",
    "infrared" to "Infrared",
    "ir" to "Infrared",
    "gpio" to "GPIO",
    "wifi" to "GPIO",
    "esp" to "GPIO",
    "usb" to "USB",
    "badusb" to "USB",
    "bad_usb" to "USB",
    "bluetooth" to "Bluetooth",
    "ble" to "Bluetooth",
    "games" to "Games",
    "media" to "Media",
    "music" to "Media",
    "audio" to "Media",
    "tools" to "Tools",
    "misc" to "Misc",
    "examples" to "Misc",
    "settings" to "System",
    "system" to "System",
    "debug" to "System"
)

private val SKIPPED_FOLDERS = setOf(
    "ibutton",
    "assets",
    "data",
    "resources",
    "tmp",
    "cache",
    "logs"
)

private val SYSTEM_OVERRIDE_KEYWORDS = listOf(
    "about",
    "settings",
    "updater",
    "firmware",
    "hello_world",
    "self_test"
)

private val NAME_KEYWORDS = listOf(
    "about" to "System",
    "settings" to "System",
    "config" to "System",
    "updater" to "System",
    "firmware" to "System",
    "subghz" to "Sub-GHz",
    "sub-ghz" to "Sub-GHz",
    "spectrum" to "Sub-GHz",
    "analyzer" to "Sub-GHz",
    "nfc" to "NFC",
    "mifare" to "NFC",
    "rfid" to "RFID",
    "picopass" to "RFID",
    "magspoof" to "RFID",
    "infrared" to "Infrared",
    "remote" to "Infrared",
    "tv-b-gone" to "Infrared",
    "badusb" to "USB",
    "usb" to "USB",
    "hid" to "USB",
    "u2f" to "USB",
    "bluetooth" to "Bluetooth",
    "ble" to "Bluetooth",
    "gpio" to "GPIO",
    "uart" to "GPIO",
    "i2c" to "GPIO",
    "spi" to "GPIO",
    "wifi" to "GPIO",
    "marauder" to "GPIO",
    "wardriver" to "GPIO",
    "snake" to "Games",
    "tetris" to "Games",
    "2048" to "Games",
    "doom" to "Games",
    "game" to "Games",
    "music" to "Media",
    "player" to "Media",
    "video" to "Media",
    "metronome" to "Media",
    "calc" to "Tools",
    "clock" to "Tools",
    "timer" to "Tools",
    "dice" to "Tools",
    "authenticator" to "Tools",
    "totp" to "Tools"
)

internal fun shouldSkipFolder(folderName: String): Boolean {
    val lower = folderName.lowercase()
    return lower.startsWith(".") || lower in SKIPPED_FOLDERS
}

internal fun folderScanPriority(folderName: String): Int {
    val mapped = FOLDER_TO_CATEGORY[folderName.lowercase()]
    return if (mapped != null) categoryRank(mapped) else CATEGORY_ORDER.size
}

internal fun formatAppDisplayName(rawName: String): String {
    if (rawName.isBlank()) return rawName
    return rawName
        .replace('_', ' ')
        .trim()
        .split(Regex("\\s+"))
        .joinToString(" ") { word ->
            if (word.any { it.isUpperCase() }) {
                word
            } else {
                word.replaceFirstChar { it.uppercaseChar() }
            }
        }
}

internal fun categoryOf(app: FapApp): String {
    if (SYSTEM_OVERRIDE_KEYWORDS.any { app.name.contains(it, ignoreCase = true) }) {
        return "System"
    }
    val top = app.folder.substringBefore('/').lowercase()
    val base = FOLDER_TO_CATEGORY[top]
    if (base != null) return base
    val byName = NAME_KEYWORDS.firstOrNull { (kw, _) ->
        app.name.contains(kw, ignoreCase = true)
    }?.second
    return byName ?: "Misc"
}

internal fun categoryRank(category: String): Int {
    val index = CATEGORY_ORDER.indexOf(category)
    return if (index < 0) CATEGORY_ORDER.size else index
}

/**
 * Groups all SD apps into functional category folders (keeping pinned apps visible in their
 * home folder too, so starring an app never makes it disappear unexpectedly from a folder).
 */
internal fun groupAllAppsByCategory(apps: List<FapApp>): List<Pair<String, List<FapApp>>> {
    return apps
        .groupBy { categoryOf(it) }
        .toList()
        .sortedWith(compareBy({ categoryRank(it.first) }, { it.first.lowercase() }))
}

internal fun indexLetterOf(app: FapApp): String {
    val ch = formatAppDisplayName(app.name).firstOrNull()?.uppercaseChar() ?: return "#"
    return if (ch in 'A'..'Z') ch.toString() else "#"
}

internal fun groupAppsAlphabetically(
    apps: List<FapApp>,
    favoritePaths: Set<String>
): List<Pair<String, List<FapApp>>> {
    val result = mutableListOf<Pair<String, List<FapApp>>>()
    val pinned = apps.filter { it.path.toString() in favoritePaths }
        .sortedBy { formatAppDisplayName(it.name).lowercase() }
    if (pinned.isNotEmpty()) {
        result += "★" to pinned
    }
    val byLetter = apps
        .sortedBy { formatAppDisplayName(it.name).lowercase() }
        .groupBy { indexLetterOf(it) }
        .toList()
        .sortedBy { (letter, _) -> if (letter == "#") "\uFFFF" else letter }
    result += byLetter
    return result
}

internal fun filterAppsByQuery(apps: List<FapApp>, query: String): List<FapApp> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return apps
    return apps.filter { app ->
        app.name.contains(trimmed, ignoreCase = true) ||
            formatAppDisplayName(app.name).contains(trimmed, ignoreCase = true) ||
            app.folder.contains(trimmed, ignoreCase = true) ||
            categoryOf(app).contains(trimmed, ignoreCase = true)
    }
}

internal fun filterBuiltInByQuery(apps: List<BuiltInApp>, query: String): List<BuiltInApp> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return apps
    return apps.filter { app ->
        app.title.contains(trimmed, ignoreCase = true) ||
            app.flipperName.contains(trimmed, ignoreCase = true)
    }
}

internal fun categoryColorHex(category: String): Long = when (category) {
    "Sub-GHz" -> 0xFFFF8C29
    "NFC" -> 0xFF21C063
    "RFID" -> 0xFF7B61FF
    "Infrared" -> 0xFFE5484D
    "GPIO" -> 0xFF00A8E8
    "USB" -> 0xFFF5A623
    "Bluetooth" -> 0xFF3B82F6
    "Games" -> 0xFFEC4899
    "Media" -> 0xFFA855F7
    "Tools" -> 0xFF14B8A6
    "System" -> 0xFF64748B
    else -> 0xFF78716C
}

@DrawableRes
internal fun categoryIconRes(category: String): Int = when (category) {
    "Sub-GHz" -> DesignSystem.drawable.ic_fileformat_sub
    "NFC" -> DesignSystem.drawable.ic_fileformat_nfc
    "RFID" -> DesignSystem.drawable.ic_fileformat_rf
    "Infrared" -> DesignSystem.drawable.ic_fileformat_ir
    "GPIO" -> R.drawable.ic_category_gpio
    "USB" -> R.drawable.ic_category_usb
    "Bluetooth" -> DesignSystem.drawable.ic_bluetooth
    "Games" -> R.drawable.ic_category_games
    "Media" -> R.drawable.ic_category_media
    "Tools" -> R.drawable.ic_tools
    "System" -> R.drawable.ic_category_system
    else -> R.drawable.ic_archive
}
