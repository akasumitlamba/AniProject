package app.anihome.launcher.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedSiteIconsTest {
    private val pinned = HomeTile(7, HomeTile.Kind.APP, "Chess", packageName = "browser", url = "https://chess.com/", iconPath = "/f/shortcut_icons/a.png", position = 0, shortcutId = "s", shortcutUser = 0)
    @Test fun aPinnedSiteWithItsShortcutIconNeedsTheSitesOwn() = assertTrue(PinnedSiteIcons.needsIcon(pinned))
    @Test fun aPinnedSiteWithNoIconNeedsOne() = assertTrue(PinnedSiteIcons.needsIcon(pinned.copy(iconPath = null)))
    @Test fun aSavedSiteIconIsKept() = assertFalse(PinnedSiteIcons.needsIcon(pinned.copy(iconPath = "/f/icons/web-7.png")))
    @Test fun appsAndOtherShortcutsAreLeftAlone() {
        assertFalse(PinnedSiteIcons.needsIcon(pinned.copy(url = null)))
        assertFalse(PinnedSiteIcons.needsIcon(pinned.copy(shortcutId = null)))
    }
}
