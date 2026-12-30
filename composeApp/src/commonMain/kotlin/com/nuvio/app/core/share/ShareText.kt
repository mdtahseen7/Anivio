package com.nuvio.app.core.share

import androidx.compose.runtime.Composable

/**
 * Remembers an action that hands plain text to the OS share sheet. `subject` is offered to
 * targets that take one (e-mail); pass null for none. The action returns false when no share
 * sheet could be shown, so callers can fall back (for example to the clipboard).
 */
@Composable
internal expect fun rememberShareTextAction(): (text: String, subject: String?) -> Boolean
