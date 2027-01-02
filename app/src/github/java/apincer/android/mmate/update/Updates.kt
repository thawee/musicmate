package apincer.android.mmate.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.StringRes
import apincer.android.mmate.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val RELEASES = "https://github.com/thawee/musicmate/releases"

private const val MAX_APK_BYTES = 300L * 1024 * 1024
private const val CHECK_EVERY_MS = 24 * 3_600_000L

/** One published version, as the release workflow describes it in `musicmate-update.txt`. */
data class Release(val versionCode: Long, val tag: String, val size: Long, val sha256: String) {
    val name: String get() = tag.removePrefix("v")
}

/** `name=value` lines. Null when anything the updater relies on is missing or malformed. */
fun parseRelease(text: String): Release? {
    val values = text.lines().associate { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }
    return Release(
        versionCode = values["versionCode"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null,
        // The tag goes into the download address, so nothing that could change the path is accepted
        tag = values["tag"]?.takeIf { it.matches(Regex("v[0-9A-Za-z][0-9A-Za-z.-]*")) } ?: return null,
        size = values["size"]?.toLongOrNull()?.takeIf { it in 1..MAX_APK_BYTES } ?: return null,
        sha256 = values["sha256"]?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return null,
    )
}

/** Once a day. A last check in the future means the clock was wrong, and counts as old. */
fun updateCheckDue(lastMs: Long, nowMs: Long): Boolean = abs(nowMs - lastMs) >= CHECK_EVERY_MS

sealed interface UpdateState {
    data object Unchecked : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val percent: Int) : UpdateState
    /** Downloaded and checked. */
    data class Ready(val release: Release) : UpdateState
    /** Handed to Android, which asks the user to confirm. */
    data class Installing(val release: Release) : UpdateState
    /** [release] is the version to try again, null when the check itself failed. */
    data class Failed(@param:StringRes val message: Int, val detail: String?, val release: Release?) : UpdateState
}

private class UpdateProblem(@param:StringRes val text: Int, val detail: String? = null) : IOException("update problem $detail")

/**
 * Finds, downloads and installs a newer MusicMate from its GitHub releases. The app only looks by
 * itself; a download or an install starts from a tap, and Android asks before it replaces the app.
 */
