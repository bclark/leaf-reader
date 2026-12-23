package net.digitalbc.leafreader.data.jellyfin

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * LEAF-26 first-read contract for the shared three-way policy.
 *
 * The policy only sees positions; platforms decide what is pending (a real local edit) and what
 * the baseline is (the last server snapshot). Jellyfin stores page 1 as 0 ticks whether a book was
 * never opened or deliberately saved on page 1, so "untouched" is never inferred here: only a
 * recorded baseline lets a local edit upload without asking.
 */
class JellyfinFirstReadPolicyTest {
    private val page1 = JellyfinProgress.pageToTicks(0)
    private val page2 = JellyfinProgress.pageToTicks(1)
    private val page6 = JellyfinProgress.pageToTicks(5)

    private fun decide(
        local: Long, remote: Long?, baseline: Long?, pending: Boolean,
        localPlayed: Boolean = false, remotePlayed: Boolean? = false, baselinePlayed: Boolean? = baseline?.let { false },
    ) = JellyfinSyncPolicy.decide(local, localPlayed, remote, remotePlayed, baseline, baselinePlayed, pending,
        untrackedLocal = baseline == null || local != baseline || localPlayed != baselinePlayed)

    @Test fun untouchedOpenAndCloseQueuesNothingAndNeedsNoChoice() {
        // Known untouched baseline, reader opened and closed on page 1: platforms queue no edit.
        assertEquals(JellyfinSyncAction.EQUAL, decide(local = page1, remote = page1, baseline = page1, pending = false))
        // The server moved after the snapshot: an untouched local copy follows it, no false prompt.
        assertEquals(JellyfinSyncAction.DOWNLOAD, decide(local = page1, remote = page6, baseline = page1, pending = false))
    }

    @Test fun firstReadProgressUploadsOverAnUnchangedUntouchedBaseline() {
        assertEquals(JellyfinSyncAction.UPLOAD, decide(local = page6, remote = page1, baseline = page1, pending = true))
        // Finishing a one-page book on page 1 is progress too.
        assertEquals(JellyfinSyncAction.UPLOAD, decide(local = page1, localPlayed = true, remote = page1, baseline = page1, pending = true))
    }

    @Test fun advancingThenReturningToPage1IsARealEdit() {
        // Same position as the server: acknowledged without a write, nothing lost.
        assertEquals(JellyfinSyncAction.EQUAL, decide(local = page1, remote = page1, baseline = page1, pending = true))
        // Server moved meanwhile: the queued page-1 edit is genuine divergence and must be resolved.
        assertEquals(JellyfinSyncAction.CONFLICT, decide(local = page1, remote = page6, baseline = page1, pending = true))
        // Contrast: if a platform dropped that edit (not pending), the server position would win silently.
        // Platforms must queue a page-2 → page-1 return as pending.
        assertEquals(JellyfinSyncAction.DOWNLOAD, decide(local = page1, remote = page6, baseline = page1, pending = false))
    }

    @Test fun aSavedPage1IsNotTreatedAsUntouchedWithoutABaseline() {
        // No snapshot: remote page 1 may be a real saved position, so local progress asks instead of uploading.
        assertEquals(JellyfinSyncAction.CONFLICT, decide(local = page6, remote = page1, baseline = null, pending = true))
        assertEquals(JellyfinSyncAction.CONFLICT, decide(local = page2, remote = page1, baseline = null, pending = false))
        // Matching positions still need nothing, even without a snapshot.
        assertEquals(JellyfinSyncAction.EQUAL, decide(local = page1, remote = page1, baseline = null, pending = true))
    }

    @Test fun unknownRemoteStateNeverOverwritesOrResetsProgress() {
        assertEquals(JellyfinSyncAction.UNAVAILABLE, decide(local = page6, remote = null, baseline = page1, pending = true))
        assertEquals(JellyfinSyncAction.UNAVAILABLE, decide(local = page6, remote = page1, remotePlayed = null, baseline = page1, pending = true))
        assertEquals(JellyfinSyncAction.UNAVAILABLE, decide(local = page6, remote = -1, baseline = page1, pending = true))
    }

    @Test fun remoteMovementOrResetAfterTheSnapshotIsPreserved() {
        // Remote reset to page 1 after a page-6 snapshot while local moved on: ask.
        assertEquals(JellyfinSyncAction.CONFLICT, decide(local = page2, remote = page1, baseline = page6, pending = true))
        // Remote reset with no local edit: follow the server.
        assertEquals(JellyfinSyncAction.DOWNLOAD, decide(local = page6, remote = page1, baseline = page6, pending = false))
        // Remote marked played elsewhere while the first read was pending: ask.
        assertEquals(JellyfinSyncAction.CONFLICT, decide(local = page2, remote = page1, remotePlayed = true, baseline = page1, pending = true))
    }
}
