package net.digitalbc.leafreader.ui.library

internal data class LibraryGridAnchor(
    val key: Any?,
    val index: Int,
    val offset: Int,
    val scrolling: Boolean,
)

/** One late leading-row insertion may replace an untouched top anchor, not a reader's scroll. */
internal class ContinueReadingTopAnchor {
    private var topKey: Any? = null

    fun observeWithoutHero(anchor: LibraryGridAnchor) {
        topKey = anchor.key.takeIf { anchor.index == 0 && anchor.offset == 0 && !anchor.scrolling }
    }

    fun consumeOnInsert(anchor: LibraryGridAnchor): Boolean {
        val previous = topKey
        topKey = null
        // Compose may already have shifted the original first item down by one.
        return previous != null && previous == anchor.key &&
            anchor.index in 0..1 && anchor.offset == 0 && !anchor.scrolling
    }
}
