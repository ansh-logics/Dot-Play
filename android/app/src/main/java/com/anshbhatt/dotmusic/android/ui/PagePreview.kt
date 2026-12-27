package com.anshbhatt.dotmusic.android.ui

import androidx.compose.runtime.Immutable

/** What is already known about a page when its card is tapped: shown at once, while the rest loads. */
@Immutable
data class PagePreview(
    val title: String,
    val art: String? = null,
    val subtitle: String = "",
)
