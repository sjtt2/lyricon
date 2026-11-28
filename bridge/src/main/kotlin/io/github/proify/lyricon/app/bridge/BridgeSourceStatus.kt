package io.github.proify.lyricon.app.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.core.content.ContextCompat
import io.github.proify.lyricon.common.PackageNames
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** A read-only snapshot; never send lyrics, titles, or playback history across this channel. */
sealed class BridgeSourceStatus(private val code: Int) {
    data object Unavailable : BridgeSourceStatus(0)
    data object RestartRequired : BridgeSourceStatus(1)
    data object CoreDisabled : BridgeSourceStatus(2)
    data object Waiting : BridgeSourceStatus(3)
    data class InUse(val playerPackage: String, val hasWords: Boolean, val hasTranslation: Boolean) :
        BridgeSourceStatus(4)

    companion object {
        private const val ACTION = "${PackageNames.APPLICATION}.action.READ_BRIDGE_SOURCE"
        private const val PERMISSION = "${PackageNames.APPLICATION}.permission.READ_BRIDGE_SOURCE"
        private const val WORDS = "words"
        private const val TRANSLATION = "translation"

        /** The generic IPC router is exported; only the signed Lyricon app may query player identity. */
        fun register(context: Context, snapshot: () -> BridgeSourceStatus) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action != ACTION || !isOrderedBroadcast) return
                    val status = snapshot()
                    val active = status as? InUse
                    setResult(status.code, active?.playerPackage, active?.let {
                        Bundle().apply {
                            putBoolean(WORDS, it.hasWords)
                            putBoolean(TRANSLATION, it.hasTranslation)
                        }
                    })
                }
            }
            ContextCompat.registerReceiver(context.applicationContext, receiver, IntentFilter(ACTION),
                PERMISSION, null, ContextCompat.RECEIVER_EXPORTED)
        }

        suspend fun query(context: Context): BridgeSourceStatus {
            val reply = CompletableDeferred<BridgeSourceStatus>()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val player = resultData
                    reply.complete(when (resultCode) {
                        1 -> RestartRequired
                        2 -> CoreDisabled
                        3 -> Waiting
                        4 if !player.isNullOrBlank() -> {
                            val flags = getResultExtras(false)
                            InUse(player, flags?.getBoolean(WORDS) == true, flags?.getBoolean(TRANSLATION) == true)
                        }
                        else -> Unavailable
                    })
                }
            }
            // With no module receiver Android delivers the initial result to the final receiver.
            val intent = Intent(ACTION).setPackage(PackageNames.SYSTEM_UI).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
            context.sendOrderedBroadcast(intent, null, receiver, null, 0, null, null)
            return withTimeoutOrNull(2_000) { reply.await() } ?: Unavailable
        }
    }
}
