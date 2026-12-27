package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.party.Member
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.anshbhatt.dotmusic.android.data.party.PartyProtocol
import com.anshbhatt.dotmusic.android.data.party.PartyStatus
import com.anshbhatt.dotmusic.android.data.party.PublicState
import com.anshbhatt.dotmusic.android.data.party.QueueEntry
import com.anshbhatt.dotmusic.android.data.party.Track
import java.text.BreakIterator
import com.anshbhatt.dotmusic.android.data.party.Role as PartyRole

private const val LONGEST_NAME = 32

@Composable
fun ListenTogetherScreen(
    defaultName: String,
    currentVideoId: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val status by PartyClient.status.collectAsStateWithLifecycle()
    val state by PartyClient.state.collectAsStateWithLifecycle()
    val you by PartyClient.you.collectAsStateWithLifecycle()
    val roomId by PartyClient.roomId.collectAsStateWithLifecycle()
    // Kept here, so what was typed is still there when joining didn't work.
    val name = rememberSaveable { mutableStateOf(defaultName.take(LONGEST_NAME)) }
    val invite = rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) { PartyClient.init(context) }
    LaunchedEffect(Unit) { PartyClient.messages.collect { say(context, it) } }

    Column(Modifier.fillMaxSize()) {
        CardPageBar("Listen together", onBack)
        AnimatedContent(
            targetState = status,
            contentKey = { if (it is PartyStatus.Ended) PartyStatus.Idle else it },
            transitionSpec = { fadeIn(tween(Motion.MEDIUM, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "together",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { now ->
            when (now) {
                PartyStatus.Idle, is PartyStatus.Ended -> Lobby(name.value, { name.value = it.take(LONGEST_NAME) }, invite.value, { invite.value = it }, (now as? PartyStatus.Ended)?.reason)
                PartyStatus.Connecting -> Waiting("Joining…")
                PartyStatus.Reconnecting -> Waiting("Reconnecting…")
                PartyStatus.Live -> Room(state, you, roomId, currentVideoId)
            }
        }
    }
}

private fun say(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

@Composable
private fun Lobby(name: String, onName: (String) -> Unit, invite: String, onInvite: (String) -> Unit, endedReason: String?) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    ScrollToTopOnTap(scroll)
    val signature = LocalSkin.current == Skin.SIGNATURE
    val join: () -> Unit = {
        val parsed = PartyProtocol.parseInvite(invite)
        if (parsed != null) {
            focus.clearFocus()
            PartyClient.join(parsed, name.trim())
        } else {
            say(context, "That isn't a Listen Together invite.")
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .meltTop(scroll)
            .verticalScroll(scroll)
            .padding(start = TabEdge, end = TabEdge, top = 8.dp, bottom = barRoom(150.dp)),
    ) {
        if (signature) PosterWord("together", Modifier.padding(bottom = 12.dp))
        if (endedReason != null) ErrorNote(endedReason, Modifier.padding(bottom = 14.dp))
        LobbyCard {
            Text("Your name", style = DotText.BodyStrong.copy(fontSize = DotType.Lg))
            Spacer(Modifier.height(10.dp))
            DotTextField(
                value = name,
                onValueChange = onName,
                placeholder = "What your friends call you",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            MainAction(
                "Start a room", Icons.Rounded.Add,
                onClick = {
                    focus.clearFocus()
                    PartyClient.create(name.trim())
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = name.isNotBlank(),
            )
        }
        OrLine("or join one", Modifier.padding(horizontal = 4.dp, vertical = 18.dp))
        LobbyCard {
            DotTextField(
                value = invite,
                onValueChange = onInvite,
                placeholder = "Invite link",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { join() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            SidePill("Join", join, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && invite.isNotBlank())
        }
        TogetherSteps(Modifier.padding(top = if (signature) 30.dp else 14.dp))
    }
}

/** Signature's poster page has its fields right on the page. */
@Composable
private fun LobbyCard(content: @Composable ColumnScope.() -> Unit) =
    Column(if (LocalSkin.current == Skin.SIGNATURE) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().pageCard(cardShape(24.dp)).padding(CardEdge), content = content)

@Composable
private fun Room(state: PublicState?, you: String?, roomId: String?, currentVideoId: String?) {
    val members = state?.members.orEmpty()
    val people = remember(members) { members.values.sortedWith(compareBy<Member> { it.role != PartyRole.HOST }.thenBy { it.joinedAt }) }
    val me = you?.let { members[it] }
    val canControl = PartyClient.canControl()
    val next = remember(state) { comingUp(state) }
    val list = rememberLazyListState()
    ScrollToTopOnTap(list)
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 8.dp, bottom = barRoom(150.dp)),
        modifier = Modifier.fillMaxSize().meltTop(list),
    ) {
        item(key = "room") { RoomCard(people, me, roomId, locked = state?.locked == true) }
        item(key = "now-title", contentType = "title") { PageSection("Now playing", edge = TabEdge) }
        item(key = "now") {
            val entry = state?.currentEntry
            if (entry != null) NowCard(entry.track, isHere = entry.track.videoId == currentVideoId) else Quiet("Nothing yet. Pick a song anywhere in the app.")
        }
        item(key = "next-title", contentType = "title") { PageSection("Up next", edge = TabEdge) }
        if (next.isEmpty()) item(key = "next-none") { Quiet("Nothing is waiting.") }
        items(next, key = { it.entryId }, contentType = { "entry" }) { entry ->
            EntryRow(
                entry = entry,
                addedBy = entry.addedBy?.let { members[it]?.name },
                canControl = canControl,
                onPlay = { PartyClient.playEntry(entry.entryId) },
                onRemove = { PartyClient.queueRemove(entry.entryId) },
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "people-title", contentType = "title") { PageSection("People (${people.size})", edge = TabEdge) }
        item(key = "people") {
            CardGroup {
                people.forEachIndexed { i, person ->
                    if (i > 0) RowLine()
                    PersonRow(person, isYou = person.id == you, canManage = me?.role == PartyRole.HOST && person.id != you)
                }
            }
        }
    }
}

/** What the room plays after the current song. */
internal fun comingUp(state: PublicState?): List<QueueEntry> =
    if (state == null || state.current < 0) emptyList() else state.queue.drop(state.current + 1)

@Composable
private fun RoomCard(people: List<Member>, me: Member?, roomId: String?, locked: Boolean) {
    val context = LocalContext.current
    CardGroup {
        Column(Modifier.padding(horizontal = CardEdge, vertical = 20.dp)) {
            if (people.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.clearAndSetSemantics { }) {
                    people.take(5).forEach { Face(it.name, 42.dp) }
                    if (people.size > 5) Disc(Modifier.size(42.dp)) { Text("+${people.size - 5}", style = DotText.BodyStrong) }
                }
                Spacer(Modifier.height(16.dp))
            }
            Text("You're in a room", style = DotText.Heading, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(4.dp))
            Text(yourPart(me?.role), style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp))
            Spacer(Modifier.height(18.dp))
            ActionPair(
                main = {
                    MainAction("Share invite", Icons.Rounded.Share, onClick = {
                        if (roomId != null) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, PartyProtocol.inviteUrl(roomId))
                            context.startActivity(Intent.createChooser(send, null))
                        }
                    })
                },
                side = { SidePill("Leave", { PartyClient.leave() }) },
            )
        }
        if (me?.role == PartyRole.HOST) {
            RowLine()
            SwitchRow("Lock the room", "Nobody new can join while it is locked.", locked, { if (it) PartyClient.lock() else PartyClient.unlock() })
        }
    }
}

private fun yourPart(role: PartyRole?): String = when (role) {
    PartyRole.HOST -> "You're the host. What you play, everyone hears."
    PartyRole.CONTROLLER -> "You can choose the music too."
    PartyRole.LISTENER, null -> "You hear what the others hear, at the same time."
}

@Composable
private fun NowCard(track: Track, isHere: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = TabEdge).fillMaxWidth().pageCard(cardShape(24.dp)).padding(12.dp),
    ) {
        ArtOr(thumb(track.thumb.ifBlank { null }, 300), sign = Icons.Rounded.MusicNote, signSize = 30.dp, modifier = Modifier.size(76.dp).clip(cardShape(14.dp)))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            BounceMarquee(AnnotatedString(track.title), DotText.CardTitle, align = Alignment.Start)
            Spacer(Modifier.height(3.dp))
            Text(track.artist, style = DotText.Body.copy(color = Dot.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Playing on this phone too.
        if (isHere) PlayingDot(Modifier.padding(start = 12.dp, end = 6.dp))
    }
}

/** A song that waits. Who may choose the music plays it with a tap and can take it out again. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: QueueEntry,
    addedBy: String?,
    canControl: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menu = LocalSongMenu.current
    val haptics = rememberHaptics()
    val track = entry.track
    val more = {
        val extra = if (canControl) listOf(SongMenuEntry(Icons.Rounded.PlaylistRemove, "Remove from the room", onClick = onRemove)) else emptyList()
        menu?.show(track.toSong(), extra) ?: Unit
    }
    val hold = {
        haptics.hold()
        more()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = canControl || menu != null,
                role = Role.Button,
                onLongClickLabel = "More options",
                onLongClick = hold.takeIf { menu != null },
                onClickLabel = if (canControl) "Play now" else "More options",
                onClick = if (canControl) onPlay else more,
            )
            .padding(start = TabEdge, end = 4.dp, top = 8.dp, bottom = 8.dp),
    ) {
        ArtOr(thumb(track.thumb.ifBlank { null }, 200), sign = Icons.Rounded.MusicNote, signSize = 24.dp, modifier = Modifier.size(56.dp).clip(cardShape(10.dp)))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(track.title, style = DotText.Body.copy(fontSize = DotType.Lg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(track.artist, addedBy?.let { "from $it" }).joinToString(" · "),
                style = DotText.Body.copy(fontSize = DotType.Md, color = Dot.Text2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (menu != null) {
            DotIconButton(Icons.Rounded.MoreVert, "More options for ${track.title}", more, tint = Dot.Text2)
        } else if (canControl) {
            DotIconButton(Icons.Rounded.Close, "Remove ${track.title}", onRemove, tint = Dot.Text2)
        }
    }
}

@Composable
private fun PersonRow(person: Member, isYou: Boolean, canManage: Boolean) {
    var open by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = CardEdge, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Face(person.name, 42.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                if (isYou) "${person.name} (you)" else person.name,
                style = DotText.BodyStrong.copy(fontSize = DotType.Lg),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(if (person.online) person.role.label else "${person.role.label} · away", style = DotText.Body.copy(fontSize = DotType.Md, color = Dot.Text2))
        }
        if (canManage) {
            Box {
                DotIconButton(Icons.Rounded.MoreVert, "Options for ${person.name}", { open = true }, tint = Dot.Text2)
                GlassDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    val controls = person.role == PartyRole.CONTROLLER
                    MenuLine(if (controls) "Remove control" else "Make controller") {
                        open = false
                        if (controls) PartyClient.revoke(person.id) else PartyClient.grant(person.id)
                    }
                    MenuLine("Remove from room") {
                        open = false
                        PartyClient.kick(person.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuLine(text: String, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text, fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) }, onClick = onClick)

/** A person, by their first letter. */
@Composable
private fun Face(name: String, size: Dp) =
    Disc(Modifier.size(size).clearAndSetSemantics { }) { Text(initial(name), style = DotText.BodyStrong.copy(fontSize = DotType.Xl)) }

/** The first letter of a name, whole in every script; an emoji stays one too. */
internal fun initial(name: String): String {
    val text = name.trim()
    if (text.isEmpty()) return "?"
    val end = BreakIterator.getCharacterInstance().run {
        setText(text)
        next()
    }
    return text.substring(0, if (end == BreakIterator.DONE) text.length else end).uppercase()
}

@Composable
private fun Quiet(text: String) =
    Text(text, style = DotText.Body.copy(fontSize = DotType.Lg, lineHeight = 21.sp, color = Dot.Text2), modifier = Modifier.padding(horizontal = TabEdge, vertical = 4.dp))

private val PartyRole.label: String
    get() = when (this) {
        PartyRole.HOST -> "Host"
        PartyRole.CONTROLLER -> "Controller"
        PartyRole.LISTENER -> "Listener"
    }

private fun Track.toSong(): Song = Song(
    videoId = videoId,
    url = "https://music.youtube.com/watch?v=$videoId",
    title = title,
    artist = artist,
    durationSec = duration.toLong().coerceAtLeast(0L),
    thumbnail = thumb.ifBlank { null },
)
