package io.github.proify.lyricon.app.activity.lyric.provider

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.proify.lyricon.app.R
import io.github.proify.lyricon.app.bridge.AppBridge.LyricStylePrefs
import io.github.proify.lyricon.app.bridge.BridgeSourceStatus
import io.github.proify.lyricon.app.compose.IconActions
import io.github.proify.lyricon.app.compose.preference.rememberBooleanPreference
import io.github.proify.lyricon.app.util.LyricPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun bridgeSourceEnabled(): Boolean = rememberBooleanPreference(
    LyricPrefs.basicStylePrefs, LyricStylePrefs.KEY_MEDIA_SESSION_LYRICS, false
).value

@Composable
internal fun BridgeSourceCard(full: Boolean, noQueryPermission: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Read only while the card is on screen. Poll a small snapshot, not the playback-position stream.
    val status by produceState<BridgeSourceStatus?>(null, lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = null
            while (isActive) {
                value = try {
                    BridgeSourceStatus.query(context.applicationContext)
                } catch (_: SecurityException) {
                    BridgeSourceStatus.Unavailable
                }
                delay(3_000)
            }
        }
    }
    val stateLabel = stringResource(when (status) {
        null -> R.string.bridge_source_checking
        BridgeSourceStatus.Unavailable -> R.string.bridge_source_unavailable
        BridgeSourceStatus.RestartRequired -> R.string.bridge_source_restart
        BridgeSourceStatus.CoreDisabled -> R.string.bridge_source_core_disabled
        BridgeSourceStatus.Waiting -> R.string.bridge_source_waiting
        is BridgeSourceStatus.InUse -> R.string.bridge_source_active
    })
    val active = status as? BridgeSourceStatus.InUse
    val summary = if (full && active != null) key(active.playerPackage) {
        val player = stringResource(R.string.bridge_source_player, playerLabel(active.playerPackage))
        val timing = stringResource(if (active.hasWords) R.string.module_tag_syllable else R.string.bridge_source_line_timed)
        val types = if (active.hasTranslation) "$timing · ${stringResource(R.string.module_tag_translation)}" else timing
        "$stateLabel\n$player · $types"
    } else stateLabel

    Column {
        SmallTitle(text = stringResource(R.string.bridge_source_section),
            insideMargin = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 8.dp))
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            ArrowPreference(
                startAction = { IconActions(painterResource(R.drawable.ic_music_note)) },
                title = stringResource(R.string.bridge_source_title),
                summary = summary,
                onClick = { context.startActivity(Intent(context, BridgeProvidersActivity::class.java)) }
            )
        }
        if (noQueryPermission) {
            Text(text = stringResource(R.string.no_query_app_permission),
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun playerLabel(packageName: String): String {
    val pm = LocalContext.current.packageManager
    val label by produceState(packageName, packageName, pm) {
        value = withContext(Dispatchers.IO) {
            try {
                pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                packageName
            } catch (_: SecurityException) {
                packageName
            }
        }
    }
    return label
}
