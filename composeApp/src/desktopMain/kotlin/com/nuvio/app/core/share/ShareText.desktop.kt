package com.nuvio.app.core.share

import androidx.compose.runtime.Composable

/** Windows apps have no share sheet to hand a link to, so callers copy it to the clipboard instead. */
@Composable
internal actual fun rememberShareTextAction(): (text: String, subject: String?) -> Boolean = { _, _ -> false }
