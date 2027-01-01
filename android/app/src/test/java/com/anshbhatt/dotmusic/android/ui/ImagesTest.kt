package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImagesTest {
    private val frames = "https://i.ytimg.com/vi/abcdefghijk"

    @Test
    fun `a cover from Google comes in the size that is asked for`() {
        assertEquals("https://lh3.googleusercontent.com/x=w1400-h1400-l90-rj", thumb("https://lh3.googleusercontent.com/x=w60-h60-l90-rj", 1400))
        assertEquals("https://yt3.ggpht.com/x=s800-l90-rj", thumb("https://yt3.ggpht.com/x=s176-c-k", 800))
    }

    @Test
    fun `a video's picture is the large one in the player and the small one in a row`() {
        val given = "$frames/hqdefault.jpg?sqp=-oaymwEWCMACELQB&rs=AOn4CLC"
        assertEquals("$frames/maxresdefault.jpg", thumb(given, 800))
        assertEquals("$frames/maxresdefault.jpg", thumb("$frames/hqdefault.jpg", FINE_COVER))
        assertEquals("$frames/mqdefault.jpg", thumb(given, 160))
        assertEquals("$frames/maxresdefault.jpg", thumb("https://i.ytimg.com/vi_webp/abcdefghijk/sddefault.webp", 800))
    }

    @Test
    fun `where a video has no large picture the next smaller one is taken`() {
        assertEquals("$frames/hq720.jpg", smallerFrame("$frames/maxresdefault.jpg"))
        assertEquals("$frames/sddefault.jpg", smallerFrame("$frames/hq720.jpg"))
        assertEquals("$frames/hqdefault.jpg", smallerFrame("$frames/sddefault.jpg"))
        assertNull(smallerFrame("$frames/hqdefault.jpg"))
        assertNull(smallerFrame("$frames/mqdefault.jpg"))
        assertNull(smallerFrame("https://lh3.googleusercontent.com/x=w800-h800-l90-rj"))
    }

    @Test
    fun `other addresses stay as they are`() {
        val playlist = "https://i.ytimg.com/pl_c/PLabc/studio_square_thumbnail.jpg?sqp=x"
        assertEquals(playlist, thumb(playlist, 800))
        assertNull(thumb("", 800))
        assertNull(thumb(null, 800))
    }
}
