package com.passmanager.pairing

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The camera, looking for one QR code. Compose it only once CAMERA has been granted.
 *
 * [onText] gets each decoded text on the main thread. Once it answers true nothing is delivered again: a
 * second delivery would start a second handshake. A text it refuses is not offered again for a moment, or
 * the caller's reply would flicker.
 *
 * Leaving the composition releases the camera (ADR-0001). No frame outlives its own analysis.
 *
 * [onUnavailable] is called once: there is no usable camera, binding it failed, or it did not open.
 */
@Composable
fun QrScanner(
    onText: (String) -> Boolean,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }

    DisposableEffect(context, lifecycleOwner) {
        val scan = CameraScan(
            lifecycleOwner = lifecycleOwner,
            onSurfaceRequest = { surfaceRequest = it },
            onText = { currentOnText(it) },
            onUnavailable = { currentOnUnavailable() },
        )
        scan.start(context)
        onDispose {
            scan.close()
            surfaceRequest = null
        }
    }

    // Here before the picture is, so that the layout does not jump.
    Box(modifier.fillMaxSize()) {
        surfaceRequest?.let { request ->
            // EMBEDDED draws into the activity's own window, which is FLAG_SECURE; the default is a separate
            // surface, which is not, and which ignores the caller's clip.
            CameraXViewfinder(
                surfaceRequest = request,
                modifier = Modifier.fillMaxSize(),
                implementationMode = ImplementationMode.EMBEDDED,
            )
        }
    }
}

/** The analysis thread only decodes; every decision is taken on the main thread, so there is nothing to lock. */
private class CameraScan(
    private val lifecycleOwner: LifecycleOwner,
    private val onSurfaceRequest: (SurfaceRequest) -> Unit,
    private val onText: (String) -> Boolean,
    private val onUnavailable: () -> Unit,
) {
    /** This scan's own handler, so that closing can take back a text still queued. */
    private val main = Handler(Looper.getMainLooper())

    private val analysisThread: ExecutorService = Executors.newSingleThreadExecutor()

    /** The shape of the analysis frames: a wider preview would show a code no frame has in it. */
    private val preview: Preview = Preview.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .build()
        )
        .build()

    /**
     * Only the latest frame, because decoding is slower than the camera. At CameraX's default of 640×480 the
     * desktop's QR has about two pixels a module from arm's length, too few for ZXing; at 1080 lines, five.
     */
    private val analysis: ImageAnalysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(
                        AnalysisSize,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                )
                .build()
        )
        .build()

    private var boundTo: ProcessCameraProvider? = null

    /**
     * The only sign that another application holds the camera: binding it does not throw. CameraX keeps
     * trying, so [onUnavailable] waits [HeldMillis] after an error.
     */
    private var state: LiveData<CameraState>? = null
    private val watch = Observer<CameraState> { if (it.error != null) main.postDelayed(::failUnlessOpen, HeldMillis) }

    /** A provider that arrives after closing binds nothing. */
    private var closed = false

    /** A text was accepted, or the scan was closed. The only field the analysis thread reads. */
    @Volatile
    private var over = false

    /** The last text the caller refused, for [RefusedPauseMillis]. */
    private var refused: String? = null
    private val forgetRefused = Runnable { refused = null }

    fun start(context: Context) {
        val pending = try {
            ProcessCameraProvider.getInstance(context)
        } catch (_: Exception) {
            null
        }
        if (pending == null) {
            fail()
        } else {
            pending.addListener({ if (!closed) bind(pending) }, Executor { main.post(it) })
        }
    }

    /**
     * The order matters: the analyzer first, so that no frame is sent to a thread about to end; the thread
     * last, and not with `shutdownNow`, so that a frame it already has is still closed.
     */
    fun close() {
        if (closed) return
        closed = true
        over = true
        analysis.clearAnalyzer()
        preview.setSurfaceProvider(null)
        state?.removeObserver(watch)
        boundTo?.unbind(preview, analysis)
        boundTo = null
        main.removeCallbacksAndMessages(null)
        analysisThread.shutdown()
        refused = null
    }

    private fun bind(pending: ListenableFuture<ProcessCameraProvider>) {
        // Whatever is thrown here means the same to the owner: no camera.
        val bound = try {
            val cameras = pending.get()
            // The front camera is for a tablet that has no other.
            val facing = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                .firstOrNull { cameras.hasCamera(it) }
            if (facing != null) {
                preview.setSurfaceProvider { request ->
                    if (closed) request.willNotProvideSurface() else onSurfaceRequest(request)
                }
                analysis.setAnalyzer(analysisThread, ::analyze)
                val camera = cameras.bindToLifecycle(lifecycleOwner, facing, preview, analysis)
                boundTo = cameras
                state = camera.cameraInfo.cameraState.also { it.observe(lifecycleOwner, watch) }
            }
            facing != null
        } catch (_: Exception) {
            false
        }
        if (!bound) fail()
    }

    private fun failUnlessOpen() {
        val now = state?.value
        if (now?.type != CameraState.Type.OPEN || now.error != null) fail()
    }

    /** Called outside any `try`, so that a callback that throws is not taken for a camera that did. */
    private fun fail() {
        close()
        onUnavailable()
    }

    /** On the analysis thread. An image that is never closed is the last one CameraX hands out. */
    private fun analyze(image: ImageProxy) {
        val text = try {
            if (over) null else decode(image)
        } finally {
            image.close()
        }
        if (text != null) main.post { offer(text) }
    }

    /** A new array for each frame: a reused one would keep the last frame as long as the scanner lives. */
    private fun decode(image: ImageProxy): String? {
        val plane = image.planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        val luminance = ByteArray(buffer.remaining())
        buffer.get(luminance)
        return QrDecoder.decode(luminance, image.width, image.height, plane.rowStride)
    }

    /** On the main thread. */
    private fun offer(text: String) {
        if (over || text == refused) return
        if (onText(text)) {
            over = true
            analysis.clearAnalyzer()
            main.removeCallbacksAndMessages(null)
            refused = null
        } else {
            refused = text
            main.removeCallbacks(forgetRefused)
            main.postDelayed(forgetRefused, RefusedPauseMillis)
        }
    }

    private companion object {
        val AnalysisSize = Size(1920, 1080)

        /** Long enough to read why. */
        const val RefusedPauseMillis = 1_500L

        /** A few of CameraX's own tries, which come half a second apart. */
        const val HeldMillis = 2_000L
    }
}
