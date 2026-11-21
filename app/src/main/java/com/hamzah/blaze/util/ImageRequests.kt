package com.hamzah.blaze.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.request.ImageRequest
import coil3.request.transformations

@Composable
fun rememberTrimmedImage(model: Any?): Any? {
    val context = LocalContext.current
    return remember(model, context) {
        model?.let {
            ImageRequest.Builder(context)
                .data(it)
                .transformations(TrimBlackBarsTransformation())
                .build()
        }
    }
}
