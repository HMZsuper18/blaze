package com.hamzah.blaze.transfer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Size as AndroidSize
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.hamzah.blaze.R
import com.hamzah.blaze.i18n.BlazeLocale
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.ui.theme.BlazeTheme
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Blaze QR scanner inspired by Binary Eye (MIT, Markus Fisch):
 * CameraX with KEEP_ONLY_LATEST, a single analysis thread, ZXing QR-only
 * decoding directly from the Y-plane inside the adjustable 1:1 target area,
 * and no bitmap allocations per frame.
 *
 * The yellow glowing scan bar, draggable/resizable target frame and
 * Blaze-styled chrome are drawn by Compose on top of the preview.
 */
class BlazeScanActivity : ComponentActivity() {
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val controller = ScannerController()
    private lateinit var analyzer: QrAnalyzer
    private var cameraProvider: ProcessCameraProvider? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        analyzer = QrAnalyzer(
            controller = controller,
            mainExecutor = ContextCompat.getMainExecutor(this),
            onResult = ::deliverResult
        )
        setContent {
            BlazeLocale {
                BlazeTheme {
                    ScannerScreen(
                        controller = controller,
                        analyzer = analyzer,
                        analyzerExecutor = analyzerExecutor,
                        onCameraProvider = { cameraProvider = it },
                        onClose = { finish() }
                    )
                }
            }
        }
    }

    private fun deliverResult(text: String) {
        if (isFinishing || isDestroyed) return
        runCatching {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_SCAN_RESULT, text)
        )
        finish()
    }

    override fun onDestroy() {
        runCatching { cameraProvider?.unbindAll() }
        analyzerExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SCAN_RESULT = "blaze_scan_result"
    }
}

private class ScannerController {
    @Volatile
    var viewWidth: Int = 0

    @Volatile
    var viewHeight: Int = 0

    @Volatile
    var viewRoi: Rect = Rect()

    @Volatile
    var scanning: Boolean = true

    @Volatile
    var lastAnalysisAt: Long = 0L

    fun updateViewport(width: Int, height: Int, roi: Rect?) {
        viewWidth = width
        viewHeight = height
        viewRoi = roi ?: Rect()
    }
}

/**
 * QR-only analyzer adapted from Binary Eye's CameraX frame flow, using the
 * pure-Java ZXing core and copying only the cropped Y-plane bytes.
 */
