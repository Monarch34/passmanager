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
 * The camera, looking for one QR code.
 *
 * A viewfinder that fills whatever bounds [modifier] gives it, and behind it the camera's
 * frames handed to [QrDecoder] as fast as it can read them. That is all of it: no frame
 * around the picture, no caption, no torch button, no permission request. The screen that
 * shows this draws those, and it composes this only once CAMERA has been granted — asking is
 * a conversation with the user, with a rationale and a way to the settings when the answer
 * is no, and a viewfinder is the wrong place to hold it.
 *
 * ### Single shot
 *
 * [onText] is called on the main thread with each text a frame decodes to, and answers
 * whether it was the QR the caller wanted. The moment it answers true the analysis stops
 * and nothing is delivered again — not from a frame that was already being decoded, not from
 * one already waiting for the main thread. The caller starts a handshake with the text it
 * accepts, and a second delivery would start a second one.
 *
 * A text it refuses is remembered for a moment and not offered again meanwhile. A QR that is
 * not ours — or one of ours that has expired — sits in front of the lens for seconds, and
 * decodes many times in each of them; without this the caller would be told the same thing
 * that often, and whatever it says in reply would flicker. After the pause the text is
 * forgotten, so the same one is offered once more: nothing here knows why it was refused.
 *
 * ### What is released, and when
 *
 * Leaving the composition unbinds the two use cases this bound — which, being all that was
 * bound, turns the camera off — clears the analyzer and ends the analysis thread. ADR-0001
 * asks for exactly that: a single-shot capture, and the camera released on dispose. It is
 * `unbind` of those two and not `unbindAll`, because the camera provider belongs to the
 * process and another screen's use cases are not this one's to take down.
 *
 * No frame outlives its own analysis, no bitmap is made, and a decoded text goes to [onText]
 * and nowhere else.
 *
 * [onUnavailable] is called, once, when the device has no camera this can use, when binding it
 * failed, or when it did not open: another application may hold it. It is the caller's cue to
 * say so instead of showing an empty square.
 */
@Composable
fun QrScanner(
    onText: (String) -> Boolean,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // The scan lives across recompositions and the caller's lambdas do not. Read through
    // these, it calls whichever pair the latest composition passed in.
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

    // The box is here from the first frame so that the caller's modifier — its size, its
    // clip, its background — applies while the camera is still opening, and the layout does
    // not jump when the picture arrives.
    Box(modifier.fillMaxSize()) {
        surfaceRequest?.let { request ->
            // EMBEDDED draws the picture into the activity's own window. The default on a
            // current phone is EXTERNAL, a separate surface composited behind the window,
            // which is cheaper and wrong here twice over: a rounded clip or a fade applied by
            // the caller does not reach it, and it is not part of the window this application
            // marks FLAG_SECURE. The extra copy per frame is nothing for a screen that is
            // open for seconds.
            CameraXViewfinder(
                surfaceRequest = request,
                modifier = Modifier.fillMaxSize(),
                implementationMode = ImplementationMode.EMBEDDED,
            )
        }
    }
}

/**
 * One binding of the camera: from [start] to [close], which is from the scanner entering the
 * composition to its leaving.
 *
 * Two threads meet here and everything is arranged so that only one field crosses between
 * them. The analysis thread decodes and does nothing else; every decision — whether a text
 * is offered, whether the scan is over — is taken on the main thread, where [onText] has to
 * be called anyway. That leaves nothing to lock.
 */
