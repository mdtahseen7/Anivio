@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSObject
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

@Composable
internal actual fun rememberScreenshotImagePicker(onImage: (ByteArray?) -> Unit): () -> Unit {
    val latestCallback = rememberUpdatedState(onImage)
    val scope = rememberCoroutineScope()
    val delegate = remember {
        object : NSObject(), PHPickerViewControllerDelegateProtocol {
            override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                picker.dismissViewControllerAnimated(true, completion = null)
                val provider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return
                provider.loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
                    scope.launch {
                        latestCallback.value(withContext(Dispatchers.Default) { data?.let(::encodeScreenshot) })
                    }
                }
            }
        }
    }
    return launch@{
        var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (presenter?.presentedViewController != null) presenter = presenter.presentedViewController
        if (presenter == null) {
            latestCallback.value(null)
            return@launch
        }
        val configuration = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = 1
        }
        val picker = PHPickerViewController(configuration = configuration)
        picker.delegate = delegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }
}

private fun encodeScreenshot(source: NSData): ByteArray? {
    val image = UIImage.imageWithData(source) ?: return null
    val (width, height) = image.size.useContents { width to height }
    if (width <= 0 || height <= 0) return null
    val scale = (ScreenshotSearchMaxSide / maxOf(width, height)).coerceAtMost(1.0)
    val targetWidth = (width * scale).coerceAtLeast(1.0)
    val targetHeight = (height * scale).coerceAtLeast(1.0)
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(targetWidth, targetHeight), true, 1.0)
    val resized = try {
        image.drawInRect(CGRectMake(0.0, 0.0, targetWidth, targetHeight))
        UIGraphicsGetImageFromCurrentImageContext()
    } finally {
        UIGraphicsEndImageContext()
    } ?: return null
    val data = UIImageJPEGRepresentation(resized, 0.85) ?: return null
    if (data.length == 0uL) return null
    return ByteArray(data.length.toInt()).apply {
        usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
    }
}