private class QrAnalyzer(
    private val controller: ScannerController,
    private val mainExecutor: Executor,
    private val onResult: (String) -> Unit
) : ImageAnalysis.Analyzer {
    private var luminance = ByteArray(0)
    private val reader = QRCodeReader()

    override fun analyze(image: ImageProxy) {
        try {
            if (!controller.scanning) return
            val now = SystemClock.elapsedRealtime()
            if (now - controller.lastAnalysisAt < MIN_ANALYSIS_INTERVAL_MS) return
            controller.lastAnalysisAt = now

            val viewWidth = controller.viewWidth
            val viewHeight = controller.viewHeight
            val viewRoi = controller.viewRoi
            if (viewWidth <= 0 || viewHeight <= 0 || viewRoi.width() < 16 || viewRoi.height() < 16) {
                return
            }
            val frameRoi = mapViewRoiToFrame(
                viewRoi,
                viewWidth,
                viewHeight,
                image.width,
                image.height,
                image.imageInfo.rotationDegrees
            ) ?: return
            val width = frameRoi.width()
            val height = frameRoi.height()
            if (width < 16 || height < 16) return
            val yPlane = image.planes.getOrNull(0) ?: return
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride
            val needed = width * height
            if (luminance.size < needed) luminance = ByteArray(needed)
            val buffer = yPlane.buffer.duplicate()
            if (pixelStride == 1) {
                for (row in 0 until height) {
                    val start = (frameRoi.top + row) * rowStride + frameRoi.left
                    if (start < 0 || start + width > buffer.limit()) return
                    buffer.position(start)
                    buffer.get(luminance, row * width, width)
                }
            } else {
                for (row in 0 until height) {
                    val rowStart = (frameRoi.top + row) * rowStride + frameRoi.left
                    for (col in 0 until width) {
                        val index = rowStart + col * pixelStride
                        if (index < 0 || index >= buffer.limit()) return
                        luminance[row * width + col] = buffer.get(index)
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(
                luminance,
                width,
                height,
                0,
                0,
                width,
                height,
                false
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = try {
                reader.decode(bitmap, DECODE_HINTS)
            } catch (_: Throwable) {
                null
            } finally {
                reader.reset()
            }
            if (result != null) {
                val text = result.text
                if (!text.isNullOrBlank() && TransferProtocol.parseQr(text) != null) {
                    if (controller.scanning) {
                        controller.scanning = false
                        mainExecutor.execute { onResult(text) }
                    }
                }
            }
        } catch (_: Throwable) {
            // A malformed frame should never stop the camera pipeline.
        } finally {
            image.close()
        }
    }

    private fun mapViewRoiToFrame(
        viewRoi: Rect,
        viewWidth: Int,
        viewHeight: Int,
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int
    ): Rect? {
        if (viewWidth <= 0 || viewHeight <= 0 || frameWidth <= 0 || frameHeight <= 0) return null
        val rotated = rotationDegrees == 90 || rotationDegrees == 270
        val uprightWidth = if (rotated) frameHeight else frameWidth
        val uprightHeight = if (rotated) frameWidth else frameHeight
        if (uprightWidth <= 0 || uprightHeight <= 0) return null
        var coveredWidth = uprightWidth
        var coveredHeight = uprightHeight
        if (viewWidth.toLong() * coveredWidth < viewHeight.toLong() * coveredHeight) {
            coveredWidth = (coveredWidth.toLong() * viewHeight / coveredHeight).toInt()
            coveredHeight = viewHeight
        } else {
            coveredHeight = (coveredHeight.toLong() * viewWidth / coveredWidth).toInt()
            coveredWidth = viewWidth
        }
        if (coveredWidth <= 0 || coveredHeight <= 0) return null
        val coveredLeft = (viewWidth - coveredWidth) / 2
        val coveredTop = (viewHeight - coveredHeight) / 2
        val matrix = android.graphics.Matrix().apply {
            setTranslate(-coveredLeft.toFloat(), -coveredTop.toFloat())
            postScale(1f / coveredWidth, 1f / coveredHeight)
            postRotate(-rotationDegrees.toFloat(), 0.5f, 0.5f)
            postScale(frameWidth.toFloat(), frameHeight.toFloat())
        }
        val mapped = android.graphics.RectF(viewRoi)
        matrix.mapRect(mapped)
        val left = mapped.left.roundToInt().coerceIn(0, frameWidth)
        val top = mapped.top.roundToInt().coerceIn(0, frameHeight)
        val right = mapped.right.roundToInt().coerceIn(0, frameWidth)
        val bottom = mapped.bottom.roundToInt().coerceIn(0, frameHeight)
        if (left >= right || top >= bottom) return null
        return Rect(left, top, right, bottom)
    }

    companion object {
        private const val MIN_ANALYSIS_INTERVAL_MS = 40L
        private val DECODE_HINTS: Map<DecodeHintType, Any> = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to false,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
    }
}

@Composable
private fun ScannerScreen(
    controller: ScannerController,
    analyzer: QrAnalyzer,
    analyzerExecutor: ExecutorService,
    onCameraProvider: (ProcessCameraProvider) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    BackHandler(enabled = true) { onClose() }

    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var providerState by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cameraError by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }
    val latestProvider by rememberUpdatedState(providerState)

    DisposableEffect(Unit) {
        onDispose {
            runCatching { latestProvider?.unbindAll() }
        }
    }

    LaunchedEffect(previewView, hasPermission, retryKey) {
        val preview = previewView ?: return@LaunchedEffect
        if (!hasPermission) return@LaunchedEffect
        try {
            val provider = context.awaitCameraProvider()
            providerState = provider
            onCameraProvider(provider)
            val resolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(
                        AndroidSize(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()
            val previewUseCase = Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
                .apply { surfaceProvider = preview.surfaceProvider }
            val analysisUseCase = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()
            analysisUseCase.setAnalyzer(analyzerExecutor, analyzer)
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                previewUseCase,
                analysisUseCase
            )
            cameraError = false
        } catch (_: Exception) {
            cameraError = true
        }
    }

    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val safeLeftPx = with(density) { insets.calculateLeftPadding(layoutDirection).toPx() }
    val safeRightPx = with(density) { insets.calculateRightPadding(layoutDirection).toPx() }
    val marginPx = with(density) { 20.dp.toPx() }
    val minSidePx = with(density) { 112.dp.toPx() }
    val cornerSlopPx = with(density) { 42.dp.toPx() }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var hintAreaHeightPx by remember { mutableIntStateOf(0) }
    val regionState = remember { mutableStateOf<ComposeRect?>(null) }
    val region = regionState.value

    val bounds = remember(
        canvasSize,
        topBarHeightPx,
        hintAreaHeightPx,
        safeLeftPx,
        safeRightPx,
        marginPx
    ) {
        val left = safeLeftPx + marginPx
        val right = canvasSize.width - safeRightPx - marginPx
        val top = topBarHeightPx + marginPx * 0.35f
        val bottom = canvasSize.height - hintAreaHeightPx - marginPx * 0.35f
        if (right - left < minSidePx || bottom - top < minSidePx) {
            ComposeRect.Zero
        } else {
            ComposeRect(left, top, right, bottom)
        }
    }

    LaunchedEffect(bounds) {
        if (bounds.width <= 0f || bounds.height <= 0f) return@LaunchedEffect
        val current = regionState.value
        regionState.value = if (current == null) {
            val side = min(bounds.width, bounds.height) * 0.66f
            ComposeRect(
                left = bounds.center.x - side / 2f,
                top = bounds.center.y - side / 2f,
                right = bounds.center.x + side / 2f,
                bottom = bounds.center.y + side / 2f
            )
        } else {
            clampRegion(current, bounds, minSidePx)
        }
    }

    SideEffect {
        val current = region
        controller.updateViewport(
            width = canvasSize.width,
            height = canvasSize.height,
            roi = current?.let {
                Rect(
                    it.left.roundToInt(),
                    it.top.roundToInt(),
                    it.right.roundToInt(),
                    it.bottom.roundToInt()
                )
            }
        )
    }

    val laser = rememberInfiniteTransition(label = "scanLaser").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scanLaserY"
    )
    val blazeYellow = Color(0xFFFFC400)
    val blazeDark = Color(0xFF0E0E10)
    val blazeWhite = Color(0xFFFFFFFF)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { previewView = it }
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(bounds) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = regionState.value ?: return@awaitEachGesture
                        val hit = hitCorner(start, down.position, cornerSlopPx)
                        val moving = hit == null && start.contains(down.position)
                        if (hit == null && !moving) return@awaitEachGesture
                        down.consume()
                        val startTouch = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val currentBounds = bounds
                            if (currentBounds.width > 0f && currentBounds.height > 0f) {
                                regionState.value = if (hit != null) {
                                    resizeSquare(
                                        hit = hit,
                                        pointer = change.position,
                                        bounds = currentBounds,
                                        minSide = minSidePx
                                    )
                                } else {
                                    moveSquare(
                                        start = start,
                                        delta = change.position - startTouch,
                                        bounds = currentBounds
                                    )
                                }
                            }
                            change.consume()
                        }
                    }
                }
        ) {
            val target = regionState.value ?: return@Canvas
            val w = size.width
            val h = size.height
            val scrim = Color(0x99000000)
            drawRect(scrim, Offset(0f, 0f), Size(w, target.top.coerceAtLeast(0f)))
            drawRect(scrim, Offset(0f, target.bottom), Size(w, (h - target.bottom).coerceAtLeast(0f)))
            drawRect(
                scrim,
                Offset(0f, target.top.coerceAtLeast(0f)),
                Size(target.left.coerceAtLeast(0f), target.height.coerceAtLeast(0f))
            )
            drawRect(
                scrim,
                Offset(target.right, target.top.coerceAtLeast(0f)),
                Size((w - target.right).coerceAtLeast(0f), target.height.coerceAtLeast(0f))
            )

            val cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx())
            drawRoundRect(
                color = blazeYellow.copy(alpha = 0.22f),
                topLeft = target.topLeft,
                size = target.size,
                cornerRadius = cornerRadius,
                style = Stroke(width = 8.dp.toPx())
            )
            drawRoundRect(
                color = blazeYellow,
                topLeft = target.topLeft,
                size = target.size,
                cornerRadius = cornerRadius,
                style = Stroke(width = 2.dp.toPx())
            )

            val bracket = 28.dp.toPx()
            val stroke = 4.5.dp.toPx()
            val cap = StrokeCap.Round
            // Top-left, top-right, bottom-right, bottom-left corner brackets.
            drawLine(blazeWhite, target.topLeft, target.topLeft + Offset(bracket, 0f), stroke, cap)
            drawLine(blazeWhite, target.topLeft, target.topLeft + Offset(0f, bracket), stroke, cap)
            drawLine(blazeWhite, target.topRight, target.topRight + Offset(-bracket, 0f), stroke, cap)
            drawLine(blazeWhite, target.topRight, target.topRight + Offset(0f, bracket), stroke, cap)
            drawLine(blazeWhite, target.bottomRight, target.bottomRight + Offset(-bracket, 0f), stroke, cap)
            drawLine(blazeWhite, target.bottomRight, target.bottomRight + Offset(0f, -bracket), stroke, cap)
            drawLine(blazeWhite, target.bottomLeft, target.bottomLeft + Offset(bracket, 0f), stroke, cap)
            drawLine(blazeWhite, target.bottomLeft, target.bottomLeft + Offset(0f, -bracket), stroke, cap)

            val knobOuter = 8.dp.toPx()
            val knobInner = 4.5.dp.toPx()
            for (corner in listOf(target.topLeft, target.topRight, target.bottomRight, target.bottomLeft)) {
                drawCircle(blazeYellow, knobOuter, corner)
                drawCircle(blazeDark, knobInner, corner)
            }

            val pad = 14.dp.toPx()
            val barHeight = 3.dp.toPx()
            val travelTop = target.top + pad
            val travelBottom = target.bottom - pad
            val barY = travelTop + (travelBottom - travelTop) * laser.value
            val barLeft = target.left + pad
            val barRight = target.right - pad
            val barWidth = (barRight - barLeft).coerceAtLeast(1f)
            clipRect(
                left = target.left + 2f,
                top = target.top + 2f,
                right = target.right - 2f,
                bottom = target.bottom - 2f
            ) {
                drawRoundRect(
                    color = blazeYellow.copy(alpha = 0.10f),
                    topLeft = Offset(barLeft, barY - 18.dp.toPx()),
                    size = Size(barWidth, 36.dp.toPx()),
                    cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                )
                drawRoundRect(
                    color = blazeYellow.copy(alpha = 0.20f),
                    topLeft = Offset(barLeft, barY - 10.dp.toPx()),
                    size = Size(barWidth, 20.dp.toPx()),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                drawRoundRect(
                    color = blazeYellow.copy(alpha = 0.42f),
                    topLeft = Offset(barLeft, barY - 5.dp.toPx()),
                    size = Size(barWidth, 10.dp.toPx()),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
                drawRoundRect(
                    color = blazeYellow,
                    topLeft = Offset(barLeft, barY - barHeight / 2f),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barHeight / 2f, barHeight / 2f)
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.9f),
                    topLeft = Offset(barLeft + barWidth * 0.14f, barY - 0.8.dp.toPx()),
                    size = Size(barWidth * 0.72f, 1.6.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { topBarHeightPx = it.height }
        ) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xCC0E0E10))
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = tr("Back"),
                        tint = blazeWhite
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = tr("Scan QR code"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = blazeWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { hintAreaHeightPx = it.height }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xCC0E0E10),
                    contentColor = blazeWhite,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tr("Point the camera at the receiver's QR code."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = blazeWhite,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tr("Drag the frame to move it. Drag a corner to resize."),
                            style = MaterialTheme.typography.bodySmall,
                            color = blazeYellow,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        if (!hasPermission) {
            CameraMessageOverlay(
                message = tr("Camera permission is needed to scan the QR code"),
                actionLabel = tr("Grant camera access"),
                onAction = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onClose = onClose
            )
        } else if (cameraError) {
            CameraMessageOverlay(
                message = tr("Camera unavailable"),
                actionLabel = tr("Try again"),
                onAction = { retryKey++ },
                onClose = onClose
            )
        }
    }
}

