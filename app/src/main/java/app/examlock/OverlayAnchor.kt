package app.examlock

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Jendela transparan 1x1 piksel selama ujian. Android 10+ hanya mengizinkan aplikasi dengan izin
 * "Tampil di atas aplikasi lain" membuka layar dari latar belakang, dan Android 15 mensyaratkan
 * jendela overlay yang tampak. Tidak menghalangi sentuhan dan tidak terlihat.
 */
object OverlayAnchor {
    private var view: View? = null

    fun add(context: Context) {
        if (view != null || !Settings.canDrawOverlays(context)) return
        try {
            val app = context.applicationContext
            val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val v = View(app)
            val lp = WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            wm.addView(v, lp)
            view = v
        } catch (_: Exception) { }
    }

    fun remove(context: Context) {
        val v = view ?: return
        try {
            (context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v)
        } catch (_: Exception) { }
        view = null
    }
}
