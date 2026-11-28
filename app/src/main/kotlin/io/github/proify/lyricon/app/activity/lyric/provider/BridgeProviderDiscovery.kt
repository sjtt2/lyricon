package io.github.proify.lyricon.app.activity.lyric.provider

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

internal data class InstalledBridgeProvider(
    val packageName: String,
    val label: String,
    val version: String,
    val icon: Drawable,
)

internal data class BridgeProviderScan(
    val providers: List<InstalledBridgeProvider>,
    val permissionLimited: Boolean,
    val readFailed: Boolean,
) {
    val showEmpty: Boolean get() = providers.isEmpty() && !permissionLimited && !readFailed
}

internal object BridgeProviderDiscovery {
    // live-providers@120dc47: release/v5-provider-matrix.json → providers[].applicationId.
    // Bridge uses directed queries too. REQUEST_PROVIDER_SCOPE excludes Universal; the module
    // status endpoint is signer-restricted. Neither is a public lyrics discovery contract.
    // Keep these exact IDs in sync with <queries>; do not match labels, prefixes or host packages.
    private val packages = listOf(
        "apple", "cone", "kugou", "kuwo", "lx", "netease", "poweramp", "qishui", "qq",
        "readify", "salt", "spotify", "universal",
    ).map { "io.github.andrealtb.coloroslyrics.provider.$it" }

    fun read(context: Context): BridgeProviderScan {
        val pm = context.packageManager
        return scan(context::needsProviderPermission) { packageName ->
            @Suppress("DEPRECATION") // Zero flags on all supported Android versions; installed packages only.
            val info = pm.getPackageInfo(packageName, 0)
            val app = checkNotNull(info.applicationInfo)
            InstalledBridgeProvider(
                packageName = packageName,
                label = app.loadLabel(pm).toString().ifBlank { packageName },
                version = info.versionName?.takeIf { it.isNotBlank() } ?: info.longVersionCode.toString(),
                icon = pm.getApplicationIcon(app),
            )
        }
    }

    internal fun scan(
        needsPermission: () -> Boolean,
        readPackage: (String) -> InstalledBridgeProvider,
    ): BridgeProviderScan {
        val providers = mutableListOf<InstalledBridgeProvider>()
        var missing = false
        var denied = false
        var failed = false
        for (packageName in packages) {
            try {
                providers += readPackage(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                missing = true // Also returned for packages hidden by the OS.
            } catch (_: SecurityException) {
                denied = true
            } catch (_: RuntimeException) {
                failed = true // Keep the other packages even if one APK's resources cannot be read.
            }
        }
        // Some ROMs silently hide packages. Never gate a successful targeted lookup on the
        // broader app-list permission, and never request it from this read-only page.
        if (missing && !denied) {
            try {
                denied = needsPermission()
            } catch (_: SecurityException) {
                denied = true
            } catch (_: RuntimeException) {
                failed = true
            }
        }
        return BridgeProviderScan(
            providers.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName })),
            permissionLimited = denied,
            readFailed = failed,
        )
    }
}
