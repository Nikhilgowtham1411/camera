package com.nikhil.tunecam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.camera2.CaptureRequest
import android.graphics.drawable.GradientDrawable
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var glView: FilterGLView
    private lateinit var focusView: FocusView
    private lateinit var thumb: ImageView
    private lateinit var lookLabel: TextView
    private lateinit var zoomLabel: TextView
    private lateinit var flashIcon: IconView
    private lateinit var gridIcon: IconView
    private lateinit var gridView: GridView
    private lateinit var flashOverlay: View
    private val chips = ArrayList<ChipView>()

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var lens = CameraSelector.LENS_FACING_BACK
    private var flashMode = ImageCapture.FLASH_MODE_OFF
    private var currentLook: Look = Looks.all[0]
    private var lastUri: Uri? = null
    private var pendingJobs = 0
    private var targetRotation = android.view.Surface.ROTATION_0

    private val procExecutor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val shutterSound = MediaActionSound()
    private var orientationListener: android.view.OrientationEventListener? = null
    private lateinit var scaleDetector: ScaleGestureDetector
    private val hideFocus = Runnable { focusView.hideNow() }

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var touchMoved = false
    private var evDragging = false
    private var evStartNorm = 0.5f

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasCameraPermission()) startCamera()
        else Toast.makeText(this, "Camera permission kavali", Toast.LENGTH_LONG).show()
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()
    private fun dp(v: Int): Int = dp(v.toFloat())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())
        selectLook(0)

        orientationListener = object : android.view.OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val r = when {
                    o in 45..134 -> android.view.Surface.ROTATION_270
                    o in 135..224 -> android.view.Surface.ROTATION_180
                    o in 225..314 -> android.view.Surface.ROTATION_90
                    else -> android.view.Surface.ROTATION_0
                }
                if (r != targetRotation) {
                    targetRotation = r
                    imageCapture?.targetRotation = r
                }
            }
        }

        if (hasCameraPermission()) startCamera() else requestPerms()
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun requestPerms() {
        val list = ArrayList<String>()
        list.add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT < 29) list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        permLauncher.launch(list.toTypedArray())
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
        }

        val frame = FrameLayout(this)
        root.addView(frame, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        glView = FilterGLView(this)
        frame.addView(glView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        gridView = GridView(this).apply { visibility = View.GONE }
        frame.addView(gridView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        focusView = FocusView(this)
        frame.addView(focusView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // Clean floating top controls: compact, evenly spaced, and readable on narrow phones.
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(Color.argb(112, 12, 14, 18))
                setStroke(dp(1), Color.argb(45, 255, 255, 255))
            }
        }
        flashIcon = IconView(this, IconView.FLASH)
        gridIcon = IconView(this, IconView.GRID)
        val topSpacer = View(this)
        top.addView(flashIcon, LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(topSpacer, LinearLayout.LayoutParams(0, 1, 1f))
        val live = TextView(this).apply {
            text = "TUNE  •  CAMERA"
            setTextColor(Color.WHITE)
            textSize = 11f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        top.addView(live, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(gridIcon, LinearLayout.LayoutParams(dp(44), dp(44)))
        frame.addView(top, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(60), Gravity.TOP
        ).apply { leftMargin = dp(14); rightMargin = dp(14); topMargin = dp(12) })

        flashIcon.setOnClickListener { cycleFlash() }
        gridIcon.setOnClickListener {
            gridIcon.state = 1 - gridIcon.state
            gridView.visibility = if (gridIcon.state == 1) View.VISIBLE else View.GONE
        }

        zoomLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            alpha = 0f
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(155, 12, 14, 18))
                setStroke(dp(1), Color.argb(50, 255, 255, 255))
            }
        }
        frame.addView(zoomLabel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = dp(82) })

        lookLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            alpha = 0f
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(155, 12, 14, 18))
            }
        }
        frame.addView(lookLabel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        ).apply { bottomMargin = dp(18) })

        flashOverlay = View(this).apply {
            setBackgroundColor(Color.WHITE)
            alpha = 0f
            isClickable = false
        }
        frame.addView(flashOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // Dedicated bottom dock: filter carousel above a balanced capture-control row.
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(25, 27, 32), Color.rgb(9, 10, 13))
            ).apply {
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            }
            elevation = dp(10).toFloat()
        }
        root.addView(dock, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val filterHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(5))
        }
        val filterTitle = TextView(this).apply {
            text = "LOOKS"
            setTextColor(Color.WHITE)
            textSize = 10f
            letterSpacing = 0.18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val filterHint = TextView(this).apply {
            text = "Swipe to explore"
            setTextColor(Color.LTGRAY)
            alpha = 0.72f
            textSize = 10f
        }
        filterHeader.addView(filterTitle)
        filterHeader.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        filterHeader.addView(filterHint)
        dock.addView(filterHeader, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(20)
        ))

        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        Looks.all.forEachIndexed { i, look ->
            val chip = ChipView(this, look)
            chip.setOnClickListener { selectLook(i) }
            chips.add(chip)
            strip.addView(chip, LinearLayout.LayoutParams(dp(72), dp(86)))
        }
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            isFillViewport = false
        }
        scroll.addView(strip, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(86)
        ))
        dock.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(88)
        ))

        val controls = FrameLayout(this)
        dock.addView(controls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(82)
        ))

        thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.argb(60, 255, 255, 255))
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(60, 255, 255, 255))
                setStroke(dp(1), Color.argb(100, 255, 255, 255))
            }
        }
        thumb.setOnClickListener { openGallery() }
        controls.addView(thumb, FrameLayout.LayoutParams(dp(54), dp(54),
            Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(12) })

        val shutter = ShutterView(this)
        controls.addView(shutter, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        shutter.setOnClickListener { capture() }

        val switchWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(35, 255, 255, 255))
                setStroke(dp(1), Color.argb(65, 255, 255, 255))
            }
        }
        val sw = IconView(this, IconView.SWITCH)
        switchWrap.addView(sw, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        switchWrap.setOnClickListener { switchCamera() }
        sw.setOnClickListener { switchCamera() }
        controls.addView(switchWrap, FrameLayout.LayoutParams(dp(48), dp(48),
            Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(14) })

        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val cam = camera ?: return true
                val zs = cam.cameraInfo.zoomState.value ?: return true
                val nz = (zs.zoomRatio * d.scaleFactor).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                cam.cameraControl.setZoomRatio(nz)
                zoomLabel.text = String.format("%.1fx", nz)
                zoomLabel.animate().cancel()
                zoomLabel.alpha = 1f
                zoomLabel.animate().alpha(0f).setStartDelay(900).setDuration(300).start()
                return true
            }
        })
        glView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            if (scaleDetector.isInProgress) {
                touchMoved = true
                return@setOnTouchListener true
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    downTime = ev.eventTime
                    touchMoved = false
                    evDragging = focusView.active && hypot(ev.x - focusView.cx, ev.y - focusView.cy) < dp(120)
                    evStartNorm = focusView.evNorm
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - downY
                    if (evDragging && abs(dy) > dp(6)) {
                        touchMoved = true
                        adjustEv(evStartNorm - dy / dp(150).toFloat())
                    } else if (abs(ev.x - downX) > dp(14) || abs(dy) > dp(14)) {
                        touchMoved = true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!touchMoved && ev.eventTime - downTime < 500) focusAt(ev.x, ev.y)
                    evDragging = false
                }
            }
            true
        }
        return root
    }

    private fun selectLook(i: Int) {
        currentLook = Looks.all[i]
        glView.setLook(currentLook)
        chips.forEachIndexed { idx, c -> c.sel = idx == i }
        lookLabel.text = currentLook.label
        lookLabel.animate().cancel()
        lookLabel.alpha = 1f
        lookLabel.animate().alpha(0f).setStartDelay(900).setDuration(400).start()
    }

    private fun cycleFlash() {
        val cam = camera
        if (cam != null && !cam.cameraInfo.hasFlashUnit()) {
            Toast.makeText(this, "Flash ledu", Toast.LENGTH_SHORT).show()
            return
        }
        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        imageCapture?.flashMode = flashMode
        flashIcon.state = when (flashMode) {
            ImageCapture.FLASH_MODE_AUTO -> 1
            ImageCapture.FLASH_MODE_ON -> 2
            else -> 0
        }
    }

    private fun openGallery() {
        try {
            val u = lastUri
            if (u != null) {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } else {
                startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY))
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gallery open avvaledu", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------- camera

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            provider = f.get()
            bindUseCases()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindUseCases() {
        val p = provider ?: return
        p.unbindAll()
        val front = lens == CameraSelector.LENS_FACING_FRONT
        val selector = CameraSelector.Builder().requireLensFacing(lens).build()
        if (!p.hasCamera(selector)) {
            lens = CameraSelector.LENS_FACING_BACK
            bindUseCases()
            return
        }

        val previewRs = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val preview = Preview.Builder().setResolutionSelector(previewRs).build()
        val exec = ContextCompat.getMainExecutor(this)
        preview.setSurfaceProvider(exec) { request -> glView.attach(request, exec, front) }

        val captureRs = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(// Ask CameraX for the largest available 4:3 still size; each device falls back to
            // the closest supported output rather than being capped at a fixed 12 MP size.
            ResolutionStrategy(Size(10000, 7500), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val captureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(captureRs)
            .setJpegQuality(100)
            .setFlashMode(flashMode)
            .setTargetRotation(targetRotation)

        // Ask the device camera HAL for its best supported single-frame JPEG processing.
        // Unsupported request values are device-dependent; Camera2 may ignore them.
        Camera2Interop.Extender(captureBuilder)
            .setCaptureRequestOption(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
            .setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
            .setCaptureRequestOption(CaptureRequest.HOT_PIXEL_MODE, CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY)
            .setCaptureRequestOption(CaptureRequest.SHADING_MODE, CaptureRequest.SHADING_MODE_HIGH_QUALITY)
            .setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
            )
        val ic = captureBuilder.build()
        imageCapture = ic

        try {
            camera = p.bindToLifecycle(this, selector, preview, ic)
        } catch (e: Exception) {
            Toast.makeText(this, "Camera start error: " + e.message, Toast.LENGTH_LONG).show()
        }
        focusView.hideNow()
    }

    private fun switchCamera() {
        lens = if (lens == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        bindUseCases()
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        val display = glView.display ?: return
        val factory = DisplayOrientedMeteringPointFactory(display, cam.cameraInfo, glView.width.toFloat(), glView.height.toFloat())
        val pt = factory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
        focusView.showAt(x, y, currentEvNorm())
        handler.removeCallbacks(hideFocus)
        handler.postDelayed(hideFocus, 3500)
    }

    private fun currentEvNorm(): Float {
        val cam = camera ?: return 0.5f
        val st = cam.cameraInfo.exposureState
        val r = st.exposureCompensationRange
        if (r.upper == r.lower) return 0.5f
        return (st.exposureCompensationIndex - r.lower).toFloat() / (r.upper - r.lower)
    }

    private fun adjustEv(norm: Float) {
        val cam = camera ?: return
        val r = cam.cameraInfo.exposureState.exposureCompensationRange
        if (r.upper == r.lower) return
        val n = norm.coerceIn(0f, 1f)
        val idx = (r.lower + n * (r.upper - r.lower)).roundToInt()
        cam.cameraControl.setExposureCompensationIndex(idx)
        focusView.showAt(focusView.cx, focusView.cy, n)
        handler.removeCallbacks(hideFocus)
        handler.postDelayed(hideFocus, 3500)
    }

    // ---------------------------------------------------------------- capture

    private fun capture() {
        val ic = imageCapture ?: return
        val look = currentLook
        val mirror = lens == CameraSelector.LENS_FACING_FRONT
        shutterSound.play(MediaActionSound.SHUTTER_CLICK)
        flashOverlay.animate().cancel()
        flashOverlay.alpha = 0.6f
        flashOverlay.animate().alpha(0f).setDuration(220).start()

        pendingJobs++
        updateThumbBusy()
        ic.takePicture(procExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bytes: ByteArray
                try {
                    val buf = image.planes[0].buffer
                    bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                } finally {
                    image.close()
                }
                try {
                    val res = PhotoPipeline.run(applicationContext, bytes, look, mirror)
                    runOnUiThread {
                        lastUri = res.uri
                        thumb.setImageBitmap(res.thumb)
                        finishJob()
                    }
                } catch (t: Throwable) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Save error: " + t.message, Toast.LENGTH_LONG).show()
                        finishJob()
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Capture error: " + exception.message, Toast.LENGTH_LONG).show()
                    finishJob()
                }
            }
        })
    }

    private fun finishJob() {
        pendingJobs = (pendingJobs - 1).coerceAtLeast(0)
        updateThumbBusy()
    }

    private fun updateThumbBusy() {
        thumb.alpha = if (pendingJobs > 0) 0.5f else 1f
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onResume() {
        super.onResume()
        glView.onResume()
        orientationListener?.enable()
    }

    override fun onPause() {
        orientationListener?.disable()
        glView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        shutterSound.release()
        procExecutor.shutdown()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event?.repeatCount == 0) capture()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
