package io.github.proify.lyricon.app.activity.lyric.provider

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import io.github.proify.lyricon.app.R
import io.github.proify.lyricon.app.activity.BaseActivity
import io.github.proify.lyricon.app.compose.AppToolBarListContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

class BridgeProvidersActivity : BaseActivity() {
    private var result by mutableStateOf<BridgeProviderScan?>(null)
    private var refreshJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BridgeProvidersList(result, ::refresh) }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        refreshJob?.cancel()
        result = null
        refreshJob = lifecycleScope.launch {
            result = withContext(Dispatchers.IO) { BridgeProviderDiscovery.read(this@BridgeProvidersActivity) }
        }
    }
}

@Composable
private fun BridgeProvidersList(result: BridgeProviderScan?, onRetry: () -> Unit) {
    AppToolBarListContainer(title = R.string.bridge_providers_title, canBack = true) {
        item("scope") {
            Text(
                text = stringResource(R.string.bridge_providers_scope),
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
            )
        }
        if (result == null) {
            item("loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
            }
            return@AppToolBarListContainer
        }
        if (result.showEmpty || result.permissionLimited || result.readFailed) {
            item("notice") {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (result.showEmpty) Text(stringResource(R.string.bridge_providers_empty))
                        if (result.permissionLimited) Text(stringResource(R.string.bridge_providers_permission))
                        if (result.readFailed) {
                            Text(stringResource(R.string.bridge_providers_read_failed))
                            TextButton(text = stringResource(R.string.bridge_providers_retry), onClick = onRetry)
                        }
                    }
                }
            }
        }
        items(result.providers, key = { it.packageName }) { provider -> BridgeProviderRow(provider) }
    }
}

@Composable
private fun BridgeProviderRow(provider: InstalledBridgeProvider) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(rememberDrawablePainter(provider.icon), contentDescription = null, modifier = Modifier.size(40.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(provider.label, style = MiuixTheme.textStyles.title3)
                val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
                Text(stringResource(R.string.bridge_providers_version, provider.version), color = secondary,
                    style = MiuixTheme.textStyles.body2)
                Text(provider.packageName, color = secondary, style = MiuixTheme.textStyles.body2)
            }
        }
    }
}
