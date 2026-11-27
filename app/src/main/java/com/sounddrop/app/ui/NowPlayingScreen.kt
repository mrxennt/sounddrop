package com.sounddrop.app.ui

import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import com.sounddrop.app.audio.PlayerController
import com.sounddrop.app.util.formatDuration
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

private val PLAYER_TABS = listOf("Up Next", "Details", "Options")

/**
 * The immersive player: pulled up from the stripe under the mini player, it covers
 * the screen with the current sound's artwork, the scrubber, the transport row and
 * tabs for the queue, the sound's details and the playback options.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    state: PlayerController.State,
    peaks: IntArray?,
    onClose: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onJump: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onSleep: (Int) -> Unit,
    onOpenSource: () -> Unit,
    onTrim: () -> Unit
) {
    val sound = state.current ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = { SheetStripe() }
    ) {
        // The player hides the status and navigation bars: it is the whole screen.
        ImmersiveWindow()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF241028), Color(0xFF120E19), Color(0xFF0A0A0F))
                    )
                )
        ) {
            // A blurred copy of the artwork sits behind everything for the glow the
            // design has, with a scrim so the text stays readable.
            val cover = sound.coverPath
            if (cover != null && File(cover).exists()) {
                AsyncImage(
                    model = File(cover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(64.dp)
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xCC0A0A0F),
                                    Color(0xE60A0A0F),
                                    Color(0xFF0A0A0F)
                                )
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
            ) {
                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val side = min(maxWidth.value, maxHeight.value).dp
                    Box(Modifier.shadow(28.dp, RoundedCornerShape(30.dp))) {
                        CoverArt(path = sound.coverPath, size = side, corner = 30.dp)
                    }
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    text = sound.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = sound.author.ifBlank { "TikTok" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                WaveformScrubber(
                    peaks = peaks,
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    onSeek = onSeek
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatDuration(state.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = buildString {
                            if (state.speed != 1f) append("${state.speed}x · ")
                            if (state.repeatOne) append("repeat one · ")
                            append(formatDuration(state.durationMs))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = if (state.shuffle) "Shuffle on" else "Shuffle off",
                            tint = if (state.shuffle) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onPrevious) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    FilledIconButton(
                        onClick = onToggle,
                        shape = CircleShape,
                        modifier = Modifier.size(74.dp)
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause
                            else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    IconButton(onClick = onNext) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    IconButton(onClick = onCycleRepeat) {
                        Icon(
                            imageVector = if (state.repeatOne) Icons.Rounded.RepeatOne
                            else Icons.Rounded.Repeat,
                            contentDescription = when {
                                state.repeatOne -> "Repeat one"
                                state.repeatAll -> "Repeat all"
                                else -> "Repeat off"
                            },
                            tint = if (state.repeatMode != 0) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                var tab by remember { mutableIntStateOf(0) }
                TabRow(
                    selectedTabIndex = tab,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    divider = {}
                ) {
                    PLAYER_TABS.forEachIndexed { index, label ->
                        Tab(
                            selected = tab == index,
                            onClick = { tab = index },
                            text = { Text(label, maxLines = 1) }
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxWidth()
                        .padding(bottom = 20.dp)
                ) {
                    when (tab) {
                        0 -> UpNextList(state = state, onJump = onJump)
                        1 -> SoundDetails(
                            state = state,
                            onOpenSource = onOpenSource,
                            onTrim = onTrim
                        )
                        else -> PlaybackOptions(
                            state = state,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onSpeed = onSpeed,
                            onSleep = onSleep
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hides the system bars for as long as the sheet is on screen, and puts them back
 * when it closes. The sheet lives in its own dialog window, so this only affects
 * the player, never the library behind it.
 */
@Composable
private fun ImmersiveWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val controller = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window?.insetsController
        } else {
            null
        }
        if (controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsets.Type.systemBars())
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                controller?.show(WindowInsets.Type.systemBars())
            }
        }
    }
}

/** The small rounded stripe that says "pull me up". */
@Composable
fun SheetStripe() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(width = 46.dp, height = 5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        )
    }
}

@Composable
private fun UpNextList(state: PlayerController.State, onJump: (Int) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(state.queue, key = { _, sound -> sound.id }) { index, sound ->
            val current = index == state.index
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onJump(index) }
                    .background(
                        if (current) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        else Color.Transparent
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverArt(path = sound.coverPath, size = 44.dp, corner = 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = sound.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        color = if (current) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = sound.author.ifBlank { "TikTok" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = formatDuration(sound.durationMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SoundDetails(
    state: PlayerController.State,
    onOpenSource: () -> Unit,
    onTrim: () -> Unit
) {
    val sound = state.current ?: return
    val saved = remember(sound.createdAt) {
        SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(sound.createdAt))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        if (sound.caption.isNotBlank() && sound.caption != sound.title) {
            Text(
                text = sound.caption,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
        }

        Text(
            text = "${state.index + 1} of ${state.queue.size} in the queue · saved $saved",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Played ${sound.playCount} ${if (sound.playCount == 1) "time" else "times"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val tags = sound.tagList
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.take(6).forEach { TagPill(text = it) }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onTrim) {
                Icon(Icons.Rounded.ContentCut, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Cut a ringtone")
            }
            if (sound.sourceUrl.isNotBlank()) {
                FilledTonalButton(onClick = onOpenSource) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Original")
                }
            }
        }
    }
}

@Composable
private fun PlaybackOptions(
    state: PlayerController.State,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSpeed: (Float) -> Unit,
    onSleep: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.shuffle,
                onClick = onToggleShuffle,
                label = { Text("Shuffle") },
                leadingIcon = { Icon(Icons.Rounded.Shuffle, null, Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = state.repeatMode != 0,
                onClick = onCycleRepeat,
                label = {
                    Text(
                        when {
                            state.repeatOne -> "Repeat one"
                            state.repeatAll -> "Repeat all"
                            else -> "Repeat off"
                        }
                    )
                },
                leadingIcon = {
                    Icon(
                        if (state.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        null,
                        Modifier.size(16.dp)
                    )
                }
            )
        }

        Spacer(Modifier.height(12.dp))
        Text("Speed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.75f, 1f, 1.25f, 1.5f).forEach { speed ->
                FilterChip(
                    selected = kotlin.math.abs(state.speed - speed) < 0.01f,
                    onClick = { onSpeed(speed) },
                    label = { Text("${speed}x") }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = state.sleepRemainingMs?.let { "Sleep timer · ${formatDuration(it)} left" }
                ?: "Sleep timer",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 5, 15, 30, 60).forEach { minutes ->
                FilterChip(
                    selected = false,
                    onClick = { onSleep(minutes) },
                    label = { Text(if (minutes == 0) "Off" else "${minutes}m") }
                )
            }
        }
    }
}
