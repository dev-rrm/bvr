package com.example.bvr

import android.Manifest.permission.*
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*

fun Context.prefs() = getSharedPreferences("bvr", Context.MODE_PRIVATE)

private fun Activity.missing(): Array<String> {
    val wanted = mutableListOf(CAMERA, RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= 33) wanted += POST_NOTIFICATIONS
    return wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
}

private fun Activity.ready() = listOf(CAMERA, RECORD_AUDIO)
    .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

private fun Activity.send(action: String) =
    startForegroundService(Intent(this, RecorderService::class.java).setAction(action))

/** Camera icon: toggles recording, shows no settings. */
class CameraActivity : Activity() {
    private var sent = false
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (missing().isNotEmpty()) requestPermissions(missing(), 1)
    }
    override fun onResume() {
        super.onResume()
        if (sent || !ready()) return
        sent = true
        send(RecorderService.TOGGLE)
        // Stay visible briefly so Android allows the camera service to start.
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 1500)
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        if (!ready()) { Toast.makeText(this, "Camera and microphone are required", Toast.LENGTH_LONG).show(); finish() }
    }
}

class ConfigActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 48, 48, 48); fitsSystemWindows = true }
        fun choice(title: String, key: String, labels: List<String>, def: Int) {
            root.addView(TextView(this).apply { text = title })
            root.addView(Spinner(this).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, labels)
                setSelection(prefs().getInt(key, def))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(a: AdapterView<*>?, v: android.view.View?, i: Int, id: Long) {
                        prefs().edit().putInt(key, i).apply()
                    }
                    override fun onNothingSelected(a: AdapterView<*>?) {}
                }
            })
        }
        fun button(title: String, run: () -> Unit) =
            root.addView(Button(this).apply { text = title; setOnClickListener { run() } })
        choice("Recording duration", "duration", DURATIONS.map { "$it min" }, DURATIONS.lastIndex)
        choice("Camera", "camera", listOf("Back", "Front"), 0)
        choice("Video quality", "quality", listOf("SD", "HD", "Full HD"), 1)
        button("Arm volume buttons") { if (ready()) send(RecorderService.ARM) else requestPermissions(missing(), 1) }
        button("Disarm and stop") { stopService(Intent(this, RecorderService::class.java)) }
        setContentView(ScrollView(this).apply { addView(root) })
        if (missing().isNotEmpty()) requestPermissions(missing(), 1)
    }
}
