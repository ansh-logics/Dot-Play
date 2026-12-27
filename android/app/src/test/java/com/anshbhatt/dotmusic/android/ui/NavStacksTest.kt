package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStacksTest {
    private val drive = Route.Playlist("PL1", PagePreview("Late Drive", "demo://art", "Playlist"))
    private val harbour = Route.Artist("UC1", PagePreview("Low Harbour"))

    @Test
    fun startsOnHome() = assertEquals(PageAt(Tab.HOME), NavStacks().page)

    @Test
    fun aPageOpensOnTopOfItsTab() {
        val nav = NavStacks().open(drive).open(harbour)
        assertEquals(PageAt(Tab.HOME, harbour, 2), nav.page)
        assertEquals(listOf(drive, harbour), nav.stack)
    }

    @Test
    fun aSecondTapOnTheSameCardOpensItOnce() {
        val nav = NavStacks().open(drive)
        assertSame(nav, nav.open(Route.Playlist("PL1")))
    }

    @Test
    fun thePageUnderAnotherMayBeOpenedAgain() {
        val nav = NavStacks().open(harbour).open(drive).open(harbour)
        assertEquals(3, nav.stack.size)
        assertEquals("each has a key of its own", 3, nav.pages.filter { it.route != null }.map { it.key }.toSet().size)
    }

    @Test
    fun aTabIsFoundAsItWasLeft() {
        val nav = NavStacks().open(drive).tap(Tab.LIBRARY).open(harbour).tap(Tab.HOME)
        assertEquals(PageAt(Tab.HOME, drive, 1), nav.page)
        assertEquals(PageAt(Tab.LIBRARY, harbour, 1), nav.tap(Tab.LIBRARY).page)
    }

    @Test
    fun tappingTheTabYouAreOnGoesToItsFirstPage() {
        val nav = NavStacks().tap(Tab.LIBRARY).open(drive).open(harbour).tap(Tab.LIBRARY)
        assertEquals(PageAt(Tab.LIBRARY), nav.page)
        assertEquals("and stays there", PageAt(Tab.LIBRARY), nav.tap(Tab.LIBRARY).page)
    }

    @Test
    fun startLeadsToATabsFirstPageFromAnywhere() {
        val nav = NavStacks().tap(Tab.LIBRARY).open(drive).tap(Tab.HOME).open(harbour).start(Tab.LIBRARY)
        assertEquals(PageAt(Tab.LIBRARY), nav.page)
        assertEquals("Home keeps its page", PageAt(Tab.HOME, harbour, 1), nav.tap(Tab.HOME).page)
    }

    @Test
    fun backClosesPagesThenGoesHomeThenLeaves() {
        val order = generateSequence(NavStacks().tap(Tab.LIBRARY).open(drive).open(harbour)) { it.back() }.map { it.page }.toList()
        assertEquals(
            listOf(PageAt(Tab.LIBRARY, harbour, 2), PageAt(Tab.LIBRARY, drive, 1), PageAt(Tab.LIBRARY), PageAt(Tab.HOME)),
            order,
        )
    }

    @Test
    fun backFromATabFindsHomeAsItWasLeft() {
        val nav = NavStacks().open(drive).tap(Tab.EXPLORE).back()
        assertEquals(PageAt(Tab.HOME, drive, 1), nav?.page)
    }

    @Test
    fun onHomesFirstPageBackIsLeftToThePhone() = assertNull(NavStacks().back())

    @Test
    fun theRoundButtonKeepsShowingTheTabYouCameFrom() {
        assertEquals(Tab.LIBRARY, NavStacks().tap(Tab.LIBRARY).tap(Tab.SEARCH).mainTab)
        assertEquals(Tab.HOME, NavStacks().tap(Tab.LIBRARY).tap(Tab.SEARCH).tap(Tab.HOME).mainTab)
    }

    @Test
    fun theSearchButtonAlsoClosesSearch() {
        val nav = NavStacks().tap(Tab.LIBRARY).open(drive)
        assertEquals(PageAt(Tab.SEARCH), nav.search().page)
        assertEquals("back where you were, as you left it", nav, nav.search().search())
    }

    @Test
    fun aPageOpenedInSearchLeadsBackToTheResultsFirst() {
        val nav = NavStacks().search().open(harbour).search()
        assertEquals(PageAt(Tab.SEARCH), nav.page)
        assertEquals(PageAt(Tab.HOME), nav.search().page)
        assertEquals("from another tab it is found as it was left", harbour, NavStacks().search().open(harbour).tap(Tab.HOME).search().page.route)
    }

    @Test
    fun aDeletedPlaylistIsGoneFromEveryTab() {
        val nav = NavStacks().open(harbour).open(drive).tap(Tab.LIBRARY).open(drive).without(Route.Playlist("PL1"))
        assertEquals(PageAt(Tab.LIBRARY), nav.page)
        assertEquals(PageAt(Tab.HOME, harbour, 1), nav.tap(Tab.HOME).page)
    }

    @Test
    fun anotherAccountStartsWithoutPages() {
        val nav = NavStacks().open(drive).tap(Tab.LIBRARY).open(harbour).withoutPages()
        assertEquals(PageAt(Tab.LIBRARY), nav.page)
        assertEquals(Tab.entries.size, nav.pages.size)
    }

    @Test
    fun everyPageThatCanStillBeReachedIsKept() {
        val nav = NavStacks().open(drive).open(harbour).tap(Tab.LIBRARY).open(drive)
        val keys = nav.pages.map { it.key }
        assertEquals(Tab.entries.size + 3, keys.size)
        assertTrue(nav.page.key in keys)
        assertTrue(nav.back()!!.page.key in keys)
    }

    @Test
    fun movesFollowTheWayBetweenPages() {
        val home = NavStacks()
        val list = home.open(drive)
        assertEquals(PageMove.PUSH, pageMove(home.page, list.page))
        assertEquals(PageMove.POP, pageMove(list.page, home.page))
        assertEquals(PageMove.TAB, pageMove(list.page, list.tap(Tab.SEARCH).page))
    }

    @Test
    fun everythingSurvivesBeingSaved() {
        val nav = NavStacks().open(drive).open(harbour).open(Route.Artist(null, PagePreview("Ida Morrow")))
            .tap(Tab.LIBRARY).open(Route.Playlist("PL2")).open(Route.Settings).open(Route.Remote).tap(Tab.SEARCH)
        assertEquals(nav, NavStacks.restore(nav.save()))
    }

    @Test
    fun whatCannotBeReadStartsOver() {
        assertEquals(NavStacks(), NavStacks.restore(emptyList()))
        assertEquals(NavStacks(), NavStacks.restore(listOf("NOWHERE", "HOME")))
        val cut = NavStacks().open(drive).open(harbour).save().dropLast(2)
        assertEquals("a half page is dropped, the rest stays", listOf(drive), NavStacks.restore(cut).stack)
    }
}
