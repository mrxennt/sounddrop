package com.sounddrop.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sounddrop.app.audio.PlayerController
import com.sounddrop.app.data.Sound

@Composable
fun PlaylistDetailScreen(
    playlistName: String?,
    sounds: List<Sound>,
    playerState: PlayerController.State,
    onBack: () -> Unit,
    onPlay: (List<Sound>, Int) -> Unit,
    onShuffle: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onRemove: (Sound) -> Unit,
    onMove: (Sound, Int) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = playlistName ?: "Playlist",
            subtitle = if (sounds.isEmpty()) "Empty playlist"
            else "${sounds.size} sounds · play all or shuffle",
            onBack = onBack,
            actions = {
                IconButton(onClick = { onPlay(sounds, 0) }, enabled = sounds.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play all",
                        tint = if (sounds.isEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        }
                    )
                }
                IconButton(onClick = onShuffle, enabled = sounds.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (sounds.isEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        }
                    )
                }
                IconButton(onClick = onRename) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Rename playlist",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete playlist",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        )

        if (sounds.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.QueueMusic,
                title = "Nothing here yet",
                message = "In your library, tap the ⋮ next to a sound and choose \"Add to playlist\".",
                actionLabel = "Back to playlists",
                onAction = onBack
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(sounds, key = { it.id }) { sound ->
                    val index = sounds.indexOf(sound)
                    SoundRow(
                        sound = sound,
                        isCurrent = playerState.current?.id == sound.id,
                        isPlaying = playerState.isPlaying,
                        onClick = { onPlay(sounds, index) },
                        onAddToPlaylist = {},
                        onDownload = {},
                        onTrim = {},
                        onDetails = {},
                        onDelete = { onRemove(sound) },
                        trailing = {
                            Row {
                                IconButton(
                                    onClick = { onMove(sound, -1) },
                                    enabled = index > 0
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Move up",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onMove(sound, 1) },
                                    enabled = index < sounds.lastIndex
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Move down",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onRemove(sound) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = "Remove from playlist",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
