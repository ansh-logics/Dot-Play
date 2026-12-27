package com.anshbhatt.dotmusic.android.data.party

object Suggestions {
    const val SUGGEST_WHEN_LEFT = 1
    const val SUGGEST_COUNT = 10
    const val MAX_QUEUE_SIZE = 200

    fun due(state: PublicState, alreadySuggestedFor: String?): Boolean {
        val current = state.currentEntry ?: return false
        val anchor = state.anchor ?: return false
        if (!anchor.playing) return false
        if (current.entryId == alreadySuggestedFor) return false
        val upcomingCount = state.queue.size - (state.current + 1)
        if (upcomingCount > SUGGEST_WHEN_LEFT) return false
        if (state.queue.size >= MAX_QUEUE_SIZE) return false
        return true
    }
}
