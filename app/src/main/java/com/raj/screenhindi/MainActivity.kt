package com.raj.screenhindi

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

class MainActivity : Activity() {

    companion object {
        private const val REQ_OVERLAY = 1001
        private const val REQ_CAPTURE = 1002
        private const val REQ_NOTIFICATIONS = 1003
    }

    private lateinit var statusText: TextView
    private lateinit var modeButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        requestNotificationPermission()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "Screen Hindi"
            textSize = 28f
            setTextColor(Color.parseColor("#6A1B9A"))
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Kisi bhi app ki screen ko ek tap me Hindi ya Hinglish me badlo.\n" +
                "Photo aur design waisa ka waisa, sirf English text badlega."
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(16))
        })

        statusText = TextView(this).apply {
            textSize = 14f
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.parseColor("#F3E5F5"))
        }
        root.addView(statusText)

        root.addView(sectionTitle("Step 1 — Floating button ki permission"))
        root.addView(actionButton("Overlay permission do") {
            if (Settings.canDrawOverlays(this)) {
                toast("Permission pehle se mili hui hai")
            } else {
                startActivityForResult(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    ),
                    REQ_OVERLAY
                )
            }
        })

        root.addView(sectionTitle("Step 2 — Hindi model download (sirf pehli baar, internet chahiye)"))
        root.addView(actionButton("Hindi model download karo") { downloadModel() })

        root.addView(sectionTitle("Step 3 — Shuru karo"))
        root.addView(actionButton("Floating button chalu karo") { startFloating() })
        root.addView(actionButton("Floating button band karo") {
            stopService(Intent(this, FloatingService::class.java))
            toast("Band ho gaya")
        })

        root.addView(sectionTitle("Bhasha chuno"))
        modeButton = actionButton("") { toggleMode() }
        root.addView(modeButton)
        updateModeButton()

        root.addView(TextView(this).apply {
            text = "\nKaise use karein:\n" +
                "1. Upar ke teeno step kar lo.\n" +
                "2. Koi bhi app kholo jisme English likha ho.\n" +
                "3. Screen par dikh raha gol \"हिं\" button dabao.\n" +
                "4. Thodi der me badi window khulegi — poori screen Hindi me.\n" +
                "5. Zoom karo, Save karo ya Share karo. Band karne ke liye \"Band karo\" dabao.\n\n" +
                "Button ko ungli se ghaseet kar kahin bhi le ja sakte ho."
            textSize = 14f
            setPadding(0, dp(16), 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.parseColor("#6A1B9A"))
        setPadding(0, dp(20), 0, dp(6))
    }

    private fun actionButton(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 15f
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(4), 0, dp(4)) }
        }

    private fun refreshStatus() {
        if (!::statusText.isInitialized) return
        val overlay = if (Settings.canDrawOverlays(this)) "✓ mil gayi" else "✗ abhi nahi mili"
        val mode = if (isHinglish()) "Hinglish (Roman Hindi)" else "हिंदी (Devanagari)"
        statusText.text = "Overlay permission: $overlay\nBhasha: $mode"
    }

    private fun downloadModel() {
        toast("Download shuru ho raha hai, thoda ruko...")
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.HINDI)
            .build()
        val translator = Translation.getClient(options)
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                toast("Hindi model taiyaar hai. Ab offline bhi chalega")
                translator.close()
            }
            .addOnFailureListener {
                toast("Download nahi ho paya. Internet check karke phir try karo")
                translator.close()
            }
    }

    private fun startFloating() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Pehle Step 1 ki overlay permission do")
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE)
            as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQ_CAPTURE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_OVERLAY -> refreshStatus()
            REQ_CAPTURE -> {
                if (resultCode == RESULT_OK && data != null) {
                    ProjectionHolder.resultCode = resultCode
                    ProjectionHolder.data = data
                    val intent = Intent(this, FloatingService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(intent)
                    } else {
                        startService(intent)
                    }
                    toast("Floating button chalu ho gaya. Ab koi app kholo aur \"हिं\" dabao")
                    moveTaskToBack(true)
                } else {
                    toast("Screenshot ki permission nahi mili, isliye shuru nahi ho paya")
                }
            }
        }
    }

    private fun toggleMode() {
        val prefs = getSharedPreferences(FloatingService.PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(FloatingService.KEY_HINGLISH, !isHinglish())
            .apply()
        updateModeButton()
        refreshStatus()
    }

    private fun isHinglish(): Boolean =
        getSharedPreferences(FloatingService.PREFS, Context.MODE_PRIVATE)
            .getBoolean(FloatingService.KEY_HINGLISH, false)

    private fun updateModeButton() {
        if (!::modeButton.isInitialized) return
        modeButton.text = if (isHinglish())
            "Abhi: Hinglish — हिंदी karne ke liye dabao"
        else
            "Abhi: हिंदी — Hinglish karne ke liye dabao"
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
