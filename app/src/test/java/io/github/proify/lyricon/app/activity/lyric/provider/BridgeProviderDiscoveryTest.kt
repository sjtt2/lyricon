package io.github.proify.lyricon.app.activity.lyric.provider

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager.NameNotFoundException
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class BridgeProviderDiscoveryTest {
    private val context = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(context.packageManager)
    private val prefix = "io.github.andrealtb.coloroslyrics.provider."
    private val icon = ColorDrawable(Color.BLUE)

    private fun install(id: String, label: String, version: String? = "1.2.3") {
        val info = PackageInfo().apply {
            packageName = id
            versionName = version
            longVersionCode = 42L
            applicationInfo = ApplicationInfo().apply {
                packageName = id
                nonLocalizedLabel = label
            }
        }
        packages.installPackage(info)
        packages.setApplicationIcon(id, icon)
    }

    @Test fun `only released lyrics APKs match even when distractors have the same label`() {
        val label = "Spotify Lyrics Provider"
        listOf(
            "io.github.andrealtb.lockscreenlyrics", "io.github.andrealtb.artwork.am",
            "io.github.andrealtb.artwork.local", "com.spotify.music", "com.readin.app",
            "${prefix}spotify.extra", "${prefix}metrolist", "io.github.andrealtb.coloroslyrics.scopeprobe",
        ).forEach { install(it, label) }
        assertTrue(BridgeProviderDiscovery.read(context).showEmpty)

        install("${prefix}spotify", label)
        install("${prefix}universal", "Universal", version = null)
        install("${prefix}readify", "Readify")
        val providers = BridgeProviderDiscovery.read(context).providers
        assertEquals(listOf("${prefix}readify", "${prefix}spotify", "${prefix}universal"), providers.map { it.packageName })
        assertEquals(label, providers[1].label)
        assertEquals("1.2.3", providers[1].version)
        assertSame(icon, providers[1].icon)
        assertEquals("42", providers[2].version)

        packages.removePackage("${prefix}spotify")
        assertEquals(listOf("${prefix}readify", "${prefix}universal"),
            BridgeProviderDiscovery.read(context).providers.map { it.packageName })
    }

    @Test fun `a ROM hiding packages yields a permission hint without discarding a visible provider`() {
        val id = "${prefix}qq"
        val result = BridgeProviderDiscovery.scan(needsPermission = { true }) { name ->
            if (name != id) throw NameNotFoundException(name)
            InstalledBridgeProvider(id, "QQ", "1.2", icon)
        }
        assertEquals(id, result.providers.single().packageName)
        assertTrue(result.permissionLimited)
        assertFalse(result.readFailed)
        assertFalse(result.showEmpty)
    }

    @Test fun `unreadable and permission denied packages do not hide subsequent successes`() {
        val result = BridgeProviderDiscovery.scan(needsPermission = { false }) { name ->
            when (name) {
                "${prefix}apple" -> throw IllegalStateException("unreadable APK")
                "${prefix}netease" -> throw SecurityException("restricted")
                "${prefix}spotify" -> InstalledBridgeProvider(name, "Spotify", "1.0", icon)
                else -> throw NameNotFoundException(name)
            }
        }
        assertEquals("${prefix}spotify", result.providers.single().packageName)
        assertTrue(result.permissionLimited)
        assertTrue(result.readFailed)
    }

    @Test fun `no readable rows does not mean no installed providers`() {
        val denied = BridgeProviderDiscovery.scan({ false }) { throw SecurityException() }
        assertTrue(denied.permissionLimited)
        assertFalse(denied.showEmpty)
        assertFalse(denied.readFailed)

        val broken = BridgeProviderDiscovery.scan({ false }) { throw IllegalStateException() }
        assertTrue(broken.readFailed)
        assertFalse(broken.showEmpty)
        assertFalse(broken.permissionLimited)
    }
}
