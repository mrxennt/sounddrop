package com.sounddrop.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sounddrop.app.audio.PlayerController
import com.sounddrop.app.data.Sound
import com.sounddrop.app.imports.ImportManager
import com.sounddrop.app.util.SoundSort
import com.sounddrop.app.util.sortedFor

@Composable
fun LibraryScreen(
    sounds: List<Sound>,
    query: String,
    onQueryChange: (String) -> Unit,
    sort: SoundSort,
    onSortChange: (SoundSort) -> Unit,
    tagFilter: String?,
    onTagFilterChange: (String?) -> Unit,
    jobs: List<ImportManager.Job>,
    onDismissJob: (Long) -> Unit,
    onRetryJob: (Long) -> Unit,
    playerState: PlayerController.State,
    onPlay: (List<Sound>, Int) -> Unit,
    onAddToPlaylist: (Sound) -> Unit,
    onDownload: (Sound) -> Unit,
    onTrim: (Sound) -> Unit,
    onDetails: (Sound) -> Unit,
    onDelete: (Sound) -> Unit,
    onAddFromLink: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val allTags = remember(sounds) {
        sounds.flatMap { it.tagList }.distinct().sortedBy { it.lowercase() }
    }

    val filtered = remember(sounds, query, sort, tagFilter) {
        sounds
            .filter { sound ->
                val matchesQuery = query.isBlank() ||
                    sound.title.contains(query, ignoreCase = true) ||
                    sound.author.contains(query, ignoreCase = true) ||
                    sound.caption.contains(query, ignoreCase = true) ||
                    sound.tagList.any { it.contains(query, ignoreCase = true) }
                val matchesTag = tagFilter == null || sound.tagList.any {
                    it.equals(tagFilter, ignoreCase = true)
                }
                matchesQuery && matchesTag
            }
            .sortedFor(sort)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "SoundDrop",
            subtitle = if (sounds.isEmpty()) {
                "Share a TikTok to start"
            } else {
                "${sounds.size} saved sound${if (sounds.size == 1) "" else "s"}"
            },
            actions = {
                IconButton(onClick = onAddFromLink) {
                    Icon(
                        imageVector = Icons.Rounded.AddLink,
                        contentDescription = "Add from a link",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        Text(
                            text = "Sort by",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp)
                        )
                        SoundSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (option == sort) "✓  ${option.label}" else "     ${option.label}"
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.Sort, null) },
                                onClick = {
                                    menuOpen = false
                                    onSortChange(option)
                                }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Back up library") },
                            leadingIcon = { Icon(Icons.Rounded.Backup, null) },
                            onClick = { menuOpen = false; onBackup() }
                        )
                        DropdownMenuItem(
                            text = { Text("Restore from backup") },
                            leadingIcon = { Icon(Icons.Rounded.Restore, null) },
                            onClick = { menuOpen = false; onRestore() }
                        )
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (jobs.isNotEmpty()) {
                items(jobs, key = { "job-${it.id}" }) { job ->
                    Column(Modifier.padding(bottom = 8.dp)) {
                        ImportJobCard(
                            job = job,
                            onDismiss = { onDismissJob(job.id) },
                            onRetry = { onRetryJob(job.id) }
                        )
                    }
                }
            }

            if (sounds.isNotEmpty()) {
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        placeholder = { Text("Search sounds, authors, tags") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
            }

            if (allTags.isNotEmpty()) {
                item(key = "tags") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = tagFilter == null,
                                onClick = { onTagFilterChange(null) },
                                label = { Text("All") }
                            )
                        }
                        items(allTags) { tag ->
                            FilterChip(
                                selected = tagFilter.equals(tag, ignoreCase = true),
                                onClick = {
                                    onTagFilterChange(if (tagFilter == tag) null else tag)
                                },
                                label = { Text("#$tag") }
                            )
                        }
                    }
                }
            }

            when {
                sounds.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.GraphicEq,
                        title = "No sounds yet",
                        message = "In TikTok, tap Share → SoundDrop. SoundDrop pulls the audio " +
                            "out of the video and keeps it here, ready to play.",
                        actionLabel = "Paste a link instead",
                        onAction = onAddFromLink
                    )
                }

                filtered.isEmpty() -> item(key = "no-results") {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = "Nothing matches",
                        message = "Try another word, another tag, or clear the search to see " +
                            "everything.",
                        actionLabel = "Clear filters",
                        onAction = {
                            onQueryChange("")
                            onTagFilterChange(null)
                        }
                    )
                }

                else -> items(filtered, key = { it.id }) { sound ->
                    SoundRow(
                        sound = sound,
                        isCurrent = playerState.current?.id == sound.id,
                        isPlaying = playerState.isPlaying,
                        onClick = { onPlay(filtered, filtered.indexOf(sound)) },
                        onAddToPlaylist = { onAddToPlaylist(sound) },
                        onDownload = { onDownload(sound) },
                        onTrim = { onTrim(sound) },
                        onDetails = { onDetails(sound) },
                        onDelete = { onDelete(sound) }
                    )
                }
            }

            if (sounds.isNotEmpty()) {
                item(key = "footer") { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}
