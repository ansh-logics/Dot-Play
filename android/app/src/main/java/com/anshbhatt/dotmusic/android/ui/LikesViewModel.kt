package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anshbhatt.dotmusic.android.DotApp
import com.anshbhatt.dotmusic.android.data.LikeStatus
import com.anshbhatt.dotmusic.android.data.LikeStore
import com.anshbhatt.dotmusic.android.data.Likes
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneLikes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class LikesViewModel(app: Application) : AndroidViewModel(app) {
    private val authStore = (app as DotApp).authStore

    private fun cookie(): String? = if (authStore.isSignedIn) authStore.cookie else null
    private fun authUser(): String? = authStore.authUser

    private val store = LikeStore(
        fetch = { id ->
            if (PhoneId.isSong(id)) {
                if (id in PhoneLikes.ids.value) LikeStatus.LIKE else LikeStatus.INDIFFERENT
            } else {
                Likes.fetch(id, cookie(), authUser())
            }
        },
        rate = { id, s -> if (PhoneId.isSong(id)) PhoneLikes.set(id, s == LikeStatus.LIKE) else Likes.rate(id, s, cookie(), authUser()) },
    )

    val statuses: StateFlow<Map<String, LikeStatus>> = store.statuses

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun ensure(videoId: String) {
        if (!canLike(videoId)) return
        viewModelScope.launch {
            store.ensure(videoId)
        }
    }

    fun toggle(videoId: String) {
        viewModelScope.launch {
            if (!canLike(videoId)) {
                _messages.emit("Sign in to like songs")
                return@launch
            }
            val next = if (statuses.value[videoId] == LikeStatus.LIKE) {
                LikeStatus.INDIFFERENT
            } else {
                LikeStatus.LIKE
            }
            try {
                store.set(videoId, next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _messages.emit("Couldn't update the like")
            }
        }
    }

    /** Hearts on songs from this phone stay on it, so they need no account. */
    private fun canLike(videoId: String): Boolean = authStore.isSignedIn || PhoneId.isSong(videoId)

    fun clear() {
        store.clear()
    }
}