private class CameraScan(
    private val lifecycleOwner: LifecycleOwner,
    private val onSurfaceRequest: (SurfaceRequest) -> Unit,
    private val onText: (String) -> Boolean,
    private val onUnavailable: () -> Unit,
) {
    /**
     * A handler of this scan's own rather than the shared main executor, so that closing can
     * take back whatever is still queued: a decoded text waiting here is dropped, not
     * delivered late and ignored.
     */
    private val main = Handler(Looper.getMainLooper())

    /** The one thread frames are decoded on. It exists for as long as this scan does. */
    private val analysisThread: ExecutorService = Executors.newSingleThreadExecutor()

    /**
     * The same shape as the analysis frames, so that everything the viewfinder shows is in
     * the picture being decoded. Left to its default the preview is 4:3, the shape of the
     * sensor, of which a 16:9 analysis frame is a crop: a code held at the edge of the
     * viewfinder would be in plain sight and outside every frame that was searched for it.
     */
    private val preview: Preview = Preview.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .build()
        )
        .build()

    /**
     * Frames of about 1920×1080, and only the latest one.
     *
     * CameraX's default for analysis is 640×480, at which the desktop's QR — fifty-odd
     * modules across some six centimetres of screen — comes out at about two pixels a module
     * from a comfortable distance. Fed pictures softened and made noisy the way a camera's
     * are, ZXing read none at two pixels a module, three in four at three, nine in ten at
     * four and every one at five. 720 lines puts arm's length at three to four, where a scan
     * depends on the frame after the one that failed; 1080 puts it at five or six, where the
     * first sharp frame is the one that reads. The price is a binarizer working on twice the
     * pixels for the few seconds this screen is open, and a frame that takes too long is
     * simply replaced by the next. More than this finds nothing that holding the phone a
     * little closer would not.
     *
     * `STRATEGY_KEEP_ONLY_LATEST` because decoding is slower than the camera. A frame that
     * arrives while one is being decoded replaces the one waiting, so the scanner looks at
     * where the phone is pointing now, not at a queue of where it was.
     *
     * The format is left at its default, YUV_420_888, whose first plane is the luminance
     * [QrDecoder] wants, with one byte per pixel by the format's own definition.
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

    /** Set once the use cases are bound, so that closing unbinds from the provider holding them. */
    private var boundTo: ProcessCameraProvider? = null

    /**
     * How the bound camera is doing. One that another application holds is bound without a throw,
     * and only this says that it did not open. CameraX goes on trying, and one just being let go of
     * opens on the next try, so [onUnavailable] waits [HeldMillis] after an error.
     */
    private var state: LiveData<CameraState>? = null
    private val watch = Observer<CameraState> { if (it.error != null) main.postDelayed(::failUnlessOpen, HeldMillis) }

    /** Closing twice is harmless, and a provider that arrives after closing binds nothing. */
    private var closed = false

    /**
     * No text is delivered once this is true: one was accepted, or the scan was closed. The
     * only field the analysis thread reads, so that a frame already queued behind the last
     * one is closed unread instead of decoded for nobody.
     */
    @Volatile
    private var over = false

    /**
     * The last text the caller refused, for [RefusedPauseMillis] and no longer. Forgotten by a
     * timer rather than compared against a clock, so that it is dropped on time even when no
     * later frame decodes to anything.
     */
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
     * Unbinds exactly what [bind] bound and stops everything that could still call out.
     *
     * In this order: the analyzer first, so no new frame is sent to a thread about to end;
     * then the camera; then the thread, with `shutdown` and not `shutdownNow`, so that a
     * frame already handed to it is still closed by the code that owns it.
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
        // Everything that can be thrown on the way to a bound camera means the same thing to
        // the person holding the phone, so it is all one answer: a provider that failed to
        // initialise, a camera that cannot be queried, a combination of use cases the device
        // refuses, a lifecycle already destroyed, and a SecurityException, should the
        // permission have gone between the caller's check and this line.
        val bound = try {
            val cameras = pending.get()
            // The back camera is the one that faces the desktop while the phone's screen faces
            // its owner. The front one is for the tablet that has no other: an awkward scan
            // rather than none.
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

    /** Outside any `try`, so that a callback that throws is not mistaken for a camera that did. */
    private fun fail() {
        close()
        onUnavailable()
    }

    /**
     * On the analysis thread. The image goes back to the camera whatever happens: CameraX
     * hands out a fixed few, and one that is never closed is the last frame analysed.
     */
    private fun analyze(image: ImageProxy) {
        val text = try {
            if (over) null else decode(image)
        } finally {
            image.close()
        }
        if (text != null) main.post { offer(text) }
    }

    /**
     * A fresh array for each frame rather than one kept and reused. A reused one would hold
     * the last frame for as long as the scanner lives; this one is garbage when the frame's
     * analysis returns, and a megabyte of short-lived garbage per frame is not worth saving
     * on a screen that is open for seconds. The copy itself cannot be avoided: the plane is
     * a direct buffer with no array behind it, and ZXing reads arrays.
     */
    private fun decode(image: ImageProxy): String? {
        val plane = image.planes[0]
        val buffer = plane.buffer
        buffer.rewind()
        val luminance = ByteArray(buffer.remaining())
        buffer.get(luminance)
        return QrDecoder.decode(luminance, image.width, image.height, plane.rowStride)
    }

    /** On the main thread, and the only place the caller is given a text. */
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

        /** Long enough that a refusal can be read, short enough that holding still is not a dead end. */
        const val RefusedPauseMillis = 1_500L

        /** Time for a few of CameraX's own tries, which come half a second apart. */
        const val HeldMillis = 2_000L
    }
}
