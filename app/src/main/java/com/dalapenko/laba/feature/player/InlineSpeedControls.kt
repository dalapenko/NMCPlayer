package com.dalapenko.laba.feature.player

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dalapenko.laba.R

private const val LIGHT_BACKGROUND_LUMINANCE = 0.5f
private val LIGHT_STEP_FILL = Color(0xFFEEE7FA)

// «1.25×» at titleMedium measures 41.9 dp at fontScale 1; 42.sp keeps the slot covering the
// widest value while it scales with the system font (42.dp would break above fontScale ~1.0).
private val SPEED_VALUE_MIN_WIDTH = 42.sp

@Composable
internal fun InlineSpeedControls(
    speed: Float,
    onShowSpeed: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    compact: Boolean = false,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 24.dp)
            .testTag("speed_control"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpeedAdjustmentControl(speed, onSetSpeed)
        Spacer(Modifier.height(12.dp))
        SpeedActionButton(speed, onShowSpeed)
    }
}

@Composable
private fun SpeedAdjustmentControl(speed: Float, onSetSpeed: (Float) -> Unit) {
    val sliderDescription = stringResource(R.string.control_speed_fine_tune)
    val stepFill = if (MaterialTheme.colorScheme.background.luminance() < LIGHT_BACKGROUND_LUMINANCE) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        // The light-theme step fill has no matching palette token.
        LIGHT_STEP_FILL
    }
    val stepSymbol = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpeedStepButton(
            label = "−",
            tag = "speed_decrease",
            description = stringResource(R.string.control_speed_decrease),
            fill = stepFill,
            symbol = stepSymbol,
            onClick = { onSetSpeed(adjustPlaybackSpeed(speed, -1)) },
        )
        Slider(
            value = speed.coerceIn(PLAYBACK_SPEED_MIN, PLAYBACK_SPEED_MAX),
            onValueChange = onSetSpeed,
            valueRange = PLAYBACK_SPEED_MIN..PLAYBACK_SPEED_MAX,
            modifier = Modifier.weight(1f).testTag("speed_slider")
                .semantics { contentDescription = sliderDescription },
        )
        SpeedStepButton(
            label = "+",
            tag = "speed_increase",
            description = stringResource(R.string.control_speed_increase),
            fill = stepFill,
            symbol = stepSymbol,
            onClick = { onSetSpeed(adjustPlaybackSpeed(speed, 1)) },
        )
    }
}

@Composable
private fun SpeedActionButton(speed: Float, onShowSpeed: () -> Unit) {
    val label = stringResource(R.string.player_action_speed)
    val valueText = stringResource(R.string.control_speed_value, formatPlaybackSpeed(speed))
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val valueMinWidth = with(LocalDensity.current) { SPEED_VALUE_MIN_WIDTH.toDp() }
    Box(
        modifier = Modifier.height(48.dp)
            .clickable(onClick = onShowSpeed)
            .testTag("speed_open")
            .semantics {
                contentDescription = "$label $valueText"
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.heightIn(min = 40.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Row(
                modifier = Modifier.fillMaxHeight().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = valueText,
                    modifier = Modifier.widthIn(min = valueMinWidth).testTag("speed_value"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = labelColor,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun SpeedStepButton(
    label: String,
    tag: String,
    description: String,
    fill: Color,
    symbol: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier.size(56.dp, 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Mirror the seek IconButton pattern: 40 dp visual, circular clipped ripple,
        // 48 dp minimum layout/touch target. The fill is a background (not an opaque
        // child) so the ripple draws above it.
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .clip(CircleShape)
                .background(fill)
                .clickable(onClick = onClick, role = Role.Button)
                .testTag(tag)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = symbol)
        }
    }
}
