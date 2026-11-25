package com.sounddrop.app.util

import com.sounddrop.app.data.Sound

/** Library orderings, exposed in the header menu. */
enum class SoundSort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    TITLE("Title A–Z"),
    LONGEST("Longest first"),
    MOST_PLAYED("Most played")
}

fun List<Sound>.sortedFor(option: SoundSort): List<Sound> = when (option) {
    SoundSort.NEWEST -> sortedByDescending { it.createdAt }
    SoundSort.OLDEST -> sortedBy { it.createdAt }
    SoundSort.TITLE -> sortedBy { it.title.lowercase() }
    SoundSort.LONGEST -> sortedByDescending { it.durationMs }
    SoundSort.MOST_PLAYED -> sortedByDescending { it.playCount }
}
