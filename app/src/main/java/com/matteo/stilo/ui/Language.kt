package com.matteo.stilo.ui

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.RequiresApi
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Lingue dell'interfaccia; "" segue quella del sistema. */
val Languages = listOf("", "en", "it", "ru")

fun languageName(tag: String): String = when (tag) {
    "" -> str(R.string.language_system)
    "en" -> "English"
    "it" -> "Italiano"
    "ru" -> "Русский"
    else -> tag
}

@RequiresApi(33)
fun appLanguage(context: Context): String {
    val list = context.getSystemService(LocaleManager::class.java).applicationLocales
    return if (list.isEmpty) "" else list[0].language.takeIf { it in Languages } ?: ""
}

/** Android ricrea le schermate con la lingua nuova e la mostra anche nelle impostazioni di sistema dell'app. */
@RequiresApi(33)
fun setAppLanguage(context: Context, tag: String) {
    context.getSystemService(LocaleManager::class.java).applicationLocales =
        if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
}
