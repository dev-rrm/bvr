package com.example.bvr

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.*
import android.provider.MediaStore
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService

class RecorderService : LifecycleService() {
    companion object { const val ARM = "arm"; const val TOGGLE = "toggle" }

    private lateinit var session: MediaSession
    private lateinit var wake: PowerManager.WakeLock
    private var silence: AudioTrack? = null
    private var recording: Recording? = null
    private var starting = false
    private var dead = false
    private var lastPress = 0L

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = listen(i.action == Intent.ACTION_SCREEN_OFF)
    }

    override fun onCreate() {
        super.onCreate()
        val power = getSystemService(PowerManager::class.java)
        wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bvr:armed").apply { acquire() }
        session = MediaSession(this, "bvr")
        session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        session.setPlaybackToRemote(object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
            override fun onAdjustVolume(direction: Int) {
                val now = SystemClock.elapsedRealtime()
                if (shouldToggle(direction, power.isInteractive, now, lastPress)) { lastPress = now; toggle() }
            }
        })
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        listen(!power.isInteractive)
    }

    /** Take over the volume keys only while the screen is off. */
    private fun listen(on: Boolean) {
        session.isActive = on
        silence?.release()
        silence = null
        if (!on) return
        // Silent looping audio: some phones route keys only to apps that are playing.
        val frames = 8000
        silence = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(8000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(frames * 2).build()
            .apply { write(ShortArray(frames), 0, frames); setLoopPoints(0, frames, -1); play() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        show()
        if (intent?.action == TOGGLE) toggle()
        return Service.START_NOT_STICKY
    }

    private fun show() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("rec", "Recorder", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(TOGGLE), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "rec")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(if (recording != null) "Recording" else "Armed: volume buttons start recording")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, if (recording != null) "Stop" else "Record", stop).build())
            .build()
        startForeground(1, n)
    }

    private fun toggle() {
        recording?.let { it.stop(); return }
        if (starting) return
        starting = true
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!dead) try { start(future.get()) } catch (e: Exception) { fail(e.message) }
            starting = false
        }, ContextCompat.getMainExecutor(this))
    }

    @SuppressLint("MissingPermission")
    private fun start(provider: ProcessCameraProvider) {
        val p = prefs()
        val quality = listOf(Quality.SD, Quality.HD, Quality.FHD)[p.getInt("quality", 1)]
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality))).build()
        val capture = VideoCapture.withOutput(recorder)
        val camera = if (p.getInt("camera", 0) == 1) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        provider.unbindAll()
        provider.bindToLifecycle(this, camera, capture)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "BVR_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/BVR")
        }
        val minutes = DURATIONS[p.getInt("duration", DURATIONS.lastIndex)]
        val output = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).setDurationLimitMillis(minutes * 60_000L).build()
        recording = recorder.prepareRecording(this, output).withAudioEnabled()
            .start(ContextCompat.getMainExecutor(this)) { event ->
                if (event is VideoRecordEvent.Start) { buzz(longArrayOf(0, 150)); if (!dead) show() }
                if (event is VideoRecordEvent.Finalize) {
                    recording = null
                    provider.unbindAll()
                    if (!event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED)
                        buzz(longArrayOf(0, 150, 150, 150))
                    else fail("error ${event.error}")
                    if (!dead) show()
                }
            }
    }

    private fun fail(why: String?) {
        buzz(longArrayOf(0, 800))
        Toast.makeText(this, "Recording failed: $why", Toast.LENGTH_LONG).show()
    }

    @Suppress("DEPRECATION")
    private fun buzz(pattern: LongArray) = getSystemService(Vibrator::class.java).vibrate(
        VibrationEffect.createWaveform(pattern, -1),
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())

    override fun onDestroy() {
        dead = true
        recording?.stop()
        unregisterReceiver(screen)
        silence?.release()
        session.release()
        wake.release()
        super.onDestroy()
    }
}
