package com.sounddrop.app.ui

import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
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
import com.sounddrop.app.data.Sound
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
    val palette = accentPalette()
    val accent by animateColorAsState(
        targetValue = palette[sound.id.mod(palette.size)],
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "accent"
    )

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        // No handle slot: it would cut the wash off with a bare strip of scrim.
        // The stripe is drawn inside the player instead, over the gradient.
        dragHandle = null
    ) {
        // The player hides the status and navigation bars: it is the whole screen.
        ImmersiveWindow()
        Box(modifier = Modifier.fillMaxSize()) {
            PlayerBackdrop(sound, accent)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = PlayerSpec.gutter)
            ) {
                SheetStripe()
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val side = min(maxWidth.value, maxHeight.value).dp
                    Box(
                        Modifier
                            .shadow(PlayerSpec.artShadow, RoundedCornerShape(PlayerSpec.artCorner))
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.07f),
                                shape = RoundedCornerShape(PlayerSpec.artCorner)
                            )
                    ) {
                        // Skipping to the next sound fades the new cover in over the old one.
                        Crossfade(
                            targetState = sound,
                            animationSpec = tween(420, easing = FastOutSlowInEasing),
                            label = "artwork"
                        ) { shown ->
                            CoverArt(
                                path = shown.coverPath,
                                size = side,
                                corner = PlayerSpec.artCorner
                            )
                        }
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
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(PlayerSpec.playSize)
                            .shadow(18.dp, CircleShape)
                            .background(
                                // Lit from above: the button reads as a sphere, not a sticker.
                                Brush.verticalGradient(
                                    listOf(
                                        lerp(
                                            MaterialTheme.colorScheme.primary,
                                            Color.White,
                                            0.12f
                                        ),
                                        MaterialTheme.colorScheme.primary,
                                        lerp(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.primaryContainer,
                                            0.55f
                                        )
                                    )
                                ),
                                CircleShape
                            )
                    ) {
                        AnimatedContent(
                            targetState = state.isPlaying,
                            contentAlignment = Alignment.Center,
                            transitionSpec = {
                                (
                                    fadeIn(tween(160)) +
                                        scaleIn(
                                            initialScale = 0.72f,
                                            animationSpec = tween(
                                                240,
                                                easing = LinearOutSlowInEasing
                                            )
                                        )
                                    ).togetherWith(
                                    fadeOut(tween(110)) +
                                        scaleOut(targetScale = 0.86f, animationSpec = tween(110))
                                )
                            },
                            label = "playPause"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Rounded.Pause
                                else Icons.Rounded.PlayArrow,
                                contentDescription = if (playing) "Pause" else "Play",
                                modifier = Modifier.size(PlayerSpec.playGlyph)
                            )
                        }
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
                    // Tabs slide a little the way they were chosen, and fade in.
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            val forward = targetState > initialState
                            val enter = slideInHorizontally(
                                animationSpec = tween(300, easing = FastOutSlowInEasing)
                            ) { width -> (width / 14) * if (forward) 1 else -1 } +
                                fadeIn(tween(230, delayMillis = 30))
                            val exit = slideOutHorizontally(
                                animationSpec = tween(240, easing = FastOutSlowInEasing)
                            ) { width -> (-width / 20) * if (forward) 1 else -1 } +
                                fadeOut(tween(140))
                            enter togetherWith exit
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "tabContent"
                    ) { index ->
                        when (index) {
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
                    // Long lists dissolve into the background instead of being cut off.
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(28.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.background
                                    )
                                )
                            )
                    )
                }
            }
        }
    }
}

/**
 * The wash behind the player: one dark tint per sound, cross-faded so changing
 * track reads as a shift in light rather than a cut, plus a soft bloom under
 * the artwork so that light has a source.
 */
@Composable
private fun PlayerBackdrop(sound: Sound, accent: Color) {
    val base = MaterialTheme.colorScheme.background
    val surface = MaterialTheme.colorScheme.surface
    val bloom = MaterialTheme.colorScheme.primary
    val cover = sound.coverPath

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                // Opaque on purpose: the library behind must never show through.
                drawRect(
                    Brush.verticalGradient(
                        0f to lerp(base, accent, 0.95f),
                        0.45f to lerp(base, surface, 0.9f),
                        1f to base
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(bloom.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.24f),
                        radius = size.width * 0.8f
                    )
                )
            }
    ) {
        // The artwork glows behind everything, only light enough to be felt.
        if (cover != null && File(cover).exists()) {
            Crossfade(
                targetState = cover,
                animationSpec = tween(650, easing = FastOutSlowInEasing),
                label = "coverGlow"
            ) { path ->
                AsyncImage(
                    model = File(path),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(70.dp)
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xA00A0A0F),
                                Color(0xD90A0A0F),
                                base
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Four dark, on-brand tints to choose from. Kept in the theme's own hues so the
 * player never drifts away from the rest of the app.
 */
@Composable
private fun accentPalette(): List<Color> {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        listOf(
            scheme.primaryContainer,
            lerp(scheme.background, scheme.primary, 0.22f),
            scheme.secondaryContainer,
            lerp(scheme.background, scheme.secondary, 0.16f)
        )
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
                // The pill slides out of the label it belongs to and back into it.
                val pillWidth by animateDpAsState(
                    targetValue = if (isSelected) PlayerSpec.tabPillWidth else 0.dp,
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 900f),
                    label = "pill"
                )
                Box(
                    Modifier
                        .size(width = pillWidth, height = PlayerSpec.tabPillHeight)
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
            // The queue changes one track at a time, so the tint travels with it.
            val tint by animateColorAsState(
                targetValue = if (current) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                } else {
                    Color.Transparent
                },
                animationSpec = tween(320, easing = FastOutSlowInEasing),
                label = "rowTint"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // No inner horizontal padding: rows line up with the title above.
                    .clip(RoundedCornerShape(PlayerSpec.rowCorner))
                    .background(tint)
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
