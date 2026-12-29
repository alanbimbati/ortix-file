/*
 * Copyright 2025-2026 The FairScan authors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option)
 * any later version.
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
 * more details.
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Adattato per Ortix, dicembre 2026, da CameraPreview.kt di FairScan 2.5.0.
 */
package it.ortix.file.scanner

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.util.Log
import android.util.Size
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.fairscan.app.ui.screens.camera.lerpQuad
import org.fairscan.app.ui.screens.crop.toOffset
import org.fairscan.imageprocessing.Quad
import org.fairscan.imageprocessing.scaledTo
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max

enum class StatoFotocamera { AVVIO, PRONTA, ASSENTE }

/** Anteprima, analisi e scatto con CameraX. */
class Fotocamera {
    var stato by mutableStateOf(StatoFotocamera.AVVIO)
    var luce by mutableStateOf(false)
        private set
    var haLuce by mutableStateOf(false)
        private set
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var focal: Float? = null

    fun collega(owner: LifecycleOwner, provider: ProcessCameraProvider, view: PreviewView, analyze: (ImageProxy) -> Unit, executor: java.util.concurrent.Executor) {
        val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
            .firstOrNull { provider.hasCamera(it) }
        if (selector == null) {
            stato = StatoFotocamera.ASSENTE
            return
        }
        val ratio = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val screen = ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build()
        val preview = Preview.Builder().setResolutionSelector(screen).build()
        preview.surfaceProvider = view.surfaceProvider
        val analysis = ImageAnalysis.Builder().setResolutionSelector(screen)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
        analysis.setAnalyzer(executor, analyze)
        val photo = ImageCapture.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder().setAspectRatioStrategy(ratio).setResolutionStrategy(
                    // Circa Elaborazione.MAX_PHOTO.
                    ResolutionStrategy(
                        Size(3264, 2448), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                    )
                ).build()
            )
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
        provider.unbindAll()
        val bound = provider.bindToLifecycle(owner, selector, analysis, preview, photo)
        camera = bound
        capture = photo
        focal = focale(bound)
        haLuce = bound.cameraInfo.hasFlashUnit()
        bound.cameraInfo.torchState.observe(owner) { luce = it == TorchState.ON }
        stato = StatoFotocamera.PRONTA
    }

    fun scatta(context: Context, done: (ImageProxy?, Float?) -> Unit) {
        val capture = capture ?: return done(null, null)
        capture.takePicture(
            ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) = done(image, focal)
                override fun onError(exception: ImageCaptureException) {
                    Log.w("OrtixScanner", "Scatto non riuscito", exception)
                    done(null, null)
                }
            }
        )
    }

    fun cambiaLuce() {
        camera?.cameraControl?.enableTorch(!luce)
    }

    fun mettiAFuoco(view: PreviewView, x: Float, y: Float) {
        val action = FocusMeteringAction.Builder(view.meteringPointFactory.createPoint(x, y))
            .setAutoCancelDuration(5, TimeUnit.SECONDS).build()
        camera?.cameraControl?.startFocusAndMetering(action)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun focale(camera: Camera): Float? {
        val info = Camera2CameraInfo.from(camera.cameraInfo)
        val lengths = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val sensor = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (lengths?.size != 1 || sensor == null) return null
        return (lengths[0] / max(sensor.width, sensor.height)).takeIf { it.isFinite() && it > 0 }
    }
}

@Composable
fun AnteprimaFotocamera(camera: Fotocamera, onFrame: (ImageProxy) -> Unit, quad: () -> Quad?, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember {
        PreviewView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            scaleType = PreviewView.ScaleType.FIT_CENTER
            // Una superficie normale: si dispone e si ritaglia come il resto della schermata.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        var disposed = false
        future.addListener({
            if (!disposed) {
                try {
                    camera.collega(owner, future.get(), view, onFrame, executor)
                } catch (e: ExecutionException) {
                    Log.w("OrtixScanner", "Fotocamera non disponibile", e)
                    camera.stato = StatoFotocamera.ASSENTE
                } catch (e: IllegalArgumentException) {
                    Log.w("OrtixScanner", "Fotocamera non disponibile", e)
                    camera.stato = StatoFotocamera.ASSENTE
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            if (future.isDone) {
                try {
                    future.get().unbindAll()
                } catch (e: ExecutionException) {
                    // Non era mai partita.
                }
            }
            executor.shutdown()
        }
    }
    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        BordoVivo(
            quad, Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { camera.mettiAFuoco(view, it.x, it.y) }
            }
        )
    }
}

@Composable
private fun BordoVivo(quad: () -> Quad?, modifier: Modifier) {
    val target = quad()
    var shown by remember { mutableStateOf<Quad?>(null) }
    val color = MaterialTheme.colorScheme.primary
    LaunchedEffect(target) {
        if (target == null) {
            shown = null
            return@LaunchedEffect
        }
        // Si avvicina in un terzo di secondo e poi si ferma, per non consumare batteria.
        repeat(FRAMES) {
            shown = shown?.let { lerpQuad(it, target, 0.2f) } ?: target
            withFrameNanos { }
        }
        shown = target
    }
    Canvas(modifier) {
        val current = shown?.scaledTo(1.0, 1.0, size.width.toDouble(), size.height.toDouble()) ?: return@Canvas
        current.edges().forEach { drawLine(color, it.from.toOffset(), it.to.toOffset(), 4.dp.toPx()) }
    }
}

private const val FRAMES = 20
