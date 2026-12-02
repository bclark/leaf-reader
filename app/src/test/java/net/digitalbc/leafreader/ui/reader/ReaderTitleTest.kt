package net.digitalbc.leafreader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTitleTest {
    @Test fun cleansCompactFilenameWithStaleSeriesMetadata() {
        assertEquals("Absolute Wonder Woman #26", readerDisplayTitle("AbsoluteWonderWoman026(2027)(Digital)(Shan-Empire)", "AbsoluteWonderWoman026(Digital)(Shan-Empire)", null))
    }
    @Test fun prefersStructuredIdentity() {
        assertEquals("Saga #3.5", readerDisplayTitle("raw archive (Digital)", "Saga", 3.5f))
    }
    @Test fun removesReleaseNoiseFromFilename() {
        assertEquals("Absolute Wonder Woman #26", readerDisplayTitle("Absolute Wonder Woman 026 (2027) (Digital) (Shan-Empire)", null, null))
    }
}