@Composable
private fun CameraMessageOverlay(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE60E0E10))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFFC400),
                    contentColor = Color(0xFF3E2E00)
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(text = actionLabel, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.TextButton(onClick = onClose) {
                Text(text = tr("Back"), color = Color.White)
            }
        }
    }
}

private data class CornerHit(
    val anchor: Offset,
    val dirX: Float,
    val dirY: Float
)

private fun hitCorner(rect: ComposeRect, point: Offset, slop: Float): CornerHit? {
    val slopSq = slop * slop
    val candidates = listOf(
        CornerHit(Offset(rect.right, rect.bottom), -1f, -1f) to rect.topLeft,
        CornerHit(Offset(rect.left, rect.bottom), 1f, -1f) to rect.topRight,
        CornerHit(Offset(rect.left, rect.top), 1f, 1f) to rect.bottomRight,
        CornerHit(Offset(rect.right, rect.top), -1f, 1f) to rect.bottomLeft
    )
    for ((hit, corner) in candidates) {
        val dx = point.x - corner.x
        val dy = point.y - corner.y
        if (dx * dx + dy * dy <= slopSq) return hit
    }
    return null
}

private fun resizeSquare(
    hit: CornerHit,
    pointer: Offset,
    bounds: ComposeRect,
    minSide: Float
): ComposeRect {
    val anchor = hit.anchor
    val maxX = if (hit.dirX > 0f) bounds.right - anchor.x else anchor.x - bounds.left
    val maxY = if (hit.dirY > 0f) bounds.bottom - anchor.y else anchor.y - bounds.top
    val limit = min(maxX, maxY)
    val side = max(abs(pointer.x - anchor.x), abs(pointer.y - anchor.y))
        .coerceIn(min(minSide, limit), limit)
    val edgeX = anchor.x + hit.dirX * side
    val edgeY = anchor.y + hit.dirY * side
    return ComposeRect(
        left = min(anchor.x, edgeX),
        top = min(anchor.y, edgeY),
        right = max(anchor.x, edgeX),
        bottom = max(anchor.y, edgeY)
    )
}

private fun moveSquare(
    start: ComposeRect,
    delta: Offset,
    bounds: ComposeRect
): ComposeRect {
    val half = start.width / 2f
    val cx = (start.center.x + delta.x).coerceIn(bounds.left + half, bounds.right - half)
    val cy = (start.center.y + delta.y).coerceIn(bounds.top + half, bounds.bottom - half)
    return ComposeRect(cx - half, cy - half, cx + half, cy + half)
}

private fun clampRegion(
    rect: ComposeRect,
    bounds: ComposeRect,
    minSide: Float
): ComposeRect {
    val maxSide = min(bounds.width, bounds.height)
    val side = rect.width.coerceIn(min(minSide, maxSide), maxSide)
    val half = side / 2f
    val cx = rect.center.x.coerceIn(bounds.left + half, bounds.right - half)
    val cy = rect.center.y.coerceIn(bounds.top + half, bounds.bottom - half)
    return ComposeRect(cx - half, cy - half, cx + half, cy + half)
}

private suspend fun Context.awaitCameraProvider(): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener(
            {
                try {
                    continuation.resume(future.get())
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            },
            ContextCompat.getMainExecutor(this)
        )
    }
