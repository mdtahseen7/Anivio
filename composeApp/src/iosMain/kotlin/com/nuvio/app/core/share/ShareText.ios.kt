@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.core.share

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication

@Composable
internal actual fun rememberShareTextAction(): (text: String, subject: String?) -> Boolean {
    return remember {
        share@{ text: String, _: String? ->
            var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController
            while (presenter?.presentedViewController != null) presenter = presenter.presentedViewController
            val host = presenter ?: return@share false
            val controller = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
            // On iPad the sheet is a popover, and UIKit throws if a popover has no anchor.
            controller.popoverPresentationController?.let { popover ->
                val anchorView = host.view
                popover.sourceView = anchorView
                popover.sourceRect = anchorView.bounds.useContents {
                    CGRectMake(size.width / 2, size.height / 2, 0.0, 0.0)
                }
            }
            host.presentViewController(controller, animated = true, completion = null)
            true
        }
    }
}
