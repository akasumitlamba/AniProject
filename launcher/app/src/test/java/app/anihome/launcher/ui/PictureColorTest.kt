package app.anihome.launcher.ui

import org.junit.Assert.*
import org.junit.Test

class PictureColorTest {
    private val red = 0xFFE01020.toInt(); private val dark = 0xFF101010.toInt(); private val white = -1; private val slate = 0xFF3F6E90.toInt()
    private fun mix(first: Int, count: Int, rest: Int) = IntArray(100) { if (it < count) first else rest }
    @Test fun brandColourBeatsTheWhiteAroundIt() = assertEquals(red, PictureColor.dominant(mix(red, 20, white)))
    @Test fun aMutedMarkBeatsTheWhiteAroundIt() = assertEquals(slate, PictureColor.dominant(mix(slate, 20, white)))
    @Test fun aColourlessIconKeepsItsDarkTone() = assertEquals(dark, PictureColor.dominant(mix(dark, 80, white)))
    @Test fun whiteAloneIsNoColour() = assertNull(PictureColor.dominant(IntArray(10) { white }))
    @Test fun nothingVisibleIsNoColour() = assertNull(PictureColor.dominant(IntArray(10)))
}
