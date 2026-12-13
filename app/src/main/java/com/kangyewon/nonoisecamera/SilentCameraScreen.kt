package com.kangyewon.nonoisecamera

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private val TIMER_OPTIONS = listOf(0, 3, 5, 10)

@Composable
fun SilentCameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var torchEnabled by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(false) }
    var timerSeconds by remember { mutableIntStateOf(0) }
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var currentZoom by remember { mutableFloatStateOf(1f) }

    var flashOverlayVisible by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }

    var lastPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var lastThumbnail by remember { mutableStateOf<Bitmap?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    // Atomic flag consumed by the ImageAnalysis stream to capture a frame with zero shutter sound.
    val captureRequested = remember { AtomicBoolean(false) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            countdownJob?.cancel()
            analysisExecutor.shutdown()
        }
    }

    // Bind Preview + ImageAnalysis (intentionally NO ImageCapture so hardware shutter sound never plays).
    LaunchedEffect(lensFacing) {
        torchEnabled = false
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val cameraSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            val resolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .build()

            val preview = Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }

            val imageAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()

            val isFront = lensFacing == CameraSelector.LENS_FACING_FRONT
            imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                if (captureRequested.compareAndSet(true, false)) {
                    val result = SilentPhotoSaver.saveImageProxy(
                        context = context,
                        imageProxy = imageProxy,
                        isFrontCamera = isFront
                    )
                    imageProxy.close()

                    ContextCompat.getMainExecutor(context).execute {
                        isSaving = false
                        result.onSuccess { saved ->
                            lastPhotoUri = saved.uri
                            lastThumbnail = saved.thumbnail
                        }.onFailure { err ->
                            Toast.makeText(
                                context,
                                "저장 실패: ${err.localizedMessage ?: "오류"}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                } else {
                    imageProxy.close()
                }
            }

            try {
                cameraProvider.unbindAll()
                val boundCamera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
                camera = boundCamera
                boundCamera.cameraInfo.zoomState.observe(lifecycleOwner) { zoomState ->
                    if (zoomState != null) {
                        minZoom = zoomState.minZoomRatio
                        maxZoom = zoomState.maxZoomRatio
                        currentZoom = zoomState.zoomRatio
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "카메라 초기화 실패: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Trigger silent capture
    fun triggerCaptureNow() {
        if (isSaving) return
        isSaving = true
        captureRequested.set(true)
        scope.launch {
            flashOverlayVisible = true
            delay(110)
            flashOverlayVisible = false
        }
    }

    fun onShutterPressed() {
        if (countdownRemaining > 0) {
            countdownJob?.cancel()
            countdownRemaining = 0
            return
        }
        if (timerSeconds == 0) {
            triggerCaptureNow()
        } else {
            countdownJob?.cancel()
            countdownJob = scope.launch {
                for (sec in timerSeconds downTo 1) {
                    countdownRemaining = sec
                    delay(1000)
                }
                countdownRemaining = 0
                triggerCaptureNow()
            }
        }
    }

    val flashAlpha by animateFloatAsState(
        targetValue = if (flashOverlayVisible) 0.55f else 0f,
        animationSpec = tween(durationMillis = 100),
        label = "shutter_flash"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Live Camera Preview with tap-to-focus & pinch-to-zoom
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(camera) {
                    detectTapGestures { offset ->
                        focusPoint = offset
                        val meteringPoint = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(meteringPoint)
                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                            .build()
                        camera?.cameraControl?.startFocusAndMetering(action)
                        scope.launch {
                            delay(900)
                            if (focusPoint == offset) focusPoint = null
                        }
                    }
                }
                .pointerInput(camera, minZoom, maxZoom) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (zoomChange != 1f) {
                            val newZoom = (currentZoom * zoomChange).coerceIn(minZoom, maxZoom)
                            currentZoom = newZoom
                            camera?.cameraControl?.setZoomRatio(newZoom)
                        }
                    }
                }
        )

        // Optional 3x3 Composition Grid
        if (showGrid) {
            CameraGridOverlay(modifier = Modifier.fillMaxSize())
        }

        // Tap-to-focus ring
        focusPoint?.let { point ->
            val ringSizePx = with(LocalDensity.current) { 72.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (point.x - ringSizePx / 2f).roundToInt(),
                            (point.y - ringSizePx / 2f).roundToInt()
                        )
                    }
                    .size(72.dp)
                    .border(2.dp, Color(0xFFFFD54F), CircleShape)
            )
        }

        // Silent visual shutter feedback flash
        if (flashAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha))
            )
        }

        // Timer countdown overlay
        AnimatedVisibility(
            visible = countdownRemaining > 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Text(
                text = countdownRemaining.toString(),
                color = Color.White,
                fontSize = 96.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Top Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Silent Mode Badge
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF1E293B).copy(alpha = 0.9f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.VolumeOff,
                    contentDescription = "무음 모드",
                    tint = Color(0xFF4FC3F7),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "무음",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Torch toggle (rear camera only)
                val hasFlash = camera?.cameraInfo?.hasFlashUnit() == true &&
                    lensFacing == CameraSelector.LENS_FACING_BACK
                IconButton(
                    onClick = {
                        if (hasFlash) {
                            val next = !torchEnabled
                            torchEnabled = next
                            camera?.cameraControl?.enableTorch(next)
                        }
                    },
                    enabled = hasFlash
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = "조명",
                        tint = when {
                            !hasFlash -> Color.Gray.copy(alpha = 0.5f)
                            torchEnabled -> Color(0xFFFFD54F)
                            else -> Color.White
                        }
                    )
                }

                // Timer cycle button
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            val nextIdx = (TIMER_OPTIONS.indexOf(timerSeconds) + 1) % TIMER_OPTIONS.size
                            timerSeconds = TIMER_OPTIONS[nextIdx]
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = "타이머",
                        tint = if (timerSeconds > 0) Color(0xFF4FC3F7) else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    if (timerSeconds > 0) {
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "${timerSeconds}s",
                            color = Color(0xFF4FC3F7),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Grid toggle
                IconButton(onClick = { showGrid = !showGrid }) {
                    Icon(
                        imageVector = if (showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                        contentDescription = "격자",
                        tint = if (showGrid) Color(0xFF4FC3F7) else Color.White
                    )
                }
            }
        }

        // Bottom Controls (Zoom presets + Gallery / Shutter / Flip)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.55f))
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Zoom Quick Presets
            val zoomPresets = remember(minZoom, maxZoom) {
                buildList {
                    if (minZoom <= 0.7f) add(0.6f)
                    add(1.0f)
                    if (maxZoom >= 2.0f) add(2.0f)
                    if (maxZoom >= 3.0f) add(3.0f)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                zoomPresets.forEach { preset ->
                    val clamped = preset.coerceIn(minZoom, maxZoom)
                    val isSelected = kotlin.math.abs(currentZoom - clamped) < 0.25f
                    val label = if (preset < 1f) String.format("%.1fx", preset) else "${preset.toInt()}x"
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (isSelected) Color.White else Color.White.copy(alpha = 0.18f)
                            )
                            .clickable {
                                currentZoom = clamped
                                camera?.cameraControl?.setZoomRatio(clamped)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Main Action Row: Gallery Thumbnail | Shutter | Switch Camera
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Last Photo Thumbnail / Gallery
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.15f))
                        .border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                        .clickable {
                            val intent = if (lastPhotoUri != null) {
                                Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(lastPhotoUri, "image/jpeg")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            } else {
                                Intent(Intent.ACTION_VIEW).apply {
                                    type = "image/*"
                                }
                            }
                            runCatching { context.startActivity(intent) }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val thumb = lastThumbnail
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = "최근 사진",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "갤러리",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Shutter Button
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (countdownRemaining > 0) Color(0xFFFF5252) else Color.White
                        )
                        .clickable { onShutterPressed() },
                    contentAlignment = Alignment.Center
                ) {
                    if (countdownRemaining > 0) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "타이머 취소",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Front / Rear Camera Switch
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.15f))
                        .clickable {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = "카메라 전환",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val lineColor = Color.White.copy(alpha = 0.35f)
        val stroke = 1.dp.toPx()
        val thirdW = size.width / 3f
        val thirdH = size.height / 3f

        drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
        drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
        drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
        drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
    }
}
