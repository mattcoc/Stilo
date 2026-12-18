package com.matteo.stilo

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/** I testi dell'interfaccia stanno nelle risorse (inglese di base, italiano e russo): qui si leggono anche fuori dalle composable. */
object Texts {
    internal lateinit var context: Context
}

fun str(@StringRes id: Int): String = Texts.context.getString(id)

fun str(@StringRes id: Int, vararg args: Any?): String = Texts.context.getString(id, *args)

fun plural(@PluralsRes id: Int, count: Int, vararg args: Any?): String = Texts.context.resources.getQuantityString(id, count, *args)
