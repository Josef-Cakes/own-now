package app.own.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.LruCache
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/** Grid icon decoding must not run on the UI thread during a fling. */
internal class GridIconLoader(context: Context) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(2) { task ->
        Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }.apply { name = "OWN-grid-icon"; isDaemon = true }
    }
    private data class Key(val app: String, val activity: String?, val source: String?, val icon: Int, val px: Int)
    // Sized raster icons, not full-resolution app assets; no disk cache.
    private val cache = object : LruCache<Key, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }
    private val pending = mutableMapOf<Key, MutableList<WeakReference<TextView>>>()
    private var closed = false

    fun bind(view: TextView, app: LaunchableApp, px: Int) {
        val info = app.info?.activityInfo
        val key = Key(app.key, info?.name, info?.applicationInfo?.sourceDir, info?.icon ?: 0, px)
        if (view.tag == key) return
        view.tag = key
        cache.get(key)?.let { apply(view, it, px); return }
        // Reserve the final icon's exact bounds so loaded icons cannot move the grid.
        val placeholder = ColorDrawable(Color.TRANSPARENT).apply { setBounds(0, 0, px, px) }
        view.setCompoundDrawablesRelative(null, placeholder, null, null)
        if (closed) return
        pending[key]?.let { refs -> refs.add(WeakReference(view)); return }
        pending[key] = mutableListOf(WeakReference(view))
        worker.execute {
            val bitmap = try {
                val drawable = app.info?.loadIcon(appContext.packageManager)
                    ?: appContext.getDrawable(R.drawable.ic_phone)
                drawable?.let {
                    Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { result ->
                        it.setBounds(0, 0, px, px)
                        it.draw(Canvas(result))
                    }
                }
            } catch (_: RuntimeException) { null }
            main.post {
                val refs = pending.remove(key)
                if (!closed && bitmap != null) {
                    cache.put(key, bitmap)
                    refs?.forEach { ref ->
                        val target = ref.get()
                        // GridView may recycle this view before background work finishes.
                        if (target != null && target.tag == key) apply(target, bitmap, px)
                    }
                } else if (!closed) {
                    // Permit a future bind to retry, while avoiding a wrong app icon.
                    refs?.forEach { ref -> ref.get()?.let { if (it.tag == key) it.tag = null } }
                }
            }
        }
    }

    private fun apply(view: TextView, bitmap: Bitmap, px: Int) {
        val icon = BitmapDrawable(view.resources, bitmap).apply { setBounds(0, 0, px, px) }
        view.setCompoundDrawablesRelative(null, icon, null, null)
    }

    fun close() {
        closed = true
        pending.clear()
        cache.evictAll()
        worker.shutdownNow()
    }
}
