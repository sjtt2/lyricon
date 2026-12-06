package io.github.proify.lyricon.app.util

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.proify.lyricon.app.bridge.SystemUiRestartProtocol
import io.github.proify.lyricon.common.PackageNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

internal object SystemUiRestarter {
    private const val TAG = "SystemUiRestarter"
    private const val REQUEST_TIMEOUT_MS = 2_000L

    suspend fun restart(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            when (val previousPid = request(context, restart = true)) {
                // A timed-out request may already have been accepted. Never issue another kill then.
                null -> false
                SystemUiRestartProtocol.NO_RECEIVER -> restartWithRoot()
                else -> previousPid > 0 && awaitReplacement(previousPid, queryPid = {
                    request(context, restart = false)
                })
            }
        } else {
            restartWithRoot()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Unable to restart SystemUI", e)
        false
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun request(context: Context, restart: Boolean): Int? = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            val intent = Intent(SystemUiRestartProtocol.action(context.packageName))
                .setPackage(PackageNames.SYSTEM_UI)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(SystemUiRestartProtocol.EXTRA_RESTART, restart)
            val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
            context.sendOrderedBroadcast(
                intent, null, options.toBundle(),
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        continuation.resume(resultCode)
                    }
                },
                null, SystemUiRestartProtocol.NO_RECEIVER, null, null
            )
        }
    }

    internal suspend fun awaitReplacement(
        previousPid: Int,
        wait: suspend () -> Unit = { delay(500) },
        queryPid: suspend () -> Int?,
    ): Boolean = withTimeoutOrNull(10_000L) {
        repeat(16) {
            wait()
            val pid = queryPid()
            if (pid != null && pid > 0 && pid != previousPid) return@withTimeoutOrNull true
        }
        false
    } == true

    private suspend fun restartWithRoot(): Boolean = withContext(Dispatchers.IO) {
        val script = """
            set -- ${'$'}(pidof ${PackageNames.SYSTEM_UI})
            [ "${'$'}#" -eq 1 ] || exit 1
            old=${'$'}1
            kill -9 "${'$'}old" || exit 1
            n=0
            while [ "${'$'}n" -lt 8 ]; do
                sleep 1
                set -- ${'$'}(pidof ${PackageNames.SYSTEM_UI})
                if [ "${'$'}#" -eq 1 ] && [ "${'$'}1" != "${'$'}old" ]; then exit 0; fi
                n=${'$'}((n + 1))
            done
            exit 1
        """.trimIndent()
        val process = ProcessBuilder("su", "-c", script).redirectErrorStream(true).start()
        try {
            process.waitFor(15, TimeUnit.SECONDS) && process.exitValue() == 0
        } finally {
            process.destroyForcibly()
        }
    }
}
