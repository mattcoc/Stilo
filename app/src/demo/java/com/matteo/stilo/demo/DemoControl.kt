package com.matteo.stilo.demo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.ThemeMode
import com.matteo.stilo.data.Tool

/**
 * Comandi da adb per preparare una ripresa, per esempio:
 * `am broadcast -a com.matteo.stilo.demo.CONTROL -p com.matteo.stilo.demo --es cmd pen --es value HIGHLIGHTER`
 */
class DemoControl : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? StiloApp ?: return
        val value = intent.getStringExtra("value").orEmpty()
        val done = runCatching {
            when (intent.getStringExtra("cmd")) {
                "theme" -> app.settings.update { it.copy(theme = ThemeMode.valueOf(value)) }
                "wallpaper" -> app.settings.update { it.copy(wallpaperColors = value.toBoolean()) }
                "tool" -> app.settings.update { it.copy(tool = Tool.valueOf(value)) }
                "pen" -> app.settings.update { it.copy(tool = Tool.PEN, pen = PenKind.valueOf(value)) }
                "color" -> app.settings.update { s -> s.withPreset(s.pen, s.preset(s.pen).copy(colorIndex = value.toInt())) }
                "width" -> app.settings.update { s -> s.withPreset(s.pen, s.preset(s.pen).copy(widthIndex = value.toInt())) }
                "status" -> Unit
                else -> error("comando sconosciuto")
            }
        }
        val s = app.settings.value
        val state = "tool=${s.tool} pen=${s.pen} theme=${s.theme} ready=${DemoSeed.ready}"
        Log.i(DemoSeed.TAG, if (done.isSuccess) "ok $state" else "errore ${done.exceptionOrNull()?.message} $state")
        resultData = state
    }
}
