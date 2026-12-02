package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.jellyfin.JellyfinPerson
import org.junit.Assert.*
import org.junit.Test

class JellyfinDetailCreditsTest {
    @Test fun coverCreditsAreSeparatedWithoutHidingStoryOrUnknownRoles() {
        val story = listOf("Author", "Penciller", "Letterer", "Colorist", "Custom role").map { JellyfinPerson(it, it) }
        val covers = listOf("CoverArtist", " cover artist ", "COVER_ARTIST", "cover-artist").map { JellyfinPerson(it, it) }
        val roleOnly = JellyfinPerson("Role only", "Creator", "Cover Artist")
        assertTrue(story.none { it.isCoverArtistCredit })
        assertTrue(covers.all { it.isCoverArtistCredit })
        assertTrue(roleOnly.isCoverArtistCredit)
        assertFalse(JellyfinPerson("Unspecified").isCoverArtistCredit)
        val people = story + covers + roleOnly
        val (collapsed, visible) = people.partition { it.isCoverArtistCredit }
        assertEquals(story, visible)
        assertEquals(covers + roleOnly, collapsed)
        assertEquals(people.size, visible.size + collapsed.size)
    }
}
