package com.flipperdevices.filemanager.editor.composable.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipperdevices.core.ui.theme.LocalPallet
import com.flipperdevices.core.ui.theme.LocalTypography
import com.flipperdevices.core.ui.theme.composable.FlipperPallet
import com.flipperdevices.filemanager.editor.model.HexString
import com.flipperdevices.filemanager.editor.viewmodel.EditorViewModel

private val CODE_FONT_SIZE = 13.sp
private val CODE_LINE_HEIGHT = 20.sp
private val GUTTER_FONT_SIZE = 11.sp

@Composable
fun LoadedContent(
    state: EditorViewModel.State,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val text = state.hexString.content
    val isHex = state.hexString is HexString.Hex
    val fileName = state.fullPathOnFlipper.name
    val pallet = LocalPallet.current
    val isDark = pallet.text100.luminance() > 0.5f
    val background = if (isDark) Color(0xFF141414) else Color(0xFFFFFFFF)
    val gutterBackground = if (isDark) Color(0xFF1B1B1B) else Color(0xFFF3F3F3)
    val gutterInk = if (isDark) Color(0xFF858585) else Color(0xFF9A9A9A)
    val colors = remember(isDark) { CodeColors.forTheme(isDark) }
    val lines = remember(text, isHex) {
        if (isHex) hexDump(text) else text.split('\n')
    }
    var isEditing by remember { mutableStateOf(false) }
    val gutterWidth = remember(lines.size) {
        (lines.size.toString().length.coerceAtLeast(2) * 9 + 20).dp
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(background)
    ) {
        CodeStatusBar(
            fileName = fileName,
            isHex = isHex,
            lineCount = lines.size,
            charCount = text.length,
            canEdit = state.canEdit,
            isEditing = isEditing,
            background = gutterBackground,
            onToggleEditing = {
                isEditing = !isEditing
            }
        )
        if (isEditing) {
            EditField(
                text = text,
                onTextChange = onTextChange,
                canEdit = state.canEdit,
                pallet = pallet
            )
        } else {
            CodeView(
                lines = lines,
                isHex = isHex,
                colors = colors,
                gutterWidth = gutterWidth,
                gutterBackground = gutterBackground,
                gutterInk = gutterInk,
                textColor = pallet.text100
            )
        }
    }
}

@Composable
private fun CodeStatusBar(
    fileName: String,
    isHex: Boolean,
    lineCount: Int,
    charCount: Int,
    canEdit: Boolean,
    isEditing: Boolean,
    background: Color,
    onToggleEditing: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .background(background)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isHex) "HEX" else languageLabel(fileName),
            style = LocalTypography.current.subtitleB12,
            color = LocalPallet.current.text30
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = if (isHex) {
                "$charCount hex chars"
            } else {
                "$lineCount lines · $charCount chars"
            },
            style = LocalTypography.current.subtitleR12,
            color = LocalPallet.current.text30
        )
        if (canEdit) {
            Spacer(Modifier.width(16.dp))
            Text(
                text = if (isEditing) "Done" else "Edit",
                modifier = Modifier.clickable(onClick = onToggleEditing),
                style = LocalTypography.current.subtitleB12,
                color = LocalPallet.current.accentSecond
            )
        }
    }
}

