package com.matteo.stilo.demo

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inspector.WindowInspector
import com.matteo.stilo.StiloApp

/**
 * Avvio della variante demo, prima ancora dell'app. Prepara i contenuti di esempio, tiene acceso lo
 * schermo e nasconde le barre di sistema in tutte le finestre (anche dialoghi e menu), per le riprese.
 */
class DemoInit : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext as? Application ?: return true
        app.registerActivityLifecycleCallbacks(Screen)
        // Qui StiloApp.onCreate non è ancora passato: il repository esiste solo dopo.
        Handler(Looper.getMainLooper()).post {
            (app as? StiloApp)?.let(DemoSeed::start)
            if (Build.VERSION.SDK_INT >= 30) Choreographer.getInstance().postFrameCallback(Bars)
        }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    private object Screen : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // Le riprese sono in verticale (1600x2560), qualunque sia la posizione del tablet.
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.window.decorView.post { hide(activity.window.decorView) }
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = activity.window.decorView.post { hide(activity.window.decorView) }.let { }
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        fun hide(v: View) {
            if (Build.VERSION.SDK_INT < 30) return
            val c = v.windowInsetsController ?: return
            c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsets.Type.systemBars())
        }
    }

    /** A ogni fotogramma: se una finestra dell'app mostra le barre, le nasconde (a schermo intero). */
    private object Bars : Choreographer.FrameCallback {
        private var lastLog = 0L

        override fun doFrame(frameTimeNanos: Long) {
            if (Build.VERSION.SDK_INT >= 30) {
                for (v in WindowInspector.getGlobalWindowViews()) {
                    val insets = v.rootWindowInsets ?: continue
                    if (!insets.isVisible(WindowInsets.Type.systemBars())) continue
                    if (frameTimeNanos - lastLog > 2_000_000_000L) {
                        lastLog = frameTimeNanos
                        Log.i(DemoSeed.TAG, "barre visibili in ${v.javaClass.simpleName}, le nascondo")
                    }
                    hide(v)
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
}
