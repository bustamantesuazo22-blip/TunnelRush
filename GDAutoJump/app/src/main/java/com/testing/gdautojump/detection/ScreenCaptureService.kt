package com.testing.gdautojump.detection

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.testing.gdautojump.R

/**
 * Servicio en primer plano que captura la pantalla a resolución reducida
 * y alimenta cada frame a [ColorDetectionEngine].
 *
 * Flujo: MainActivity solicita el permiso de MediaProjection, guarda el
 * resultado en [ProjectionHolder] y arranca este servicio. El servicio
 * crea un VirtualDisplay a 1/4 de resolución sobre un ImageReader RGBA;
 * cada imagen disponible se convierte a Bitmap y se analiza.
 */
class ScreenCaptureService : Service() {

    companion object {
        private const val TAG = "ScreenCapture"
        private const val CHANNEL_ID = "capture_channel"
        private const val NOTIFICATION_ID = 2001
        /** Factor de reducción de la captura (1/4 de resolución). */
        private const val DOWNSCALE = 4

        @Volatile
        var isRunning = false
            private set

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenCaptureService::class.java))
        }
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var reusableBitmap: Bitmap? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // El usuario revocó la captura desde la barra de estado
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithType()

        val token = ProjectionHolder.consume()
        if (token == null) {
            Log.w(TAG, "Sin token de MediaProjection: deteniendo servicio")
            stopSelf()
            return START_NOT_STICKY
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(token.first, token.second)?.also { mp ->
            mp.registerCallback(projectionCallback, null)
            startCapture(mp)
        }

        if (projection == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        ColorDetectionEngine.reset()
        isRunning = true
        return START_NOT_STICKY
    }

    /** Crea el VirtualDisplay reducido y el pipeline de análisis. */
    private fun startCapture(mp: MediaProjection) {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val size = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(size)

        val w = (size.x / DOWNSCALE).coerceAtLeast(64)
        val h = (size.y / DOWNSCALE).coerceAtLeast(64)
        val density = resources.displayMetrics.densityDpi

        val thread = HandlerThread("CaptureThread").also { it.start() }
        captureThread = thread
        val handler = Handler(thread.looper)

        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val paddedW = rowStride / pixelStride

                // Bitmap reutilizable para evitar presión de GC por frame
                val bmp = reusableBitmap?.takeIf { it.width == paddedW && it.height == h }
                    ?: Bitmap.createBitmap(paddedW, h, Bitmap.Config.ARGB_8888)
                        .also { reusableBitmap = it }

                bmp.copyPixelsFromBuffer(plane.buffer)
                ColorDetectionEngine.analyze(bmp)
            } catch (e: Exception) {
                Log.e(TAG, "Error analizando frame", e)
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = mp.createVirtualDisplay(
            "gd_autojump_capture", w, h, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, handler
        )
        Log.i(TAG, "Captura iniciada a ${w}x${h}")
    }

    override fun onDestroy() {
        isRunning = false
        virtualDisplay?.release()
        imageReader?.close()
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        captureThread?.quitSafely()
        ColorDetectionEngine.reset()
        super.onDestroy()
    }

    // ---------------- Notificación de primer plano ----------------

    private fun startForegroundWithType() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.capture_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setContentText(getString(R.string.capture_notification_text))
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