object Updates {
    private const val TAG = "Updates"
    private const val CHECKED_AT = "checked_at"
    private const val FOUND = "found"
    private const val DAILY = "daily_check"
    private const val TIMEOUT_MS = 20_000
    private const val MAX_INFO_BYTES = 16 * 1024

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Unchecked)
    val state: StateFlow<UpdateState> = _state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    @Volatile private var sessionId = PackageInstaller.SessionInfo.INVALID_ID
    private var loaded = false

    fun isDailyCheckOn(context: Context) = prefs(context).getBoolean(DAILY, true)
    fun setDailyCheck(context: Context, on: Boolean) = prefs(context).edit().putBoolean(DAILY, on).apply()

    /** The app came to the front: offer a version found earlier, and look for a newer one once a day. */
    fun onAppVisible(context: Context) {
        val app = context.applicationContext
        if (!loaded) {
            loaded = true
            val found = prefs(app).getString(FOUND, null)?.let(::parseRelease)?.takeIf { it.versionCode > installedCode(app) }
            if (found != null) {
                _state.value = UpdateState.Available(found)
                scope.launch(Dispatchers.IO) {
                    if (matches(apk(app), found) && _state.value == UpdateState.Available(found)) {
                        _state.value = UpdateState.Ready(found)
                    }
                }
            } else scope.launch(Dispatchers.IO) { folder(app).deleteRecursively() }
        }
        val idle = when (_state.value) {
            UpdateState.Unchecked, UpdateState.Current, is UpdateState.Available, is UpdateState.Failed -> true
            else -> false
        }
        if (!idle || job?.isActive == true || !isDailyCheckOn(app)) return
        if (!updateCheckDue(prefs(app).getLong(CHECKED_AT, 0), System.currentTimeMillis())) return
        job = scope.launch {
            try {
                _state.value = find(app)
            } catch (e: IOException) {
                Log.i(TAG, "Daily check failed, will try again: $e")
            }
        }
    }

    fun check(context: Context) = start(null) {
        _state.value = UpdateState.Checking
        _state.value = find(context.applicationContext)
    }

    fun download(context: Context, release: Release) = start(release) {
        _state.value = UpdateState.Downloading(release, 0)
        val app = context.applicationContext
        withContext(Dispatchers.IO) {
            if (!matches(apk(app), release)) fetchApk(app, release)
            try {
                verify(app, release)
            } catch (e: UpdateProblem) {
                folder(app).deleteRecursively()
                throw e
            }
        }
        _state.value = UpdateState.Ready(release)
    }

    fun cancelDownload(context: Context) {
        val current = _state.value as? UpdateState.Downloading ?: return
        job?.cancel()
        job = null
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) { folder(app).deleteRecursively() }
        _state.value = UpdateState.Available(current.release)
    }

    fun install(context: Context, release: Release) = start(release) {
        _state.value = UpdateState.Installing(release)
        withContext(Dispatchers.IO) { commit(context.applicationContext, release) }
    }

    private fun start(release: Release?, work: suspend () -> Unit) {
        // A tap wins over a quiet daily check, which only reads the release details
        if (job?.isActive == true) {
            if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
            job?.cancel()
        }
        job = scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update step failed", e)
                _state.value = when (e) {
                    is UpdateProblem -> UpdateState.Failed(e.text, e.detail, release)
                    is UnknownHostException, is SocketException, is SocketTimeoutException ->
                        UpdateState.Failed(R.string.update_error_offline, null, release)
                    is SSLException -> UpdateState.Failed(R.string.update_error_secure_connection, null, release)
                    else -> UpdateState.Failed(R.string.update_error_other, e.message ?: e.javaClass.simpleName, release)
                }
            }
        }
    }

    private suspend fun find(context: Context): UpdateState = withContext(Dispatchers.IO) {
        val connection = open("$RELEASES/latest/download/musicmate-update.txt")
        val text = try {
            connection.inputStream.use { String(it.readUpTo(MAX_INFO_BYTES)) }
        } finally {
            connection.disconnect()
        }
        val release = parseRelease(text) ?: throw UpdateProblem(R.string.update_error_release_details)
        prefs(context).edit().putLong(CHECKED_AT, System.currentTimeMillis()).putString(FOUND, text).apply()
        if (release.versionCode > installedCode(context)) UpdateState.Available(release) else UpdateState.Current
    }

    private suspend fun fetchApk(context: Context, release: Release) {
        folder(context).run { deleteRecursively(); mkdirs() }
        val part = File(folder(context), "download.part")
        val connection = open("$RELEASES/download/${release.tag}/MusicMate-${release.tag}.apk")
        try {
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                        if (done > release.size) throw UpdateProblem(R.string.update_error_damaged)
                        output.write(buffer, 0, n)
                        val percent = (done * 100 / release.size).toInt()
                        if ((_state.value as? UpdateState.Downloading)?.percent != percent) {
                            _state.value = UpdateState.Downloading(release, percent)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (!matches(part, release) || !part.renameTo(apk(context))) {
            part.delete()
            throw UpdateProblem(R.string.update_error_damaged)
        }
    }

    private fun matches(file: File, release: Release): Boolean {
        if (file.length() != release.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == release.sha256
    }

    /** Android refuses a wrong file too; this says why before the user is asked to confirm. */
    private fun verify(context: Context, release: Release) {
        val pm = context.packageManager
        val new = pm.getPackageArchiveInfo(apk(context).path, PackageManager.GET_SIGNING_CERTIFICATES)
        val own = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (new == null || new.packageName != context.packageName || new.longVersionCode != release.versionCode) {
            throw UpdateProblem(R.string.update_error_damaged)
        }
        val newSigners = new.signingInfo?.apkContentsSigners?.toSet()
        if (newSigners.isNullOrEmpty() || newSigners != own.signingInfo?.apkContentsSigners?.toSet()) {
            throw UpdateProblem(R.string.update_error_other_signer)
        }
    }

    private fun commit(context: Context, release: Release) {
        val installer = context.packageManager.packageInstaller
        // An earlier unanswered confirmation keeps its own copy of the app until it is abandoned
        sessionId = PackageInstaller.SessionInfo.INVALID_ID
        for (old in installer.mySessions) runCatching { installer.abandonSession(old.sessionId) }
        val file = apk(context)
        if (!matches(file, release)) throw UpdateProblem(R.string.update_error_damaged)
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
        }
        val id = installer.createSession(params)
        // Set before the commit, so its first status is never taken for an older session's
        sessionId = id
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // Mutable because Android adds the status to it, and explicit because a mutable one must be
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateInstallReceiver::class.java), flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    internal fun onInstallStatus(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(TAG, "Install status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, PackageInstaller.SessionInfo.INVALID_ID) != sessionId) return
        val release = (_state.value as? UpdateState.Installing)?.release ?: return
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> Unit // Android has already stopped this version
            PackageInstaller.STATUS_PENDING_USER_ACTION -> runCatching {
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                // CLEAR_TASK: a leftover "Install unknown apps" page would otherwise open instead of the confirmation
                context.startActivity(confirm!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }.onFailure {
                Log.w(TAG, "Cannot open Android's install screen", it)
                _state.value = UpdateState.Failed(R.string.update_error_not_installed, null, release)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = UpdateState.Ready(release)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> _state.value = UpdateState.Failed(R.string.update_error_other_signer, null, release)
            PackageInstaller.STATUS_FAILURE_STORAGE -> _state.value = UpdateState.Failed(R.string.update_error_storage, null, release)
            else -> _state.value = UpdateState.Failed(R.string.update_error_not_installed, null, release)
        }
    }

    private fun open(address: String): HttpURLConnection {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        c.useCaches = false
        val code = c.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            c.disconnect()
            throw UpdateProblem(R.string.update_error_github_answer, code.toString())
        }
        return c
    }

    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > limit) throw UpdateProblem(R.string.update_error_release_details)
        }
    }

    private fun installedCode(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    private fun folder(context: Context) = File(context.cacheDir, "update")
    private fun apk(context: Context) = File(folder(context), "MusicMate.apk")
    private fun prefs(context: Context) = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
}

/** Android's verdict on an install that [Updates] started. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updates.onInstallStatus(context.applicationContext, intent)
}
