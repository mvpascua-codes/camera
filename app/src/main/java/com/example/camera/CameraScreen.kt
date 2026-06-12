package com.example.camera

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.*
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import jp.co.cyberagent.android.gpuimage.GPUImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService

enum class FlashModeState { OFF, ON, TORCH }

// Helper extension: get Activity from context
fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun CameraScreen(cameraExecutor: ExecutorService) {
    val context = LocalContext.current
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current

    val previewView = remember { PreviewView(context) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cameraSelector by remember { mutableStateOf(CameraSelector.DEFAULT_BACK_CAMERA) }
    var flashMode by remember { mutableStateOf(FlashModeState.OFF) }
    var zoomLevel by remember { mutableStateOf(1f) }
    var camera: Camera? by remember { mutableStateOf(null) }

    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }

    // supported resolutions per camera
    val supportedResolutions = remember(cameraSelector) {
        getSupportedResolutions(context, cameraSelector)
    }

    var selectedResolution by remember {
        mutableStateOf(supportedResolutions.lastOrNull() ?: Size(1920, 1080))
    }

    val imageCapture = remember(selectedResolution) {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetResolution(selectedResolution)
            .build()
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "Camera permission required", Toast.LENGTH_LONG).show()
        }
    }

    fun bindCamera(cameraProvider: ProcessCameraProvider) {
        val preview = Preview.Builder()
            .setTargetResolution(selectedResolution)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        cameraProvider.unbindAll()
        camera = cameraProvider.bindToLifecycle(
            lifecycleOwner, cameraSelector, preview, imageCapture
        )
    }

    // immersive fullscreen + camera binding
    LaunchedEffect(selectedResolution, cameraSelector) {
        context.findActivity()?.enableEdgeToEdge() // replaces old window code

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.CAMERA)
        } else {
            val cameraProvider = cameraProviderFuture.get()
            bindCamera(cameraProvider)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    val newZoom = (zoomLevel * zoom).coerceIn(
                        1f,
                        camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 3f
                    )
                    zoomLevel = newZoom
                    camera?.cameraControl?.setZoomRatio(newZoom)
                }
            }
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // resolution dropdown
        if (supportedResolutions.isNotEmpty()) {
            ResolutionDropdown(
                resolutions = supportedResolutions,
                selected = selectedResolution,
                onResolutionSelected = { selectedResolution = it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(16.dp)
            )
        }

        // 📸 Capture button
        IconButton(
            onClick = {
                val photoFile = File(
                    context.cacheDir,
                    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
                )
                val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
                imageCapture.takePicture(
                    outputOptions,
                    cameraExecutor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            Handler(Looper.getMainLooper()).post {
                                val bitmap = BitmapFactory.decodeFile(photoFile.absolutePath)
                                capturedBitmap = bitmap
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            Log.e("Camera", "Capture failed: ${exception.message}", exception)
                        }
                    }
                )
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(24.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Camera,
                contentDescription = "Capture",
                modifier = Modifier.size(72.dp),
                tint = Color.White
            )
        }

        // 🔄 Switch camera
        IconButton(
            onClick = {
                cameraSelector =
                    if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Cameraswitch,
                contentDescription = "Switch Camera",
                tint = Color.White
            )
        }

        // ⚡ Flash toggle
        IconButton(
            onClick = {
                flashMode = when (flashMode) {
                    FlashModeState.OFF -> FlashModeState.ON
                    FlashModeState.ON -> FlashModeState.TORCH
                    FlashModeState.TORCH -> FlashModeState.OFF
                }
                imageCapture.flashMode = when (flashMode) {
                    FlashModeState.OFF -> ImageCapture.FLASH_MODE_OFF
                    FlashModeState.ON -> ImageCapture.FLASH_MODE_ON
                    FlashModeState.TORCH -> ImageCapture.FLASH_MODE_ON
                }
                camera?.cameraControl?.enableTorch(flashMode == FlashModeState.TORCH)
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        ) {
            when (flashMode) {
                FlashModeState.OFF -> Icon(Icons.Default.FlashOff, contentDescription = "Flash Off", tint = Color.White)
                FlashModeState.ON -> Icon(Icons.Default.FlashOn, contentDescription = "Flash On", tint = Color.White)
                FlashModeState.TORCH -> Icon(Icons.Default.Highlight, contentDescription = "Torch", tint = Color.Yellow)
            }
        }

        // preview + save/delete
        capturedBitmap?.let { bitmap ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Captured photo",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {

                    IconButton(onClick = { capturedBitmap = null }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            modifier = Modifier.size(64.dp),
                            tint = Color.Red
                        )
                    }

                    Spacer(modifier = Modifier.width(48.dp))

                    IconButton(onClick = {
                        saveImageToGallery(context, bitmap)
                        Toast.makeText(context, "Photo saved!", Toast.LENGTH_SHORT).show()
                        capturedBitmap = null
                    }) {
                        Icon(
                            imageVector = Icons.Default.CheckCircleOutline,
                            contentDescription = "Save",
                            modifier = Modifier.size(64.dp),
                            tint = Color.Green
                        )
                    }
                }
            }
        }
    }
}

// get supported resolutions for JPEG
@OptIn(ExperimentalCamera2Interop::class)
fun getSupportedResolutions(context: Context, cameraSelector: CameraSelector): List<Size> {
    val cameraProvider = ProcessCameraProvider.getInstance(context).get()

    // Find the cameraInfo that matches the selected camera (front/back)
    val cameraInfo = cameraProvider.availableCameraInfos.firstOrNull { cameraInfo ->
        cameraSelector.filter(listOf(cameraInfo)).isNotEmpty()
    } ?: return emptyList()

    val characteristics = Camera2CameraInfo.from(cameraInfo)
        .getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)

    val outputSizes = characteristics?.getOutputSizes(ImageFormat.JPEG) ?: emptyArray()
    return outputSizes.sortedBy { it.width * it.height }
}

@Composable
fun ResolutionDropdown(
    resolutions: List<Size>,
    selected: Size,
    onResolutionSelected: (Size) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier) {
        // Styled button to match camera overlay
        Button(
            onClick = { expanded = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Black.copy(alpha = 0.6f),
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(12.dp),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
        ) {
            Text("${selected.width}x${selected.height}")
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color.Black.copy(alpha = 0.8f)
        ) {
            resolutions.forEach { size ->
                DropdownMenuItem(
                    text = { Text("${size.width}x${size.height}", color = Color.White) },
                    onClick = {
                        onResolutionSelected(size)
                        expanded = false
                    }
                )
            }
        }
    }
}

fun saveImageToGallery(context: Context, bitmap: Bitmap) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "photo_${System.currentTimeMillis()}.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyApp")
        }
    }

    val uri: Uri? =
        context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    uri?.let {
        context.contentResolver.openOutputStream(it)?.use { outputStream ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 100, outputStream)
        }
    }
}