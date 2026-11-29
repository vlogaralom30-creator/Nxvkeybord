package com.example.ui.keyboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.keyboard.KeyboardMode
import com.example.language.bangla.BanglaLayouts
import com.example.theme.KeyboardPalette

private val BANGLA_NUMBER_ROW = listOf("১", "২", "৩", "৪", "৫", "৬", "৭", "৮", "৯", "০")
private val LATIN_NUMBER_ROW = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

@Composable
private fun RowScope.ProbhatLetterKey(
    layer: List<List<String>>,
    alt: List<List<String>>,
    isShift: Boolean,
    row: Int,
    index: Int,
    keyHeight: Dp,
    palette: KeyboardPalette,
    showKeySubLabels: Boolean,
    popupMode: String,
    onCharTyped: (String) -> Unit
) {
    val ch = layer[row][index]
    // The hint (and long-press result) is the shift-layer character; none while shifted
    val hint = if (isShift) null else alt[row][index].takeIf { it != ch }
    KeyboardKeyView(
        label = ch,
        subLabel = hint,
        showSubLabel = showKeySubLabels,
        popupMode = popupMode,
        isAlphabeticKey = true,
        modifier = Modifier.weight(1f),
        height = keyHeight,
        palette = palette,
        columnIndex = index,
        totalColumns = layer[row].size,
        onTap = { onCharTyped(ch) },
        onLongPress = { hint?.let { onCharTyped(it) } }
    )
}

/**
 * Bangla (Probhat) layout in the same arrangement as Ridmik:
 * number row (Bangla digits, long-press = Latin digit), 12 / 9 / 9 letter keys,
 * shift swaps to the second layer, long-press on any key types its shift-layer character
 * (shown as the small hint in the key corner).
 */
@Composable
fun BanglaKeyLayout(
    isShift: Boolean,
    keyHeight: Dp,
    palette: KeyboardPalette,
    enterLabel: String,
    showEmojiKey: Boolean = true,
    showLanguageKey: Boolean = true,
    showKeySubLabels: Boolean = true,
    popupMode: String = "popup",
    onCharTyped: (String) -> Unit,
    onDelete: () -> Unit,
    onSpace: () -> Unit,
    onSpaceDrag: ((Float) -> Unit)? = null,
    onEnter: () -> Unit,
    onShift: () -> Unit,
    onSwitchMode: (KeyboardMode) -> Unit,
    onLanguageCycle: () -> Unit,
    onLongPressLanguage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layer = if (isShift) BanglaLayouts.PROBHAT_SHIFT else BanglaLayouts.PROBHAT_NORMAL
    val alt = BanglaLayouts.PROBHAT_SHIFT

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp, horizontal = 2.dp)
    ) {
        // Number row: Bangla digits, small Latin digit hint, long-press types the Latin digit
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            BANGLA_NUMBER_ROW.forEachIndexed { index, digit ->
                val latin = LATIN_NUMBER_ROW[index]
                KeyboardKeyView(
                    label = digit,
                    subLabel = latin,
                    showSubLabel = showKeySubLabels,
                    popupMode = popupMode,
                    isAlphabeticKey = true,
                    modifier = Modifier.weight(1f),
                    height = keyHeight,
                    palette = palette,
                    columnIndex = index,
                    totalColumns = 10,
                    onTap = { onCharTyped(digit) },
                    onLongPress = { onCharTyped(latin) }
                )
            }
        }

        // Row 1: 12 keys
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            layer[0].indices.forEach { ProbhatLetterKey(layer, alt, isShift, 0, it, keyHeight, palette, showKeySubLabels, popupMode, onCharTyped) }
        }

        // Row 2: 9 keys, indented half a key each side
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Spacer(modifier = Modifier.weight(0.5f))
            layer[1].indices.forEach { ProbhatLetterKey(layer, alt, isShift, 1, it, keyHeight, palette, showKeySubLabels, popupMode, onCharTyped) }
            Spacer(modifier = Modifier.weight(0.5f))
        }

        // Row 3: [Shift] 9 keys [Backspace]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            KeyboardKeyView(
                label = if (isShift) "⬆" else "⇧",
                modifier = Modifier.weight(1.5f),
                isSpecialAction = true,
                isShiftActive = isShift,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onTap = { onShift() }
            )

            layer[2].indices.forEach { ProbhatLetterKey(layer, alt, isShift, 2, it, keyHeight, palette, showKeySubLabels, popupMode, onCharTyped) }

            KeyboardKeyView(
                label = "⌫",
                modifier = Modifier.weight(1.5f),
                isSpecialAction = true,
                isRepeatable = true,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onTap = { onDelete() }
            )
        }

        // Bottom row: [?১২৩] [emoji] [🌐] [,] [ space (প্রভাত) ] [।] [enter]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            KeyboardKeyView(
                label = "?১২৩",
                modifier = Modifier.weight(1.6f),
                isSpecialAction = true,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onTap = { onSwitchMode(KeyboardMode.NUMBERS) }
            )

            if (showEmojiKey) {
                KeyboardKeyView(
                    label = "😊",
                    modifier = Modifier.weight(1.0f),
                    isSpecialAction = true,
                    height = keyHeight,
                    palette = palette,
                    showSubLabel = showKeySubLabels,
                    popupMode = popupMode,
                    onTap = { onSwitchMode(KeyboardMode.EMOJI) }
                )
            }

            if (showLanguageKey) {
                KeyboardKeyView(
                    label = "🌐",
                    modifier = Modifier.weight(1.0f),
                    isSpecialAction = true,
                    height = keyHeight,
                    palette = palette,
                    showSubLabel = showKeySubLabels,
                    popupMode = popupMode,
                    onTap = { onLanguageCycle() },
                    onLongPress = { onLongPressLanguage() }
                )
            }

            KeyboardKeyView(
                label = ",",
                modifier = Modifier.weight(1.0f),
                isSpecialAction = true,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onTap = { onCharTyped(",") }
            )

            val spaceWeight = when {
                !showEmojiKey && !showLanguageKey -> 5.6f
                !showEmojiKey || !showLanguageKey -> 4.6f
                else -> 3.6f
            }

            KeyboardKeyView(
                label = "প্রভাত",
                modifier = Modifier.weight(spaceWeight),
                isSpaceBar = true,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onHorizontalDrag = onSpaceDrag,
                onTap = { onSpace() },
                onLongPress = { onLongPressLanguage() }
            )

            KeyboardKeyView(
                label = "।",
                modifier = Modifier.weight(1.0f),
                isSpecialAction = true,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onTap = { onCharTyped("।") }
            )

            KeyboardKeyView(
                label = enterLabel,
                modifier = Modifier.weight(1.6f),
                isSpecialAction = true,
                isPrimaryAction = true,
                height = keyHeight,
                palette = palette,
                showSubLabel = showKeySubLabels,
                popupMode = popupMode,
                onTap = { onEnter() }
            )
        }
    }
}
