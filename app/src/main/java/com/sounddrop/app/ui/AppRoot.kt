package com.sounddrop.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.sounddrop.app.SoundDropApp
import com.sounddrop.app.audio.WaveformStore
import com.sounddrop.app.data.PlaylistSummary
import com.sounddrop.app.data.Sound
import com.sounddrop.app.storage.BackupManager
import com.sounddrop.app.storage.ExportTarget
import com.sounddrop.app.storage.Exporter
import com.sounddrop.app.util.SoundSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppRoot(app: SoundDropApp, shareTick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val sounds by app.repository.sounds.collectAsState(initial = emptyList())
    val playlists by app.repository.playlists.collectAsState(initial = emptyList())
    val jobs by app.imports.jobs.collectAsState()
    val playerState by app.player.state.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var openPlaylistId by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(SoundSort.NEWEST) }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var addToPlaylistFor by remember { mutableStateOf<Sound?>(null) }
    var deleteSoundTarget by remember { mutableStateOf<Sound?>(null) }
    var createPlaylistRequested by remember { mutableStateOf(false) }
    var addFromLinkRequested by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deletePlaylistTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var detailId by remember { mutableStateOf<Long?>(null) }
    var trimId by remember { mutableStateOf<Long?>(null) }
    var queueOpen by remember { mutableStateOf(false) }
    var nowPlaying by remember { mutableStateOf(false) }

    val detailSound = sounds.firstOrNull { it.id == detailId }
    val trimSound = sounds.firstOrNull { it.id == trimId }

    val openPlaylist = playlists.firstOrNull { it.id == openPlaylistId }
    val playlistSoundsFlow = remember(openPlaylistId) {
        openPlaylistId?.let { app.repository.playlistSounds(it) } ?: flowOf(emptyList<Sound>())
    }
    val playlistSounds by playlistSoundsFlow.collectAsState(initial = emptyList<Sound>())

    // Waveform for whatever is playing, generated once and cached.
    val currentSound = playerState.current
    var peaks by remember(currentSound?.id) { mutableStateOf<IntArray?>(null) }
    LaunchedEffect(currentSound?.id) {
        val sound = currentSound ?: return@LaunchedEffect
        peaks = withContext(Dispatchers.IO) {
            WaveformStore.load(context, sound.id)
                ?: WaveformStore.build(context, sound.id, sound.audioPath, sound.durationMs)
        }
    }

    val showMessage: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching { BackupManager.export(context, uri, app.repository) }
                result.fold(
                    onSuccess = { stats ->
                        showMessage("Backed up ${stats.sounds} sounds and ${stats.playlists} playlists")
                    },
                    onFailure = { error ->
                        showMessage("Backup failed: ${error.message ?: "unknown error"}")
                    }
                )
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching { BackupManager.restore(context, uri, app.repository) }
                result.fold(
                    onSuccess = { stats ->
                        showMessage("Restored ${stats.sounds} sounds in ${stats.playlists} playlists")
                    },
                    onFailure = { error ->
                        showMessage("Restore failed: ${error.message ?: "unknown error"}")
                    }
                )
            }
        }
    }

    // Arriving from TikTok always lands on the library, where progress is shown.
    LaunchedEffect(shareTick) {
        if (shareTick > 0) {
            tab = 0
            openPlaylistId = null
        }
    }

    // A stopped player has nothing to show, so the full-screen player never lingers.
    LaunchedEffect(playerState.current) {
        if (playerState.current == null) nowPlaying = false
    }

    // Close a detail screen whose playlist disappeared (deleted elsewhere).
    LaunchedEffect(openPlaylistId, playlists) {
        val id = openPlaylistId
        if (id != null && playlists.isNotEmpty() && playlists.none { it.id == id }) {
            openPlaylistId = null
        }
    }

    BackHandler(enabled = openPlaylistId != null) { openPlaylistId = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            Column {
                if (playerState.current != null) {
                    MiniPlayer(
                        state = playerState,
                        peaks = peaks,
                        onToggle = { app.player.toggle() },
                        onNext = { app.player.next() },
                        onPrevious = { app.player.previous() },
                        onSeek = { app.player.seekTo(it) },
                        onClose = { app.player.stop() },
                        onOpenQueue = { queueOpen = true },
                        onExpand = { nowPlaying = true }
                    )
                }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = tab == 0 && openPlaylistId == null,
                        onClick = {
                            tab = 0
                            openPlaylistId = null
                        },
                        icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                        label = { Text("Sounds") }
                    )
                    NavigationBarItem(
                        selected = tab == 1 || openPlaylistId != null,
                        onClick = {
                            tab = 1
                            openPlaylistId = null
                        },
                        icon = { Icon(Icons.Rounded.QueueMusic, contentDescription = null) },
                        label = { Text("Playlists") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (openPlaylistId != null) {
                PlaylistDetailScreen(
                    playlistName = openPlaylist?.name,
                    sounds = playlistSounds,
                    playerState = playerState,
                    onBack = { openPlaylistId = null },
                    onPlay = { list, index -> app.player.play(list, index) },
                    onShuffle = {
                        app.player.play(playlistSounds, 0)
                        if (!app.player.state.value.shuffle) app.player.toggleShuffle()
                    },
                    onRename = { openPlaylist?.let { renameTarget = it } },
                    onDelete = { openPlaylist?.let { deletePlaylistTarget = it } },
                    onRemove = { sound ->
                        val playlistId = openPlaylistId
                        if (playlistId != null) {
                            scope.launch {
                                app.repository.removeFromPlaylist(playlistId, sound.id)
                                showMessage("Removed from playlist")
                            }
                        }
                    },
                    onMove = { sound, delta ->
                        val playlistId = openPlaylistId
                        if (playlistId != null) {
                            scope.launch { app.repository.moveInPlaylist(playlistId, sound.id, delta) }
                        }
                    }
                )
            } else if (tab == 0) {
                LibraryScreen(
                    sounds = sounds,
                    query = query,
                    onQueryChange = { query = it },
                    sort = sort,
                    onSortChange = { sort = it },
                    tagFilter = tagFilter,
                    onTagFilterChange = { tagFilter = it },
                    jobs = jobs,
                    onDismissJob = { app.imports.dismiss(it) },
                    onRetryJob = { app.imports.retry(it) },
                    playerState = playerState,
                    onPlay = { list, index -> app.player.play(list, index) },
                    onAddToPlaylist = { addToPlaylistFor = it },
                    onDownload = { sound ->
                        scope.launch {
                            val result = runCatching {
                                withContext(Dispatchers.IO) { Exporter.export(context, sound) }
                            }
                            result.fold(
                                onSuccess = { path -> showMessage("Saved to $path") },
                                onFailure = { error ->
                                    showMessage("Download failed: ${error.message ?: "unknown error"}")
                                }
                            )
                        }
                    },
                    onTrim = { trimId = it.id },
                    onDetails = { detailId = it.id },
                    onDelete = { deleteSoundTarget = it },
                    onAddFromLink = { addFromLinkRequested = true },
                    onBackup = { backupLauncher.launch("sounddrop-backup.zip") },
                    onRestore = {
                        restoreLauncher.launch(
                            arrayOf("application/zip", "application/octet-stream")
                        )
                    }
                )
            } else {
                PlaylistsScreen(
                    playlists = playlists,
                    onCreate = { createPlaylistRequested = true },
                    onOpen = { openPlaylistId = it },
                    onRename = { renameTarget = it },
                    onDelete = { deletePlaylistTarget = it }
                )
            }
        }
    }

    if (queueOpen) {
        PlayerSheet(
            state = playerState,
            onDismiss = { queueOpen = false },
            onJump = { app.player.jumpTo(it) },
            onToggleShuffle = { app.player.toggleShuffle() },
            onCycleRepeat = { app.player.cycleRepeat() },
            onSpeed = { app.player.setSpeed(it) },
            onSleep = { app.player.setSleepTimer(it) }
        )
    }

    if (nowPlaying && playerState.current != null) {
        NowPlayingScreen(
            state = playerState,
            peaks = peaks,
            onClose = { nowPlaying = false },
            onToggle = { app.player.toggle() },
            onNext = { app.player.next() },
            onPrevious = { app.player.previous() },
            onSeek = { app.player.seekTo(it) },
            onToggleShuffle = { app.player.toggleShuffle() },
            onCycleRepeat = { app.player.cycleRepeat() },
            onJump = { app.player.jumpTo(it) },
            onSpeed = { app.player.setSpeed(it) },
            onSleep = { app.player.setSleepTimer(it) },
            onOpenSource = {
                playerState.current?.let { sound ->
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(sound.sourceUrl))
                        )
                    }
                }
                showMessage("Opening the original post")
            },
            onTrim = {
                nowPlaying = false
                playerState.current?.let { trimId = it.id }
            }
        )
    }

    detailSound?.let { sound ->
        SoundDetailSheet(
            sound = sound,
            onDismiss = { detailId = null },
            onAddTag = { tag ->
                scope.launch {
                    app.repository.setTags(sound.id, (sound.tagList + tag).distinct().joinToString(","))
                }
            },
            onRemoveTag = { tag ->
                scope.launch {
                    app.repository.setTags(
                        sound.id,
                        sound.tagList.filterNot { it == tag }.joinToString(",")
                    )
                }
            },
            onPlay = {
                app.player.play(sounds, sounds.indexOfFirst { it.id == sound.id }.coerceAtLeast(0))
            },
            onOpenSource = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(sound.sourceUrl))
                    )
                }
                showMessage("Opening the original post")
            }
        )
    }

    trimSound?.let { sound ->
        TrimSheet(
            sound = sound,
            onDismiss = { trimId = null },
            onExport = { start, end, fade, target, setDefault ->
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            Exporter.exportTrimmed(context, sound, start, end, fade, target)
                        }
                    }
                    result.fold(
                        onSuccess = { exported ->
                            val message = if (!setDefault) {
                                "Saved to ${exported.relativePath}"
                            } else if (Exporter.setAsDefault(context, exported.uri, ringtoneType(target))) {
                                "Saved and set as default ${target.label.lowercase()}"
                            } else {
                                runCatching {
                                    context.startActivity(Exporter.writeSettingsIntent(context))
                                }
                                "Saved to ${exported.relativePath} — allow Settings access to set it as default"
                            }
                            showMessage(message)
                        },
                        onFailure = { error ->
                            showMessage("Couldn't cut that clip: ${error.message ?: "unknown error"}")
                        }
                    )
                }
            }
        )
    }

    addToPlaylistFor?.let { sound ->
        AddToPlaylistDialog(
            playlists = playlists,
            onAdd = { playlistId ->
                scope.launch {
                    app.repository.addToPlaylist(playlistId, sound.id)
                    showMessage("Added to playlist")
                }
            },
            onCreateAndAdd = { name ->
                scope.launch {
                    val playlistId = app.repository.createPlaylist(name)
                    app.repository.addToPlaylist(playlistId, sound.id)
                    showMessage("Added to new playlist")
                }
            },
            onDismiss = { addToPlaylistFor = null }
        )
    }

    deleteSoundTarget?.let { sound ->
        ConfirmDialog(
            title = "Delete this sound?",
            message = "\"${sound.title}\" is removed from your library and playlists. The audio " +
                "file is deleted too.",
            onConfirm = {
                scope.launch {
                    app.player.stopIfPlaying(sound.id)
                    app.repository.deleteSound(sound)
                    showMessage("Deleted")
                }
            },
            onDismiss = { deleteSoundTarget = null }
        )
    }

    if (createPlaylistRequested) {
        NameDialog(
            title = "New playlist",
            confirmLabel = "Create",
            onConfirm = { name ->
                scope.launch {
                    app.repository.createPlaylist(name)
                    showMessage("Playlist created")
                }
            },
            onDismiss = { createPlaylistRequested = false }
        )
    }

    renameTarget?.let { target ->
        NameDialog(
            title = "Rename playlist",
            confirmLabel = "Save",
            initial = target.name,
            onConfirm = { name ->
                scope.launch {
                    app.repository.renamePlaylist(target.id, name)
                    showMessage("Playlist renamed")
                }
            },
            onDismiss = { renameTarget = null }
        )
    }

    deletePlaylistTarget?.let { target ->
        ConfirmDialog(
            title = "Delete playlist?",
            message = "\"${target.name}\" is deleted. The sounds inside it stay in your library.",
            onConfirm = {
                scope.launch {
                    app.repository.deletePlaylist(target.id)
                    showMessage("Playlist deleted")
                }
            },
            onDismiss = {
                deletePlaylistTarget = null
                if (openPlaylistId == target.id) openPlaylistId = null
            }
        )
    }

    if (addFromLinkRequested) {
        val prefill = remember {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clipText = clipboard?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
                .orEmpty()
            if (clipText.contains("http", ignoreCase = true)) clipText else ""
        }
        LinkDialog(
            initial = prefill,
            onImport = { text ->
                app.imports.submit(text)
                tab = 0
                openPlaylistId = null
            },
            onDismiss = { addFromLinkRequested = false }
        )
    }
}

private fun ringtoneType(target: ExportTarget): Int = when (target) {
    ExportTarget.NOTIFICATION -> RingtoneManager.TYPE_NOTIFICATION
    ExportTarget.ALARM -> RingtoneManager.TYPE_ALARM
    else -> RingtoneManager.TYPE_RINGTONE
}
