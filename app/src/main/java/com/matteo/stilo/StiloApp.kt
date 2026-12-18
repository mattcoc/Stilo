package com.matteo.stilo

import android.app.Application
import com.matteo.stilo.data.HandwritingStore
import com.matteo.stilo.data.Nextcloud
import com.matteo.stilo.data.NoteinImport
import com.matteo.stilo.data.Repository
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.data.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
    lateinit var updater: Updater
        private set
    lateinit var hand: HandwritingStore
        private set

    override fun onCreate() {
        super.onCreate()
        Texts.context = this
        settings = SettingsStore(this)
        repo = Repository(this, scope)
        hand = HandwritingStore(this, scope)
        // Un backup ripristinato può portare con sé la calligrafia.
        repo.onRestored = { scope.launch { hand.reload() } }
        cloud = Nextcloud(this, repo, scope)
        cloud.schedule()
        notein = NoteinImport(this, repo, scope)
        notein.repairOldFolders()
        updater = Updater(this, scope, settings)
    }
}
