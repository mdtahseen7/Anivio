package com.nuvio.app.features.search

import androidx.compose.runtime.Composable

@Composable
internal expect fun rememberScreenshotImagePicker(onImage: (ByteArray?) -> Unit): () -> Unit
