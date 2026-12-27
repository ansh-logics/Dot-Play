package com.anshbhatt.dotmusic.android.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

/** A page opened on top of a tab. What its card already showed travels along as the preview. */
@Immutable
sealed interface Route {
    /** Which page this is. The preview doesn't count: the same page opened twice has one key. */
    val key: String

    data class Playlist(val id: String, val preview: PagePreview? = null) : Route {
        override val key: String get() = "playlist:$id"
    }

    /** [id] is null when only the name was tapped: the page is open while it is being found. */
    data class Artist(val id: String?, val preview: PagePreview? = null) : Route {
        val name: String get() = preview?.title.orEmpty()
        override val key: String get() = if (id != null) "artist:$id" else "artist-named:$name"
    }

    data object Settings : Route {
        override val key: String get() = "settings"
    }

    data object Remote : Route {
        override val key: String get() = "remote"
    }
}

/** One place in the app: a tab's first page, or the [route] opened at [depth] on top of it. */
@Immutable
data class PageAt(val tab: Tab, val route: Route? = null, val depth: Int = 0) {
    /** What its scroll position and state are kept under while it is out of sight. */
    val key: String get() = if (route == null) tab.name else "${tab.name}/$depth/${route.key}"
}

/** How the screen gets from one page to the next. */
enum class PageMove { PUSH, POP, TAB }

fun pageMove(from: PageAt, to: PageAt): PageMove = when {
    from.tab != to.tab -> PageMove.TAB
    to.depth > from.depth -> PageMove.PUSH
    else -> PageMove.POP
}

/**
 * Where the person is. Every tab keeps the pages opened on top of it, so going to another tab
 * and back finds them as they were left. A change gives a new value; nothing here touches the
 * screen, which is what makes the rules easy to test.
 */
@Immutable
data class NavStacks(
    val tab: Tab = Tab.HOME,
    /** The last tab that isn't Search, for the round button: Search has a button of its own. */
    val mainTab: Tab = Tab.HOME,
    private val stacks: Map<Tab, List<Route>> = emptyMap(),
) {
    val stack: List<Route> get() = stacks[tab].orEmpty()

    /** The page on screen. */
    val page: PageAt get() = PageAt(tab, stack.lastOrNull(), stack.size)

    /** Every page a tab or Back can still lead to. */
    val pages: List<PageAt>
        get() = Tab.entries.flatMap { t ->
            listOf(PageAt(t)) + stacks[t].orEmpty().mapIndexed { i, route -> PageAt(t, route, i + 1) }
        }

    /** Opens a page on top of this tab. A second tap on the same card opens it only once. */
    fun open(route: Route): NavStacks = if (stack.lastOrNull()?.key == route.key) this else with(stack + route)

    /** Goes to a tab as it was left. */
    fun select(next: Tab): NavStacks = copy(tab = next, mainTab = if (next == Tab.SEARCH) mainTab else next)

    /** Goes to a tab's first page, whatever was open on top of it. */
    fun start(next: Tab): NavStacks = select(next).with(emptyList())

    /** A tap on a tab: goes there; on the tab you are on, back to its first page. */
    fun tap(next: Tab): NavStacks = if (next == tab) start(next) else select(next)

    /** A tap on the search button: opens Search, and from its first page goes back to the tab you came from. */
    fun search(): NavStacks = if (tab == Tab.SEARCH && stack.isEmpty()) select(mainTab) else tap(Tab.SEARCH)

    /** What Back leads to: the page below, then Home. Null on Home's first page: Back leaves the app. */
    fun back(): NavStacks? = when {
        stack.isNotEmpty() -> with(stack.dropLast(1))
        tab != Tab.HOME -> select(Tab.HOME)
        else -> null
    }

    /** Takes a page away wherever it is open (a deleted playlist, an artist that wasn't found). */
    fun without(route: Route): NavStacks =
        copy(stacks = stacks.mapValues { (_, routes) -> routes.filter { it.key != route.key } }.filterValues { it.isNotEmpty() })

    /** Only the tabs' first pages: another account has other pages. */
    fun withoutPages(): NavStacks = copy(stacks = emptyMap())

    private fun with(routes: List<Route>): NavStacks =
        copy(stacks = if (routes.isEmpty()) stacks - tab else stacks + (tab to routes))

    /** As plain text, so it survives the activity being made anew: both tabs, then six parts per page. */
    fun save(): List<String> = listOf(tab.name, mainTab.name) + stacks.flatMap { (t, routes) ->
        routes.flatMap { listOf(t.name) + it.save() }
    }

    companion object {
        private const val PARTS = 6

        fun restore(saved: List<String>): NavStacks {
            val tab = saved.getOrNull(0).toTab() ?: return NavStacks()
            val stacks = LinkedHashMap<Tab, List<Route>>()
            saved.drop(2).chunked(PARTS).filter { it.size == PARTS }.forEach { parts ->
                val at = parts[0].toTab() ?: return@forEach
                val route = restoreRoute(parts) ?: return@forEach
                stacks[at] = stacks[at].orEmpty() + route
            }
            return NavStacks(tab, saved.getOrNull(1).toTab() ?: Tab.HOME, stacks)
        }

        val Saver: Saver<NavStacks, Any> = listSaver(save = { it.save() }, restore = { restore(it) })
    }
}

private fun String?.toTab(): Tab? = Tab.entries.firstOrNull { it.name == this }

private fun Route.save(): List<String> = when (this) {
    is Route.Playlist -> listOf("playlist", id) + preview.save()
    is Route.Artist -> listOf("artist", id.orEmpty()) + preview.save()
    Route.Settings -> listOf("settings", "") + null.save()
    Route.Remote -> listOf("remote", "") + null.save()
}

private fun PagePreview?.save(): List<String> = listOf(this?.title.orEmpty(), this?.art.orEmpty(), this?.subtitle.orEmpty())

private fun restoreRoute(parts: List<String>): Route? {
    val (_, kind, id, title, art) = parts
    val preview = if (title.isEmpty()) null else PagePreview(title, art.ifEmpty { null }, parts[5])
    return when (kind) {
        "playlist" -> Route.Playlist(id, preview)
        "artist" -> Route.Artist(id.ifEmpty { null }, preview)
        "settings" -> Route.Settings
        "remote" -> Route.Remote
        else -> null
    }
}
