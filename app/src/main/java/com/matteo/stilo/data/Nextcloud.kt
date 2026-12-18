package com.matteo.stilo.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.matteo.stilo.StiloApp
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyStore
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import com.matteo.stilo.R
import com.matteo.stilo.str
import com.matteo.stilo.plural

/**
 * Backup su un server Nextcloud scelto dall'utente: ognuno collega il proprio. L'accesso passa dal
 * login di Nextcloud nel browser, che dà a Stilo una password per app revocabile; in alternativa si
 * incolla una password per app creata a mano. Sul dispositivo la password è cifrata con una chiave
 * dell'Android Keystore.
 */
class Nextcloud(private val context: Context, private val repo: Repository, private val scope: CoroutineScope) {

    data class Account(val server: String, val login: String, val user: String, val name: String) {
        val host: String get() = server.removePrefix("https://")
    }

    data class Status(
        val account: Account? = null,
        val auto: Boolean = true,
        val lastBackup: Long = 0L,
        /** Ultimo problema, da mostrare finché un'operazione non riesce. */
        val error: String? = null,
        /** Esito dell'ultima operazione chiesta dall'utente. */
        val notice: String? = null,
        /** Operazione in corso, già scritta per l'utente. */
        val busy: String? = null,
        /** Pagina di accesso aperta nel browser, mentre si aspetta che l'utente confermi. */
        val loginUrl: String? = null,
    )

    enum class Outcome { DONE, SKIPPED, FAILED, DENIED }

    private class HttpError(val code: Int) : IOException("HTTP $code")
    private class NotNextcloud : IOException("Risposta inattesa")
    private class Friendly(message: String) : IOException(message)

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(read())
    val status: StateFlow<Status> = _status

    /** Ultimo indirizzo scritto, così dopo uno scollegamento non va riscritto. */
    val lastServer: String get() = prefs.getString(K_TYPED, "").orEmpty()

