package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshRateTest {
    private val fhd = listOf(
        ModeInfo(1, 1224, 2720, 60.0f),
        ModeInfo(2, 1224, 2720, 90.0f),
        ModeInfo(3, 1224, 2720, 120.00001f),
        ModeInfo(4, 1224, 2720, 144.0f),
        ModeInfo(5, 816, 1813, 144.0f), // other resolution: never picked
    )
    private val current = fhd[0]

    @Test
    fun choicesAreAutoPlusRatesAtTheCurrentResolution() =
        assertEquals(listOf(0, 60, 90, 120, 144), RefreshRate.choices(fhd, current))

    @Test
    fun autoMeansNoPreference() = assertEquals(0, RefreshRate.pickMode(fhd, current, 0))

    @Test
    fun exactRateIsPickedAtTheCurrentResolution() {
        assertEquals(3, RefreshRate.pickMode(fhd, current, 120))
        assertEquals(4, RefreshRate.pickMode(fhd, current, 144))
    }

    @Test
    fun unsupportedRateFallsBackToTheHighestBelowIt() {
        val no144 = fhd.filter { it.id != 4 && it.id != 5 }
        assertEquals(3, RefreshRate.pickMode(no144, current, 144))
    }

    @Test
    fun nothingAtOrBelowMeansNoPreference() =
        assertEquals(0, RefreshRate.pickMode(listOf(ModeInfo(9, 1224, 2720, 90f)), current, 60))

    @Test
    fun singleRatePhoneOffersOnlyAuto() =
        assertEquals(listOf(0), RefreshRate.choices(listOf(current), current))

    @Test
    fun ratesUnder60AreNotOffered() = assertEquals(
        listOf(0, 60, 120),
        RefreshRate.choices(listOf(ModeInfo(1, 10, 10, 120f), ModeInfo(2, 10, 10, 60f), ModeInfo(3, 10, 10, 30f)), ModeInfo(1, 10, 10, 120f)),
    )
}
