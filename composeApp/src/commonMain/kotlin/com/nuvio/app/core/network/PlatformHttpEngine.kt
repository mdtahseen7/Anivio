package com.nuvio.app.core.network

import io.ktor.client.engine.HttpClientEngine

/**
 * The engine for Ktor clients created in common code. On Android it reports TLS setup failures as
 * failed requests instead of letting them close the app.
 */
internal expect fun createPlatformHttpEngine(): HttpClientEngine
