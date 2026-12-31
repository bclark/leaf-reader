package net.digitalbc.leafreader.ui.reader

import android.graphics.Bitmap
import androidx.compose.runtime.Composable

internal const val GUIDED_PREVIEW_ENABLED = false

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun GuidedPrototype(
    page: Bitmap,
    pageNumber: Int,
    pageCount: Int,
    rtl: Boolean,
    turningPage: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onClose: () -> Unit,
) {}
