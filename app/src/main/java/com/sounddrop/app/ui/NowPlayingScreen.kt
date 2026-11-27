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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * The player's measurement and type decisions, in one place: a 4/8/12/16/20/24
 * rhythm on a single 24dp gutter, a four-step type ramp (title, artist, time,
 * label) and the three tiers of the transport row.
 */
private object PlayerSpec {
    val gutter = 24.dp

    val artToTitle = 24.dp
    val titleToArtist = 6.dp
    val artistToScrubber = 20.dp
    val scrubberToTimes = 4.dp
    val timesToTransport = 12.dp
    val transportToTabs = 20.dp
    val tabsToContent = 8.dp

    val artCorner = 30.dp
    val artShadow = 28.dp

    val playSize = 76.dp
    val playGlyph = 34.dp
    val skipGlyph = 32.dp
    val auxGlyph = 24.dp

    val tabHeight = 44.dp
    val tabPillWidth = 18.dp
    val tabPillHeight = 3.dp

    val rowCorner = 14.dp

    /** Title: the one piece of type that is allowed to be loud. */
    @Composable
    fun title() = MaterialTheme.typography.headlineSmall.copy(
        fontSize = 26.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp
    )

    /** Artist: quiet, so the title keeps its rank. */
    @Composable
    fun artist() = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp
    )

    /** Times: tabular figures so the digits don't shuffle as playback ticks. */
    @Composable
    fun time() = MaterialTheme.typography.labelSmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
        letterSpacing = 0.2.sp
    )

    @Composable
    fun tab(selected: Boolean) = MaterialTheme.typography.labelLarge.copy(
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        letterSpacing = 0.1.sp
    )

    @Composable
    fun rowTitle(current: Boolean) = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 15.sp,
        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium
    )

    @Composable
    fun rowMeta() = MaterialTheme.typography.bodySmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp
    )

    @Composable
    fun section() = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
}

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
                    // Opaque on purpose: the library behind must never show through.
                    Brush.verticalGradient(
                        listOf(
                            lerp(
                                MaterialTheme.colorScheme.background,
                                MaterialTheme.colorScheme.primaryContainer,
                                0.9f
                            ),
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
        ) {
            // The artwork glows behind everything, only light enough to be felt.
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
                                    Color(0xA00A0A0F),
                                    Color(0xD90A0A0F),
                                    MaterialTheme.colorScheme.background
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
                    .padding(horizontal = PlayerSpec.gutter)
                    .padding(top = 8.dp)
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val side = min(maxWidth.value, maxHeight.value).dp
                    Box(Modifier.shadow(PlayerSpec.artShadow, RoundedCornerShape(PlayerSpec.artCorner))) {
                        CoverArt(
                            path = sound.coverPath,
                            size = side,
                            corner = PlayerSpec.artCorner
                        )
                    }
                }

                Spacer(Modifier.height(PlayerSpec.artToTitle))
                Text(
                    text = sound.title,
                    style = PlayerSpec.title(),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(PlayerSpec.titleToArtist))
                Text(
                    text = sound.author.ifBlank { "TikTok" },
                    style = PlayerSpec.artist(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(PlayerSpec.artistToScrubber))
                WaveformScrubber(
                    peaks = peaks,
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    onSeek = onSeek
                )
                Spacer(Modifier.height(PlayerSpec.scrubberToTimes))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatDuration(state.positionMs),
                        style = PlayerSpec.time(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatDuration(state.durationMs),
                        style = PlayerSpec.time(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(PlayerSpec.timesToTransport))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Third tier: the modifiers, small and quiet until they are on.
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = if (state.shuffle) "Shuffle on" else "Shuffle off",
                            tint = if (state.shuffle) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Second tier: skipping.
                    IconButton(onClick = onPrevious) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            modifier = Modifier.size(PlayerSpec.skipGlyph)
                        )
                    }
                    // First tier: the one thing the screen is for.
                    FilledIconButton(
                        onClick = onToggle,
                        shape = CircleShape,
                        modifier = Modifier.size(PlayerSpec.playSize)
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause
                            else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(PlayerSpec.playGlyph)
                        )
                    }
                    IconButton(onClick = onNext) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            modifier = Modifier.size(PlayerSpec.skipGlyph)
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

                Spacer(Modifier.height(PlayerSpec.transportToTabs))
                var tab by remember { mutableIntStateOf(0) }
                PlayerTabs(selected = tab, onSelect = { tab = it })
                Spacer(Modifier.height(PlayerSpec.tabsToContent))

                Box(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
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

/** Tabs as quiet labels with a short pill under the one that is open. */
@Composable
private fun PlayerTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(PlayerSpec.tabHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PLAYER_TABS.forEachIndexed { index, label ->
            val isSelected = index == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(index) }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    style = PlayerSpec.tab(isSelected),
                    color = if (isSelected) MaterialTheme.colorScheme.onBackground
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .size(width = PlayerSpec.tabPillWidth, height = PlayerSpec.tabPillHeight)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                        )
                )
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
                    // No inner horizontal padding: rows line up with the title above.
                    .clip(RoundedCornerShape(PlayerSpec.rowCorner))
                    .background(
                        if (current) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        else Color.Transparent
                    )
                    .clickable { onJump(index) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverArt(path = sound.coverPath, size = 44.dp, corner = 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = sound.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = PlayerSpec.rowTitle(current),
                        // One signal for "this is the one that's loaded": the row tint.
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = sound.author.ifBlank { "TikTok" },
                        style = PlayerSpec.rowMeta(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = formatDuration(sound.durationMs),
                    style = PlayerSpec.rowMeta(),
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
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(12.dp))
        }

        Text(
            text = "${state.index + 1} of ${state.queue.size} in the queue · saved $saved",
            style = PlayerSpec.rowMeta(),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Played ${sound.playCount} ${if (sound.playCount == 1) "time" else "times"}",
            style = PlayerSpec.rowMeta(),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val tags = sound.tagList
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.take(6).forEach { TagPill(text = it) }
            }
        }

        Spacer(Modifier.height(16.dp))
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

        Spacer(Modifier.height(16.dp))
        Text("Speed", style = PlayerSpec.section())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.75f, 1f, 1.25f, 1.5f).forEach { speed ->
                FilterChip(
                    selected = kotlin.math.abs(state.speed - speed) < 0.01f,
                    onClick = { onSpeed(speed) },
                    label = { Text("${speed}x") }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = state.sleepRemainingMs?.let { "Sleep timer · ${formatDuration(it)} left" }
                ?: "Sleep timer",
            style = PlayerSpec.section()
        )
        Spacer(Modifier.height(8.dp))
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
