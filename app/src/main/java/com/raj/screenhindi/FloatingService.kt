package com.raj.screenhindi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** Holds the screen-capture permission result from MainActivity. */
object ProjectionHolder {
    var resultCode: Int = 0
    var data: Intent? = null
}

class FloatingService : Service() {

    companion object {
        const val ACTION_STOP = "com.raj.screenhindi.STOP"
        const val PREFS = "screen_hindi"
        const val KEY_HINGLISH = "hinglish_mode"
        private const val CHANNEL_ID = "screen_hindi"
        private const val NOTIF_ID = 101
    }

    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var buttonView: TextView? = null
    private var buttonParams: WindowManager.LayoutParams? = null
    private var resultView: View? = null

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    @Volatile private var latestBitmap: Bitmap? = null
    @Volatile private var capturePending = false
    @Volatile private var processing = false

    private var translator: Translator? = null

    // Last result, kept so the Hindi/Hinglish toggle can re-render instantly
    private var lastOriginal: Bitmap? = null
    private var lastLines: List<TranslatedLine> = emptyList()
    private var lastRendered: Bitmap? = null
    private var zoomView: ZoomImageView? = null
    private var modeButton: Button? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startAsForeground()
        setupTranslator()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection == null) {
            val data = ProjectionHolder.data
            if (data == null) {
                toast("Pehle app khol ke screenshot ki permission do")
                stopSelf()
                return START_NOT_STICKY
            }
            try {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                    as MediaProjectionManager
                projection = manager.getMediaProjection(ProjectionHolder.resultCode, data)
                projection?.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() {
                        mainHandler.post {
                            toast("Screenshot permission band ho gayi. App se dobara start karo")
                            stopSelf()
                        }
                    }
                }, mainHandler)
                startVirtualDisplay()
            } catch (e: Exception) {
                toast("Screenshot shuru nahi ho paya. App se dobara try karo")
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (buttonView == null) showFloatingButton()
        return START_STICKY
    }

    override fun onDestroy() {
        removeView(buttonView); buttonView = null
        removeView(resultView); resultView = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        translator?.close()
        super.onDestroy()
    }

    // ---------- Foreground notification ----------

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Screen Hindi", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, FloatingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Screen Hindi chal raha hai")
            .setContentText("Floating button dabao, screen Hindi me badal jayegi")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Band karo", stopIntent)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    // ---------- Screen capture ----------

    private fun startVirtualDisplay() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = try { reader.acquireLatestImage() } catch (_: Exception) { null }
                ?: return@setOnImageAvailableListener
            val bitmap = imageToBitmap(image, width, height)
            image.close()
            if (bitmap != null) {
                val old = latestBitmap
                latestBitmap = bitmap
                if (old != null && old !== bitmap && !capturePending) old.recycle()
                if (capturePending) {
                    capturePending = false
                    processScreenshot(bitmap)
                }
            }
        }, mainHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "ScreenHindi", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, mainHandler
        )
    }

    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap? {
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedWidth = width + rowPadding / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(buffer)
            if (paddedWidth == width) padded
            else Bitmap.createBitmap(padded, 0, 0, width, height).also { padded.recycle() }
        } catch (_: Exception) {
            null
        }
    }

    // ---------- Floating button ----------

    private fun showFloatingButton() {
        val size = dp(58)
        val button = TextView(this).apply {
            text = "हिं"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#6A1B9A"))
                setStroke(dp(2), Color.WHITE)
            }
            elevation = dp(6).toFloat()
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(220)
        }

        var downX = 0f; var downY = 0f
        var startX = 0; var startY = 0
        var moved = false
        button.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    if (moved) {
                        params.x = startX + dx
                        params.y = startY + dy
                        try { windowManager.updateViewLayout(button, params) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onButtonTapped()
                    true
                }
                else -> false
            }
        }

        buttonView = button
        buttonParams = params
        try {
            windowManager.addView(button, params)
        } catch (_: Exception) {
            toast("Floating button nahi dikh paya. Overlay permission check karo")
            stopSelf()
        }
    }

    private fun onButtonTapped() {
        if (processing) return
        // Hide the button first so it does not appear in the screenshot,
        // then wait for the next fresh frame.
        buttonView?.visibility = View.GONE
        capturePending = true
        mainHandler.postDelayed({
            if (capturePending) {
                capturePending = false
                val bitmap = latestBitmap
                if (bitmap != null) processScreenshot(bitmap)
                else {
                    buttonView?.visibility = View.VISIBLE
                    toast("Screenshot nahi mil paya, ek baar phir try karo")
                }
            }
        }, 900)
    }

    // ---------- OCR + translate + render ----------

    private fun setupTranslator() {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.HINDI)
            .build()
        translator = Translation.getClient(options)
    }

    private fun processScreenshot(screenshot: Bitmap) {
        if (processing) return
        processing = true
        val copy = screenshot.copy(Bitmap.Config.ARGB_8888, false)
        Thread {
            try {
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val visionText = Tasks.await(
                    recognizer.process(InputImage.fromBitmap(copy, 0))
                )
                recognizer.close()

                val rawLines = mutableListOf<Pair<Rect, String>>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        val text = line.text.trim()
                        if (text.isNotEmpty() && text.any { it.isLetter() }) {
                            rawLines.add(box to text)
                        }
                    }
                }
                if (rawLines.isEmpty()) {
                    mainHandler.post {
                        processing = false
                        buttonView?.visibility = View.VISIBLE
                        toast("Screen par koi English text nahi mila")
                    }
                    return@Thread
                }

                // Make sure the offline Hindi model is ready
                val tr = translator ?: throw IllegalStateException("translator")
                Tasks.await(tr.downloadModelIfNeeded())

                val cache = mutableMapOf<String, String>()
                val translated = rawLines.map { (box, text) ->
                    val hindi = cache.getOrPut(text) {
                        try { Tasks.await(tr.translate(text)) } catch (_: Exception) { text }
                    }
                    TranslatedLine(box, text, hindi)
                }

                lastOriginal = copy
                lastLines = translated
                val hinglish = isHinglishMode()
                val rendered = ImageRenderer.render(copy, translated, hinglish)
                lastRendered = rendered

                mainHandler.post {
                    processing = false
                    showResultWindow(rendered)
                }
            } catch (_: Exception) {
                mainHandler.post {
                    processing = false
                    buttonView?.visibility = View.VISIBLE
                    toast("Kuch gadbad ho gayi. Internet on karke ek baar phir try karo")
                }
            }
        }.start()
    }

    // ---------- Result window ----------

    private fun showResultWindow(bitmap: Bitmap) {
        removeView(resultView)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val width = (metrics.widthPixels * 0.92f).toInt()
        val height = (metrics.heightPixels * 0.82f).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            elevation = dp(10).toFloat()
        }

        val title = TextView(this).apply {
            text = "Screen Hindi — zoom karne ke liye do ungliyon se phailao"
            textSize = 13f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
        }
        root.addView(title)

        val zoom = ZoomImageView(this)
        zoomView = zoom
        root.addView(
            zoom,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        zoom.setZoomBitmap(bitmap)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }

        val modeBtn = Button(this).apply {
            text = if (isHinglishMode()) "हिंदी" else "Hinglish"
            setOnClickListener { toggleMode() }
        }
        modeButton = modeBtn
        buttonRow.addView(modeBtn, rowParams())

        buttonRow.addView(Button(this).apply {
            text = "Save"
            setOnClickListener { saveImage() }
        }, rowParams())

        buttonRow.addView(Button(this).apply {
            text = "Share"
            setOnClickListener { shareImage() }
        }, rowParams())

        buttonRow.addView(Button(this).apply {
            text = "Band karo"
            setOnClickListener { closeResult() }
        }, rowParams())

        root.addView(buttonRow)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            width, height, type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        resultView = root
        try {
            windowManager.addView(root, params)
        } catch (_: Exception) {
            toast("Result window nahi khul payi")
            buttonView?.visibility = View.VISIBLE
        }
    }

    private fun rowParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        }

    private fun closeResult() {
        removeView(resultView)
        resultView = null
        zoomView = null
        buttonView?.visibility = View.VISIBLE
    }

    private fun toggleMode() {
        val original = lastOriginal ?: return
        val newMode = !isHinglishMode()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_HINGLISH, newMode).apply()
        modeButton?.text = if (newMode) "हिंदी" else "Hinglish"
        Thread {
            val rendered = ImageRenderer.render(original, lastLines, newMode)
            lastRendered = rendered
            mainHandler.post { zoomView?.setZoomBitmap(rendered) }
        }.start()
    }

    private fun isHinglishMode(): Boolean =
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HINGLISH, false)

    // ---------- Save / Share ----------

    private fun saveImage() {
        val bitmap = lastRendered ?: return
        Thread {
            try {
                val name = "ScreenHindi_${System.currentTimeMillis()}.png"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/ScreenHindi"
                        )
                    }
                }
                val uri = contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                ) ?: throw IllegalStateException("insert")
                contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                mainHandler.post { toast("Gallery me save ho gaya") }
            } catch (_: Exception) {
                mainHandler.post { toast("Save nahi ho paya") }
            }
        }.start()
    }

    private fun shareImage() {
        val bitmap = lastRendered ?: return
        Thread {
            try {
                val dir = File(cacheDir, "shared").apply { mkdirs() }
                val file = File(dir, "screen_hindi.png")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                val uri: Uri = FileProvider.getUriForFile(
                    this, "com.raj.screenhindi.fileprovider", file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                mainHandler.post {
                    startActivity(
                        Intent.createChooser(intent, "Kahan bhejna hai?")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            } catch (_: Exception) {
                mainHandler.post { toast("Share nahi ho paya") }
            }
        }.start()
    }

    // ---------- Helpers ----------

    private fun removeView(view: View?) {
        if (view == null) return
        try { windowManager.removeView(view) } catch (_: Exception) {}
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        mainHandler.post { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }
}
