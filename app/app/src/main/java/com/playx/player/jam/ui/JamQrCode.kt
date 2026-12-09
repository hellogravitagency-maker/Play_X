package com.playx.player.jam.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.playx.player.ui.theme.GxTokens
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import java.util.concurrent.Executors

fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
    return runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}

@Composable
fun JamQrCodeCard(
    content: String,
    modifier: Modifier = Modifier
) {
    val bmp = remember(content) { generateQrBitmap(content, 440) }
    if (bmp != null) {
        Box(
            modifier = modifier
                .shadow(GxTokens.Spacing.s4 / 2, RoundedCornerShape(GxTokens.Radius.sheet))
                .clip(RoundedCornerShape(GxTokens.Radius.sheet))
                .background(GxTokens.Colors.VideoHud.text)
                .padding(GxTokens.Spacing.s12),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "GX Jam QR Code",
                modifier = Modifier.size(GxTokens.Spacing.s48 * 3 + GxTokens.Spacing.s24)
            )
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
fun JamQrScannerBox(
    onCodeScanned: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasPermission) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GxTokens.Radius.sheet))
                .background(GravitTitanium)
                .padding(GxTokens.Spacing.s20),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            Text(
                "Camera permission is required to scan a Jam QR code.",
                color = GravitTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Text(
                "You can grant camera access or type the 12-character code manually.",
                color = GravitTextSecondary,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center
            )
            GravitPillButton(
                text = "Grant Camera Permission",
                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }
            )
            GravitPillButton(
                text = "Open App Settings",
                primary = false,
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            )
            GravitPillButton(text = "Enter Code Manually", primary = false, onClick = onClose)
        }
        return
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val qrReader = remember {
        QRCodeReader().apply {
            // Pure-Kotlin ZXing avoids bundling ~20 MB of ML Kit Barhopper native C++ libs.
        }
    }
    val decodeHints = remember { mapOf(DecodeHintType.TRY_HARDER to true) }
    var handled by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(GxTokens.Spacing.s48 * 5)
            .clip(RoundedCornerShape(GxTokens.Radius.sheet))
            .background(GxTokens.Colors.Dark.background)
    ) {
        AndroidView(
            factory = { ctx ->
                val mainExecutor = ContextCompat.getMainExecutor(ctx)
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val provider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
                    val preview = Preview.Builder().build().apply {
                        setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .apply {
                            setAnalyzer(analysisExecutor) { imageProxy ->
                                try {
                                    if (!handled && imageProxy.planes.isNotEmpty()) {
                                        val plane = imageProxy.planes[0]
                                        val buf = plane.buffer
                                        val w = imageProxy.width
                                        val h = imageProxy.height
                                        val rowStride = plane.rowStride
                                        val yData = ByteArray(w * h)
                                        if (rowStride == w) {
                                            buf.rewind()
                                            buf.get(yData, 0, minOf(yData.size, buf.remaining()))
                                        } else {
                                            val rowBuf = ByteArray(rowStride)
                                            buf.rewind()
                                            for (row in 0 until h) {
                                                val toRead = minOf(rowStride, buf.remaining())
                                                if (toRead <= 0) break
                                                buf.get(rowBuf, 0, toRead)
                                                System.arraycopy(rowBuf, 0, yData, row * w, minOf(w, toRead))
                                            }
                                        }
                                        val source = PlanarYUVLuminanceSource(yData, w, h, 0, 0, w, h, false)
                                        val result = runCatching {
                                            qrReader.decode(BinaryBitmap(HybridBinarizer(source)), decodeHints)
                                        }.getOrNull() ?: runCatching {
                                            qrReader.decode(BinaryBitmap(HybridBinarizer(source.invert())), decodeHints)
                                        }.getOrNull()
                                        val raw = result?.text
                                        if (!raw.isNullOrBlank() && !handled) {
                                            handled = true
                                            mainExecutor.execute { onCodeScanned(raw) }
                                        }
                                    }
                                } finally {
                                    runCatching { qrReader.reset() }
                                    imageProxy.close()
                                }
                            }
                        }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    }
                }, mainExecutor)
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
        Text(
            "Point at Jam QR code",
            style = GravitMonoStyle,
            fontSize = 11.sp,
            color = GxTokens.Colors.VideoHud.text.copy(alpha = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = GxTokens.Spacing.s8)
        )
    }
    Spacer(Modifier.height(GxTokens.Spacing.s8))
    GravitPillButton(text = "Cancel Scan", primary = false, onClick = onClose, modifier = Modifier.fillMaxWidth())
}
