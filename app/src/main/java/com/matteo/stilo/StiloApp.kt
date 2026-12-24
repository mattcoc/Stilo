package com.matteo.stilo

import android.app.Application
import com.matteo.stilo.data.HandLearner
import com.matteo.stilo.data.HandRecognizer
import com.matteo.stilo.data.InkIndex
import com.matteo.stilo.data.Nextcloud
import com.matteo.stilo.data.NoteinImport
import com.matteo.stilo.data.Repository
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.data.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.matteo.stilo.data.Cover
import com.matteo.stilo.data.CoverPattern
import com.matteo.stilo.data.TextIndex
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class StiloApp : Application() {
    /** Vive quanto il processo: i salvataggi finiscono anche se si chiude subito l'editor. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var repo: Repository
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var cloud: Nextcloud
        private set
    lateinit var notein: NoteinImport
        private set
    lateinit var hand: HandLearner
        private set
    lateinit var recognizer: HandRecognizer
        private set
    lateinit var inkIndex: InkIndex
        private set
    lateinit var texts: TextIndex
        private set
    lateinit var updater: Updater
        private set

    override fun onCreate() {
        super.onCreate()
        Texts.context = this
        settings = SettingsStore(this)
        repo = Repository(this, scope)
        cloud = Nextcloud(this, repo, scope)
        cloud.schedule()
        notein = NoteinImport(this, repo, scope)
        notein.repairOldFolders()
        recognizer = HandRecognizer(this)
        hand = HandLearner(this, repo, recognizer, settings, scope)
        inkIndex = InkIndex(this, repo, recognizer, scope)
        texts = TextIndex(this, repo)
        repo.onRestored = { scope.launch { hand.reload() } }
        updater = Updater(this, scope, settings)
    }

    /** Crea una nota rapida con l'ultima carta usata e ne restituisce l'id. */
    fun quickNote(folderId: String? = null): String {
        val day = LocalDate.now().format(DateTimeFormatter.ofPattern(str(R.string.date_day_month), Locale.getDefault()))
        val s = settings.value
        val name = str(R.string.quick_note_title, day)
        val taken = repo.library.value.notebooks.mapTo(HashSet()) { it.title }
        val title = if (name !in taken) name else generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it !in taken }
        return repo.create(
            title, folderId, Cover(5, CoverPattern.PREVIEW), s.lastTemplate, s.lastTone, s.lastFormat,
        ).id
    }
}
