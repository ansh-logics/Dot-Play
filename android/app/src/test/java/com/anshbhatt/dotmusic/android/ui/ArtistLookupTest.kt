package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.ArtistLookup
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistLookupTest {
    @Test fun singleName() = assertEquals("Aditya Rikhari", ArtistLookup.primaryArtist("Aditya Rikhari"))
    @Test fun commaList() = assertEquals("Farak", ArtistLookup.primaryArtist("Farak , 10A & Saswat Balan"))
    @Test fun ampersand() = assertEquals("Sachin", ArtistLookup.primaryArtist("Sachin & Jigar"))
    @Test fun feat() = assertEquals("Dua Lipa", ArtistLookup.primaryArtist("Dua Lipa feat. DaBaby"))
    @Test fun keepsAndInsideWord() = assertEquals("Brandon", ArtistLookup.primaryArtist("Brandon"))
}

class CreditPartsTest {
    @Test fun splitsNamesAndSeparators() = assertEquals(
        listOf("Shashwat Sachdev" to true, ", " to false, "Arijit Singh" to true, " & " to false, "Armaan Khan" to true),
        ArtistLookup.creditParts("Shashwat Sachdev, Arijit Singh & Armaan Khan"),
    )

    @Test fun keepsTheWholeText() {
        val t = "Farak , 10A & Saswat Balan"
        assertEquals(t, ArtistLookup.creditParts(t).joinToString("") { it.first })
    }

    @Test fun singleName() = assertEquals(listOf("Niyam" to true), ArtistLookup.creditParts("Niyam"))
}