@Composable
private fun CodeView(
    lines: List<String>,
    isHex: Boolean,
    colors: CodeColors,
    gutterWidth: androidx.compose.ui.unit.Dp,
    gutterBackground: Color,
    gutterInk: Color,
    textColor: Color,
) {
    val horizontalScroll = rememberScrollState()
    SelectionContainer {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            itemsIndexed(lines) { index, line ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "${index + 1}",
                        modifier = Modifier
                            .width(gutterWidth)
                            .background(gutterBackground)
                            .padding(end = 10.dp),
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = GUTTER_FONT_SIZE,
                            lineHeight = CODE_LINE_HEIGHT,
                            color = gutterInk
                        ),
                        textAlign = TextAlign.End
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(horizontalScroll)
                            .padding(start = 12.dp, end = 16.dp)
                    ) {
                        Text(
                            text = if (isHex) {
                                AnnotatedString(line)
                            } else {
                                highlightLine(line, colors)
                            },
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = CODE_FONT_SIZE,
                                lineHeight = CODE_LINE_HEIGHT,
                                color = textColor
                            ),
                            softWrap = false,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditField(
    text: String,
    onTextChange: (String) -> Unit,
    canEdit: Boolean,
    pallet: FlipperPallet,
) {
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        enabled = canEdit,
        readOnly = !canEdit,
        maxLines = Int.MAX_VALUE,
        singleLine = false,
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = CODE_FONT_SIZE,
            lineHeight = CODE_LINE_HEIGHT,
            color = pallet.text100
        ),
        cursorBrush = SolidColor(pallet.accent),
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

private fun languageLabel(fileName: String): String =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "sub" -> "Sub-GHz"
        "nfc" -> "NFC"
        "ir" -> "Infrared"
        "rfid" -> "RFID"
        "badusb", "txt" -> "Plain Text"
        else -> "Text"
    }

private fun hexDump(hexText: String): List<String> {
    val digits = hexText.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
    if (digits.length < 2 || digits.length % 2 != 0) {
        return hexText.split('\n')
    }
    val bytes = digits.chunked(2).map { it.toInt(16) }
    return bytes.chunked(16).mapIndexed { rowIndex, chunk ->
        val offset = (rowIndex * 16).toString(16).uppercase().padStart(8, '0')
        val hex = chunk.joinToString(" ") { it.toString(16).uppercase().padStart(2, '0') }
            .padEnd(16 * 3 - 1)
        val ascii = chunk.map { byte ->
            if (byte in 32..126) byte.toChar() else '.'
        }.joinToString("")
        "$offset  $hex  |$ascii|"
    }.ifEmpty { listOf("00000000") }
}

private class CodeColors(
    val keyword: Color,
    val key: Color,
    val value: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
) {
    companion object {
        fun forTheme(isDark: Boolean): CodeColors = if (isDark) {
            CodeColors(
                keyword = Color(0xFFFFA657),
                key = Color(0xFF9CDCFE),
                value = Color(0xFFB5CEA8),
                string = Color(0xFFCE9178),
                comment = Color(0xFF6A9955),
                number = Color(0xFFD7BA7D),
            )
        } else {
            CodeColors(
                keyword = Color(0xFFB45309),
                key = Color(0xFF0451A5),
                value = Color(0xFF267F3A),
                string = Color(0xFFA31515),
                comment = Color(0xFF008000),
                number = Color(0xFF7A5C00),
            )
        }
    }
}

private fun highlightLine(line: String, colors: CodeColors): AnnotatedString {
    val builder = AnnotatedString.Builder().apply { append(line) }
    val commentIndex = line.indexOf('#')
    val code = if (commentIndex >= 0) line.substring(0, commentIndex) else line

    if (line.trimStart().startsWith("[") && line.trimEnd().endsWith("]")) {
        builder.addStyle(
            SpanStyle(color = colors.keyword, fontWeight = FontWeight.Medium),
            0,
            line.length
        )
        return builder.toAnnotatedString()
    }

    val colonIndex = code.indexOf(':')
    if (colonIndex > 0) {
        val key = code.substring(0, colonIndex)
        if (KEY_PATTERN.matches(key.trim())) {
            builder.addStyle(SpanStyle(color = colors.key), 0, colonIndex + 1)
            builder.addStyle(SpanStyle(color = colors.value), colonIndex + 1, code.length)
        }
    }

    val stringRanges = STRING_PATTERN.findAll(code).map { it.range }.toList()
    stringRanges.forEach { range ->
        builder.addStyle(SpanStyle(color = colors.string), range.first, range.last + 1)
    }
    NUMBER_PATTERN.findAll(code).forEach { match ->
        if (stringRanges.none { match.range.first in it }) {
            builder.addStyle(SpanStyle(color = colors.number), match.range.first, match.range.last + 1)
        }
    }
    if (commentIndex >= 0) {
        builder.addStyle(SpanStyle(color = colors.comment), commentIndex, line.length)
    }
    return builder.toAnnotatedString()
}

private val KEY_PATTERN = Regex("^[A-Za-z0-9_ .-]{1,40}$")
private val STRING_PATTERN = Regex("\"[^\"]*\"")
private val NUMBER_PATTERN = Regex("(?<![A-Za-z0-9_])(0x[0-9A-Fa-f]+|[0-9]{2,})(?![A-Za-z0-9_])")