package com.matteo.stilo.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import com.matteo.stilo.BuildConfig
import com.matteo.stilo.StiloApp
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Aggiornamenti dall'ultima release pubblicata su GitHub ([BuildConfig.UPDATE_REPO]): controlla se c'è
 * una versione nuova, scarica l'APK, verifica che sia firmato come l'app installata e lo passa
 * all'installatore di Android. Le note non vengono toccate: l'app si aggiorna sopra sé stessa.
 */
class Updater(private val context: Context, private val scope: CoroutineScope, private val settings: SettingsStore) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Releases.Release) : State
        data class Downloading(val release: Releases.Release, val progress: Float) : State
        data class NeedsPermission(val release: Releases.Release, val file: File) : State
        data class Installing(val release: Releases.Release) : State
        data class Failed(val message: String, val release: Releases.Release?) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** La conferma dell'installazione chiesta da Android: la apre l'activity, che è in primo piano. */
    private val _confirm = MutableStateFlow<Intent?>(null)
    val confirm: StateFlow<Intent?> = _confirm

    /** "Più tardi" nascosto il riquadro in libreria per questa versione. */
    private val _later = MutableStateFlow<String?>(null)
    val later: StateFlow<String?> = _later

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private var job: Job? = null

    val enabled get() = BuildConfig.UPDATE_REPO.isNotBlank()

    /** Al massimo una volta al giorno, se l'utente non l'ha spento. */
    fun checkDaily() {
        if (!enabled || !settings.value.autoUpdates) return
        if (System.currentTimeMillis() - prefs.getLong(LAST_CHECK, 0L) < DAY) return
        check()
    }

    fun check() {
        if (!enabled || job?.isActive == true) return
        _state.value = State.Checking
        job = scope.launch {
            _state.value = try {
                val release = withContext(Dispatchers.IO) { latest() }
                prefs.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
                if (release != null && Releases.isNewer(release.version, BuildConfig.VERSION_NAME)) State.Available(release) else State.UpToDate
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Controllo aggiornamenti non riuscito", e)
                State.Failed("Non riesco a controllare gli aggiornamenti: sei connesso a internet?", null)
            }
        }
    }

    /** Scarica e installa la versione trovata. */
    fun update() {
        val release = when (val s = _state.value) {
            is State.Available -> s.release
            is State.Failed -> s.release ?: return check()
            is State.NeedsPermission -> return install(s.release, s.file)
            else -> return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { download(release) }
                verify(file)
                install(release, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Problem) {
                _state.value = if (e.upToDate) State.UpToDate else State.Failed(e.message.orEmpty(), release.takeIf { e.retry })
            } catch (e: Exception) {
                Log.w(TAG, "Aggiornamento non riuscito", e)
                _state.value = State.Failed("Il download si è interrotto. Controlla la connessione e riprova.", release)
            }
        }
    }

    /** Tornando dalle impostazioni di Android: se ora Stilo può installare app, si riprende da dove si era. */
    fun onResume() {
        val s = _state.value
        if (s is State.NeedsPermission && context.packageManager.canRequestPackageInstalls()) install(s.release, s.file)
        else checkDaily()
    }

    fun hideBanner(version: String) {
        _later.value = version
    }

    fun dismissFailure() {
        if (_state.value is State.Failed) _state.value = State.Idle
    }

    fun confirmShown() {
        _confirm.value = null
    }

    private fun install(release: Releases.Release, file: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = State.NeedsPermission(release, file)
            return
        }
        _state.value = State.Installing(release)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { commit(file) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Installazione non avviata", e)
                _state.value = State.Failed("Android non ha accettato l'aggiornamento. Riprova tra poco.", release)
            }
        }
    }

    internal fun onInstallStatus(status: Int, message: String?, confirm: Intent?) {
        val release = (_state.value as? State.Installing)?.release
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> _confirm.value = confirm
            // Di solito non arriva: Android chiude Stilo per sostituirla con la versione nuova.
            PackageInstaller.STATUS_SUCCESS -> _state.value = State.UpToDate
            else -> {
                Log.w(TAG, "Installazione non riuscita: $status $message")
                _state.value = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> release?.let { State.Available(it) } ?: State.Idle
                    PackageInstaller.STATUS_FAILURE_STORAGE -> State.Failed("Non c'è abbastanza spazio libero per l'aggiornamento.", release)
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> State.Failed(SIGNED_ELSEWHERE, null)
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> State.Failed("Android ha bloccato l'installazione.", release)
                    else -> State.Failed("L'installazione non è riuscita.", release)
                }
            }
        }
    }

    private fun latest(): Releases.Release? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Stilo-Android")
            .build()
        http.newCall(request).execute().use { r ->
            if (r.code == 404) return null // nessuna release pubblicata
            if (!r.isSuccessful) throw IOException("GitHub ha risposto ${r.code}")
            return Releases.parse(r.body?.string().orEmpty())
        }
    }

    private fun download(release: Releases.Release): File {
        val dir = File(context.cacheDir, "update").apply {
            deleteRecursively()
            mkdirs()
        }
        val file = File(dir, "Stilo-${release.version.filter { it.isLetterOrDigit() || it == '.' }}.apk")
        _state.value = State.Downloading(release, 0f)
        val request = Request.Builder().url(release.apkUrl).header("User-Agent", "Stilo-Android").build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Download: ${r.code}")
            val body = r.body ?: throw IOException("Download vuoto")
            val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize
            var done = 0L
            var shown = -1
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            _state.value = State.Downloading(release, percent / 100f)
                        }
                    }
                }
            }
            if (release.apkSize > 0 && done != release.apkSize) throw IOException("Download incompleto")
        }
        return file
    }

    /** Solo un APK di Stilo, più nuovo e firmato con la stessa chiave di quello installato. */
    private fun verify(file: File) {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw Problem("Il file scaricato non è un'app valida.", retry = true)
        if (archive.packageName != context.packageName) throw Problem("Il file scaricato non è Stilo.")
        val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (archive.longVersionCode <= installed.longVersionCode) throw Problem("", upToDate = true)
        // Se Android non dà la firma dell'APK decide l'installatore, che la controlla comunque.
        val theirs = archive.signingInfo ?: return
        val ours = installed.signingInfo ?: return
        val same = if (ours.hasMultipleSigners() || theirs.hasMultipleSigners()) {
            theirs.apkContentsSigners.toSet() == ours.apkContentsSigners.toSet()
        } else {
            // La chiave attuale può essere ruotata: basta che la nuova la riconosca nella sua storia.
            ours.signingCertificateHistory.lastOrNull()?.let { it in theirs.signingCertificateHistory } ?: true
        }
        if (!same) throw Problem(SIGNED_ELSEWHERE)
    }

    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            // Dopo il primo aggiornamento fatto da Stilo, i successivi possono non chiedere conferma.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("stilo.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    private class Problem(message: String, val retry: Boolean = false, val upToDate: Boolean = false) : Exception(message)

    companion object {
        private const val TAG = "Stilo"
        private const val LAST_CHECK = "ultimo-controllo"
        private const val DAY = 20L * 60 * 60 * 1000
        private const val SIGNED_ELSEWHERE =
            "Questa versione è firmata con una chiave diversa da quella installata, quindi non può aggiornarla. " +
                "Per passarci fai un backup, disinstalla Stilo e installa l'APK dalla pagina della release."
    }
}

/** Riceve da Android l'esito dell'installazione avviata da [Updater]. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? StiloApp ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        app.updater.onInstallStatus(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), confirm)
    }
}
