package com.example.ui.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.keyboard.OneHandedMode
import com.example.theme.KeyboardPalette

/**
 * Side dock control bar for One-Handed Mode (Left/Right)
 */
@Composable
fun OneHandedSideDock(
    mode: OneHandedMode,
    palette: KeyboardPalette,
    onSwitchSide: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(46.dp)
            .fillMaxHeight()
            .padding(vertical = 4.dp, horizontal = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.keyActionBackground.copy(alpha = 0.85f)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        // Switch Side Button (Left <-> Right)
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(palette.keyBackground)
                .clickable { onSwitchSide() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "⇆",
                color = palette.textColor,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Expand / Normal Mode Button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(palette.keyBackground)
                .clickable { onExpand() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "⛶",
                color = palette.textColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Calculates ergonomic thumb curvature offsets for arc-like one-handed layout
 */
object OneHandedArcCalculator {
    fun getArcYOffset(
        rowIndex: Int,
        colIndex: Int,
        totalCols: Int,
        mode: OneHandedMode
    ): Dp {
        if (!mode.isOneHanded || totalCols <= 1) return 0.dp

        // Normalize position from 0.0 to 1.0 across the row
        val normalizedPos = colIndex.toFloat() / (totalCols - 1)

        // Arc curve formula: curve keys higher/lower depending on thumb pivot
        val curveIntensity = 3.5f // dp depth
        return when (mode) {
            OneHandedMode.RIGHT -> {
                // Right thumb pivot at bottom right: keys further left (col 0) curve downwards
                val factor = (1f - normalizedPos) * (1f - normalizedPos)
                (factor * curveIntensity).dp
            }
            OneHandedMode.LEFT -> {
                // Left thumb pivot at bottom left: keys further right curve downwards
                val factor = normalizedPos * normalizedPos
                (factor * curveIntensity).dp
            }
            OneHandedMode.NORMAL -> 0.dp
        }
    }
}
