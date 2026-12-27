// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.pedroprdh.calistonight.app.R
import io.github.pedroprdh.calistonight.input.PictureMode
import io.github.pedroprdh.calistonight.remote.RemoteState

/** How the screen fills the picture, and the ceilings for the stream. */
@Composable
fun PicturePage(model: UiModel, actions: UiActions) {
    Page(
        title = stringResource(R.string.nav_picture),
        action = { ThemeButton(model, actions) },
        first = {
            ModeCard(model, actions)
            ShapeCard(model, actions)
        },
        second = { LimitsCard(model, actions) },
    )
}

@Composable
private fun ModeCard(model: UiModel, actions: UiActions) {
    val settings = model.settings
    Section(title = stringResource(R.string.mode_heading)) {
        val interactive = stringResource(R.string.mode_interactive)
        val media = stringResource(R.string.mode_media)
        Choice(stringResource(R.string.mode_title), listOf(false, true), settings.media, {
            if (it) media else interactive
        }) { actions.changeSettings(settings.copy(media = it)) }
        Text(
            stringResource(if (settings.media) R.string.mode_media_note else R.string.mode_interactive_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ShapeCard(model: UiModel, actions: UiActions) {
    val settings = model.settings
    Section(title = stringResource(R.string.picture_heading)) {
        Text(stringResource(R.string.picture_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
        BoxWithConstraints {
            // On a phone the description needs the room more than the drawing does.
            val narrow = maxWidth < 360.dp
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PictureMode.entries.forEach { mode ->
                    ShapeOption(mode, mode == settings.picture, model.screenAspect, narrow) {
                        actions.changeSettings(settings.copy(picture = mode))
                    }
                }
            }
        }
        val shizukuMissing = model.remote != RemoteState.READY && model.remote != RemoteState.BLOCKED
        if (settings.picture == PictureMode.RESIZE && shizukuMissing) {
            Text(stringResource(R.string.picture_needs_shizuku), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ShapeOption(mode: PictureMode, selected: Boolean, aspect: Float, narrow: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceContainer,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Drawing(mode, aspect, Modifier.width(if (narrow) 80.dp else 112.dp).aspectRatio(PICTURE_ASPECT))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(mode.title()),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(stringResource(mode.note()), style = MaterialTheme.typography.bodySmall)
            }
            if (!narrow) RadioButton(selected = selected, onClick = null)
        }
    }
}

/** A 16:9 picture holding this device's screen, with a circle on it, as each mode shows it. */
@Composable
private fun Drawing(mode: PictureMode, aspect: Float, modifier: Modifier) {
    // The same in both themes: it is a picture of a screen, not part of the interface.
    val screen = Color(0xFF7986E8)
    val mark = Color(0xFFFFCA45)
    Canvas(modifier) {
        drawRoundRect(Color.Black, cornerRadius = CornerRadius(6.dp.toPx()))
        val border = 3.dp.toPx()
        val inner = Size(size.width - 2 * border, size.height - 2 * border)
        val wider = aspect > inner.width / inner.height
        val fitted = if (wider) Size(inner.width, inner.width / aspect) else Size(inner.height * aspect, inner.height)
        val filled = if (wider) Size(inner.height * aspect, inner.height) else Size(inner.width, inner.width / aspect)
        val content = when (mode) {
            PictureMode.FIT -> fitted
            PictureMode.STRETCH, PictureMode.RESIZE -> inner
            PictureMode.CROP -> filled
        }
        val diameter = 0.65f * when (mode) {
            PictureMode.FIT -> minOf(fitted.width, fitted.height)
            PictureMode.CROP -> minOf(filled.width, filled.height)
            PictureMode.STRETCH, PictureMode.RESIZE -> inner.height
        }
        // Only stretching turns the circle into an ellipse.
        val round = if (mode == PictureMode.STRETCH) {
            Size(diameter * inner.width / fitted.width, diameter * inner.height / fitted.height)
        } else {
            Size(diameter, diameter)
        }
        val center = Offset(size.width / 2, size.height / 2)
        clipRect(border, border, border + inner.width, border + inner.height) {
            drawRect(screen, Offset(center.x - content.width / 2, center.y - content.height / 2), content)
            drawOval(mark, Offset(center.x - round.width / 2, center.y - round.height / 2), round)
        }
    }
}

private const val PICTURE_ASPECT = 16f / 9f

@Composable
private fun LimitsCard(model: UiModel, actions: UiActions) {
    val settings = model.settings
    val auto = stringResource(R.string.automatic)
    Section(title = stringResource(R.string.video_heading)) {
        Choice(stringResource(R.string.max_resolution), listOf(0, 720, 1080, 1440), settings.maxHeight, {
            if (it == 0) auto else "${it}p"
        }) { actions.changeSettings(settings.copy(maxHeight = it)) }
        Choice(stringResource(R.string.max_fps), listOf(0, 30, 60), settings.maxFps, {
            if (it == 0) auto else "$it"
        }) { actions.changeSettings(settings.copy(maxFps = it)) }
        Choice(stringResource(R.string.max_bitrate_mbps), listOf(0, 5, 10, 20, 40), settings.maxMbps, {
            if (it == 0) auto else "$it"
        }) { actions.changeSettings(settings.copy(maxMbps = it)) }
        val experimental = stringResource(R.string.codec_experimental)
        Choice(stringResource(R.string.codec), listOf(false, true), settings.hevc, {
            if (it) experimental else "H.264"
        }) { actions.changeSettings(settings.copy(hevc = it)) }
        if (settings.hevc) {
            Text(
                stringResource(R.string.codec_experimental_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Toggle(R.string.adaptive_bitrate, R.string.adaptive_bitrate_note, settings.adaptiveBitrate) {
            actions.changeSettings(settings.copy(adaptiveBitrate = it))
        }
        Toggle(R.string.cool_down, R.string.cool_down_note, settings.coolDown) {
            actions.changeSettings(settings.copy(coolDown = it))
        }
        Toggle(R.string.encrypt_video, R.string.encrypt_video_note, settings.encrypt) {
            actions.changeSettings(settings.copy(encrypt = it))
        }
        Text(
            stringResource(R.string.video_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun <T> Choice(title: String, values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            values.forEachIndexed { index, value ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, values.size),
                    icon = {}, // five options leave no room for a tick
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    // Centred even if a large font leaves room for only part of the text.
                    label = { Text(label(value), maxLines = 1, textAlign = TextAlign.Center) },
                )
            }
        }
    }
}

private fun PictureMode.title() = when (this) {
    PictureMode.FIT -> R.string.picture_fit
    PictureMode.STRETCH -> R.string.picture_stretch
    PictureMode.CROP -> R.string.picture_crop
    PictureMode.RESIZE -> R.string.picture_resize
}

private fun PictureMode.note() = when (this) {
    PictureMode.FIT -> R.string.picture_fit_note
    PictureMode.STRETCH -> R.string.picture_stretch_note
    PictureMode.CROP -> R.string.picture_crop_note
    PictureMode.RESIZE -> R.string.picture_resize_note
}
