package io.github.proify.lyricon.xposed.systemui.lyric.logo

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import io.github.proify.lyricon.lyric.style.LogoStyle
import io.github.proify.lyricon.lyric.style.LyricStyle
import io.github.proify.lyricon.lyric.style.PackageStyle
import io.github.proify.lyricon.statusbarlyric.logo.AppLogoStrategy
import io.github.proify.lyricon.statusbarlyric.logo.SuperLogo
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class SuperLogoSourceTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val player = "com.example.player"

    private fun installPlayer() {
        val info = PackageInfo().apply {
            packageName = player
            applicationInfo = ApplicationInfo().apply {
                packageName = player
                nonLocalizedLabel = "Player"
            }
        }
        shadowOf(app.packageManager).installPackage(info)
        shadowOf(app.packageManager).setApplicationIcon(player, ColorDrawable(Color.RED))
    }

    @Test fun `changing the source after the style re-renders the app icon`() {
        installPlayer()
        val logo = SuperLogo(app)
        logo.applyStyle(LyricStyle(packageStyle = PackageStyle(
            logo = LogoStyle(enable = true, style = LogoStyle.STYLE_APP_LOGO)
        )))
        assertTrue(logo.strategy is AppLogoStrategy)
        assertNull(logo.drawable)

        // This is the order used when a provider is selected: identity first, then the icon.
        logo.setSource(player, null)
        assertNotNull(logo.drawable)
        assertTrue(logo.strategy?.isEffective == true)

        // Releasing the source empties the icon; re-selecting the same package must restore it.
        logo.setSource("", null)
        assertNull(logo.drawable)
        logo.setSource(player, null)
        assertNotNull(logo.drawable)
    }
}