    private val lock = Mutex()
    private var pending: Job? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.MINUTES)
        .writeTimeout(2, TimeUnit.MINUTES)
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", AGENT).build()) }
        .build()

    private fun read(): Status {
        val server = prefs.getString(K_SERVER, null)
        val login = prefs.getString(K_LOGIN, null)
        val user = prefs.getString(K_USER, null)
        val account = if (server != null && login != null && user != null && prefs.contains(K_PASSWORD)) {
            Account(server, login, user, prefs.getString(K_NAME, null) ?: login)
        } else null
        return Status(account, prefs.getBoolean(K_AUTO, true), prefs.getLong(K_LAST_BACKUP, 0L), prefs.getString(K_ERROR, null))
    }

    private fun fail(message: String) {
        prefs.edit().putString(K_ERROR, message).apply()
        _status.update { it.copy(error = message, notice = null, busy = null) }
    }

    // ---- Collegamento ----

    /** Apre nel browser il login di Nextcloud e aspetta che l'utente conceda l'accesso. */
    fun connect(input: String) {
        val server = WebDav.normalizeServer(input) ?: return fail(BAD_ADDRESS)
        prefs.edit().putString(K_TYPED, input.trim()).apply()
        pending?.cancel()
        pending = scope.launch {
            try {
                _status.update { it.copy(busy = str(R.string.nc_contacting), error = null, notice = null) }
                val start = withContext(Dispatchers.IO) {
                    call(Request.Builder().url("$server/index.php/login/v2").post(FormBody.Builder().build()).build(), ::json)
                }
                val page = start.string("login") ?: throw NotNextcloud()
                val poll = start["poll"] as? JsonObject ?: throw NotNextcloud()
                val token = poll.string("token") ?: throw NotNextcloud()
                val endpoint = poll.string("endpoint")?.takeIf { it.startsWith("https://") } ?: "$server/index.php/login/v2/poll"
                _status.update { it.copy(busy = null, loginUrl = page) }
                openBrowser(page)
                val deadline = System.currentTimeMillis() + LOGIN_MINUTES * 60_000L
                while (System.currentTimeMillis() < deadline) {
                    delay(2_000)
                    val done = try {
                        withContext(Dispatchers.IO) { poll(endpoint, token) }
                    } catch (e: HttpError) {
                        throw e
                    } catch (_: IOException) {
                        null // rete assente per un momento (per esempio mentre si è nel browser): si riprova
                    } ?: continue
                    val password = done.string("appPassword") ?: throw NotNextcloud()
                    val login = done.string("loginName") ?: throw NotNextcloud()
                    val real = done.string("server")?.let(WebDav::normalizeServer) ?: server
                    _status.update { it.copy(loginUrl = null, busy = str(R.string.nc_linking)) }
                    finish(real, login, password, fromBrowser = true)
                    return@launch
                }
                _status.update { it.copy(loginUrl = null) }
                fail(str(R.string.nc_timeout))
            } catch (e: CancellationException) {
                _status.update { it.copy(loginUrl = null, busy = null) }
                throw e
            } catch (e: Exception) {
                _status.update { it.copy(loginUrl = null) }
                fail(describe(e))
            }
        }
    }

    /** Collegamento con una password per app creata a mano in Nextcloud. */
    fun connectWithPassword(input: String, login: String, password: String) {
        val server = WebDav.normalizeServer(input) ?: return fail(BAD_ADDRESS)
        prefs.edit().putString(K_TYPED, input.trim()).apply()
        pending?.cancel()
        pending = scope.launch {
            try {
                _status.update { it.copy(busy = str(R.string.nc_checking), error = null, notice = null) }
                finish(server, login.trim(), password.trim(), fromBrowser = false)
            } catch (e: CancellationException) {
                _status.update { it.copy(busy = null) }
                throw e
            } catch (e: Exception) {
                fail(if (e is HttpError && e.code == 401) str(R.string.nc_bad_login) else describe(e))
            }
        }
    }

    fun cancelLogin() {
        pending?.cancel()
    }

    fun reopenBrowser() {
        val page = _status.value.loginUrl ?: return
        try {
            openBrowser(page)
        } catch (e: IOException) {
            fail(describe(e))
        }
    }

    private fun openBrowser(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            throw Friendly(str(R.string.nc_no_browser))
        }
    }

    private fun poll(endpoint: String, token: String): JsonObject? {
        val request = Request.Builder().url(endpoint).post(FormBody.Builder().add("token", token).build()).build()
        http.newCall(request).execute().use { r ->
            if (r.code == 404) return null // l'utente non ha ancora confermato
            if (!r.isSuccessful) throw HttpError(r.code)
            return json(r)
        }
    }

    private suspend fun finish(server: String, login: String, password: String, fromBrowser: Boolean) {
        val (user, name) = withContext(Dispatchers.IO) { whoAmI(server, login, password) }
        val sealed = withContext(Dispatchers.IO) { Vault.seal(password) }
        prefs.edit()
            .putString(K_SERVER, server).putString(K_LOGIN, login).putString(K_USER, user).putString(K_NAME, name)
            .putString(K_PASSWORD, sealed).putBoolean(K_FROM_BROWSER, fromBrowser)
            .remove(K_ERROR).remove(K_LAST_BACKUP)
            .apply()
        _status.update { Status(Account(server, login, user, name), it.auto) }
        schedule()
        backupNow()
    }

    /** L'id dell'utente serve per il percorso WebDAV: può essere diverso dal nome usato per entrare. */
    private fun whoAmI(server: String, login: String, password: String): Pair<String, String> {
        val request = Request.Builder().url("$server/ocs/v2.php/cloud/user?format=json")
            .header("OCS-APIRequest", "true")
            .header("Authorization", Credentials.basic(login, password, Charsets.UTF_8))
            .build()
        val data = call(request, ::json)["ocs"]?.let { it as? JsonObject }?.get("data") as? JsonObject ?: throw NotNextcloud()
        val id = data.string("id") ?: throw NotNextcloud()
        return id to (data.string("display-name") ?: data.string("displayname") ?: id)
    }

    /** Toglie l'account da Stilo; se l'accesso l'aveva creato Stilo, lo revoca anche sul server. */
    fun disconnect() {
        pending?.cancel()
        val account = _status.value.account
        val sealed = prefs.getString(K_PASSWORD, null)
        val revoke = prefs.getBoolean(K_FROM_BROWSER, false)
        prefs.edit().remove(K_SERVER).remove(K_LOGIN).remove(K_USER).remove(K_NAME).remove(K_PASSWORD)
            .remove(K_FROM_BROWSER).remove(K_ERROR).remove(K_LAST_BACKUP).apply()
        _status.update { Status(auto = it.auto) }
        schedule()
        if (account != null && sealed != null && revoke) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val password = Vault.open(sealed) ?: return@runCatching
                    val request = Request.Builder().url("${account.server}/ocs/v2.php/core/apppassword")
                        .header("OCS-APIRequest", "true")
                        .header("Authorization", Credentials.basic(account.login, password, Charsets.UTF_8))
                        .delete().build()
                    http.newCall(request).execute().close()
                }
            }
        }
    }

    // ---- Backup automatico ----

    fun setAuto(on: Boolean) {
        prefs.edit().putBoolean(K_AUTO, on).apply()
        _status.update { it.copy(auto = on) }
        schedule()
    }

    /** Un backup al giorno, con il Wi-Fi e la batteria non scarica. */
    fun schedule() {
        val work = WorkManager.getInstance(context)
        val s = _status.value
        if (s.account == null || !s.auto) {
            work.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    // ---- Backup e ripristino ----

    fun backupNow() {
        scope.launch {
            if (backup(onlyIfChanged = false) == Outcome.DONE) _status.update { it.copy(notice = str(R.string.nc_saved)) }
        }
    }

    private fun credentials(): Pair<Account, String>? {
        val account = _status.value.account ?: return null
        val password = prefs.getString(K_PASSWORD, null)?.let(Vault::open) ?: return null
        return account to password
    }

    suspend fun backup(onlyIfChanged: Boolean): Outcome = lock.withLock {
        if (_status.value.account == null) return Outcome.DENIED
        val (account, password) = withContext(Dispatchers.IO) { credentials() } ?: run {
            fail(LOST)
            return Outcome.DENIED
        }
        val started = System.currentTimeMillis()
        if (onlyIfChanged && repo.lastChange() <= _status.value.lastBackup) return Outcome.SKIPPED
        val tmp = File(context.cacheDir, "nextcloud-backup.zip")
        try {
            _status.update { it.copy(busy = str(R.string.nc_preparing), error = null, notice = null) }
            try {
                repo.backup(tmp.outputStream())
            } catch (e: IOException) {
                throw Friendly(str(R.string.nc_no_space_local))
            }
            withContext(Dispatchers.IO) {
                val folder = WebDav.folder(account.server, account.user)
                makeFolder(folder, account, password)
                val name = WebDav.backupName(LocalDateTime.now())
                val body = Progress(tmp) { p -> _status.update { it.copy(busy = str(R.string.nc_uploading, p)) } }
                call(dav(folder.newBuilder().addPathSegment(name).build(), account, password).put(body).build()) { }
                prune(folder, account, password)
            }
            prefs.edit().putLong(K_LAST_BACKUP, started).remove(K_ERROR).apply()
            _status.update { it.copy(lastBackup = started, busy = null, error = null) }
            Outcome.DONE
        } catch (e: CancellationException) {
            _status.update { it.copy(busy = null) }
            throw e
        } catch (e: Exception) {
            fail(describe(e))
            if (e is HttpError && e.code == 401) Outcome.DENIED else Outcome.FAILED
        } finally {
            tmp.delete()
        }
    }

    /** I backup nella cartella, dal più recente. */
    suspend fun backups(): List<WebDav.Entry> = withContext(Dispatchers.IO) {
        val (account, password) = credentials() ?: throw Friendly(LOST)
        list(WebDav.folder(account.server, account.user), account, password)
            .filter { it.name.endsWith(".zip", ignoreCase = true) }
            .sortedWith(compareByDescending<WebDav.Entry> { it.modified }.thenByDescending { it.name })
    }

    /** Scarica [entry] e aggiunge i suoi quaderni a quelli presenti (a parità, vince il più recente). */
    fun restore(entry: WebDav.Entry) {
        scope.launch {
            lock.withLock {
                val tmp = File(context.cacheDir, "nextcloud-restore.zip")
                try {
                    _status.update { it.copy(busy = str(R.string.nc_downloading), error = null, notice = null) }
                    val (account, password) = withContext(Dispatchers.IO) { credentials() } ?: throw Friendly(LOST)
                    withContext(Dispatchers.IO) {
                        val url = WebDav.folder(account.server, account.user).newBuilder().addPathSegment(entry.name).build()
                        call(dav(url, account, password).get().build()) { r ->
                            val body = r.body ?: throw NotNextcloud()
                            tmp.outputStream().use { body.byteStream().copyTo(it) }
                        }
                    }
                    _status.update { it.copy(busy = str(R.string.nc_restoring)) }
                    val n = try {
                        repo.restore { tmp.inputStream() }
                    } catch (e: IOException) {
                        throw Friendly(str(R.string.nc_not_backup))
                    }
                    val notice = when (n) {
                        0 -> str(R.string.restore_nothing)
                        else -> plural(R.plurals.restored, n, n)
                    }
                    _status.update { it.copy(busy = null, notice = notice) }
                } catch (e: CancellationException) {
                    _status.update { it.copy(busy = null) }
                    throw e
                } catch (e: Exception) {
                    fail(describe(e))
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    // ---- WebDAV ----

    private fun dav(url: HttpUrl, account: Account, password: String) =
        Request.Builder().url(url).header("Authorization", Credentials.basic(account.login, password, Charsets.UTF_8))

    private fun makeFolder(folder: HttpUrl, account: Account, password: String) {
        http.newCall(dav(folder, account, password).method("MKCOL", null).build()).execute().use { r ->
            // 405: la cartella c'è già.
            if (!r.isSuccessful && r.code != 405) throw HttpError(r.code)
        }
    }

    private fun list(folder: HttpUrl, account: Account, password: String): List<WebDav.Entry> {
        val body = WebDav.PROPFIND.toRequestBody("application/xml; charset=utf-8".toMediaType())
        val request = dav(folder, account, password).header("Depth", "1").method("PROPFIND", body).build()
        http.newCall(request).execute().use { r ->
            if (r.code == 404) return emptyList()
            if (!r.isSuccessful) throw HttpError(r.code)
            return runCatching { WebDav.parseListing(r.body?.string().orEmpty()) }.getOrElse { throw NotNextcloud() }
        }
    }

    /** Tiene gli ultimi [KEEP] backup fatti da Stilo; gli altri file della cartella non si toccano. */
    private fun prune(folder: HttpUrl, account: Account, password: String) {
        val old = runCatching { WebDav.toPrune(list(folder, account, password).map { it.name }, KEEP) }.getOrDefault(emptyList())
        for (name in old) {
            runCatching {
                http.newCall(dav(folder.newBuilder().addPathSegment(name).build(), account, password).delete().build()).execute().close()
            }
        }
    }

    private inline fun <T> call(request: Request, read: (Response) -> T): T =
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            read(r)
        }

    private fun json(r: Response): JsonObject =
        runCatching { Json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject }.getOrElse { throw NotNextcloud() }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** Il problema spiegato all'utente. */
    fun describe(e: Throwable): String = when (e) {
        is Friendly -> e.message.orEmpty()
        is HttpError -> when (e.code) {
            401 -> str(R.string.nc_revoked)
            403 -> str(R.string.nc_forbidden, FOLDER_LABEL)
            404 -> str(R.string.nc_not_nextcloud)
            413 -> str(R.string.nc_too_large)
            423 -> str(R.string.nc_locked, FOLDER_LABEL)
            507 -> str(R.string.nc_full)
            in 500..599 -> str(R.string.nc_server_error, e.code)
            else -> str(R.string.nc_http_error, e.code)
        }
        is NotNextcloud -> str(R.string.nc_not_nextcloud)
        is UnknownHostException -> str(R.string.nc_host_not_found)
        is SSLException -> str(R.string.nc_bad_certificate)
        is SocketTimeoutException -> str(R.string.nc_no_answer)
        is ConnectException -> str(R.string.nc_unreachable)
        is IOException -> str(R.string.nc_interrupted)
        else -> str(R.string.nc_generic)
    }

    /** Corpo del caricamento che dice quanto manca. */
    private class Progress(private val file: File, private val report: (Int) -> Unit) : RequestBody() {
        override fun contentType() = "application/zip".toMediaType()
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            val total = contentLength().coerceAtLeast(1L)
            var sent = 0L
            var shown = -1
            file.source().use { src ->
                while (true) {
                    val n = src.read(sink.buffer, 256 * 1024L)
                    if (n == -1L) break
                    sink.flush()
                    sent += n
                    val p = (sent * 100 / total).toInt()
                    if (p != shown) {
                        shown = p
                        report(p)
                    }
                }
            }
        }
    }

    /** Cifra la password con una chiave che non esce mai dal dispositivo. */
    private object Vault {
        private const val ALIAS = "stilo-nextcloud"
        private const val MODE = "AES/GCM/NoPadding"

        private fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }

        fun seal(text: String): String {
            val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
            return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
        }

        fun open(sealed: String): String? = runCatching {
            val bytes = Base64.decode(sealed, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        }.getOrNull()
    }

    companion object {
        /** Backup di Stilo che restano sul server. */
        const val KEEP = 10
        private const val FOLDER_LABEL = WebDav.FOLDER
        private const val LOGIN_MINUTES = 20
        private const val AGENT = "Stilo (Android)"
        private const val WORK = "nextcloud-backup"
        private const val PREFS = "nextcloud"
        private const val K_SERVER = "server"
        private const val K_LOGIN = "login"
        private const val K_USER = "user"
        private const val K_NAME = "name"
        private const val K_PASSWORD = "password"
        private const val K_FROM_BROWSER = "fromBrowser"
        private const val K_AUTO = "auto"
        private const val K_LAST_BACKUP = "lastBackup"
        private const val K_ERROR = "error"
        private const val K_TYPED = "typed"
        private val BAD_ADDRESS get() = str(R.string.nc_bad_address)
        private val LOST get() = str(R.string.nc_lost)
    }
}

/** Lavoro periodico di WorkManager: fa il backup solo se dall'ultimo è cambiato qualcosa. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when ((applicationContext as StiloApp).cloud.backup(onlyIfChanged = true)) {
        Nextcloud.Outcome.FAILED -> if (runAttemptCount < 3) Result.retry() else Result.failure()
        Nextcloud.Outcome.DENIED -> Result.failure()
        else -> Result.success()
    }
}
