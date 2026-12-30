package com.nuvio.app.features.home

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun Modifier.homeFeedTestTag(): Modifier =
    semantics { testTagsAsResourceId = true }.testTag("anivio_home_feed")
