package net.digitalbc.leafreader.data.archive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** LEAF-44 fixtures are synthetic: names only resemble a three-issue run. */
class ComicSeriesKeyTest {
    @Test fun spellingVariantsOfOneNameShareAKey() {
        val keys = ComicSeriesKey.keys(listOf(
            "Night Runner-Man" to "Vol. 1", "night runner–man" to "Vol 01", "Night Runner Man " to "v1",
        ))
        assertEquals(1, keys.toSet().size)
    }

    @Test fun oneIssueMissingItsVolumeJoinsTheOnlyKnownRun() {
        val keys = ComicSeriesKey.keys(listOf(
            "Night Runner" to "Vol. 1", "Night Runner" to "Vol. 1", "Night Runner" to null,
        ))
        assertEquals(1, keys.toSet().size)
    }

    @Test fun missingVolumeStaysApartWhenSeveralRunsShareTheName() {
        val keys = ComicSeriesKey.keys(listOf(
            "Night Runner" to "Vol. 1", "Night Runner" to "Vol. 2", "Night Runner" to null,
        ))
        assertEquals(3, keys.toSet().size)
    }

    @Test fun differentYearsWordsOrVolumesNeverMerge() {
        val keys = ComicSeriesKey.keys(listOf(
            "Night Runner (2016)" to null, "Night Runner (2024)" to null,
            "Night Runners" to null, "Night Runner" to "Vol. 2015", "Night Runner" to "Vol. 2024",
        ))
        assertEquals(5, keys.toSet().size)
    }

    @Test fun blankSeriesHasNoKey() {
        assertNull(ComicSeriesKey.keys(listOf(" " to "Vol. 1")).single())
        assertNotEquals(ComicSeriesKey.series("Run A"), ComicSeriesKey.series("Run B"))
    }

    @Test fun onlyWholeSimpleVolumeFormsAreNormalized() {
        for (form in listOf("1", "01", "Vol. 1", "vol 01", "Volume 1", "v1", "V.01", " Vol.1 ")) {
            assertEquals("1", ComicSeriesKey.volume(form), form)
        }
        assertEquals("0", ComicSeriesKey.volume("Vol. 0"))
        assertEquals("1a", ComicSeriesKey.volume("1A"))
        assertEquals("vol. 1b", ComicSeriesKey.volume("Vol.  1B"))
        assertEquals("2.5", ComicSeriesKey.volume("2.5"))
        assertEquals("book one", ComicSeriesKey.volume("Book One"))
    }

    @Test fun lettedVolumesStayInSeparateStacks() {
        val keys = ComicSeriesKey.keys(listOf(
            "Night Runner" to "1A", "Night Runner" to "1B", "Night Runner" to "1", "Night Runner" to "1a",
        ))
        assertEquals(3, keys.toSet().size)
        assertEquals(keys[0], keys[3])
    }
}
