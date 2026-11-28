package io.github.proify.lyricon.app.activity.lyric.provider

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.proify.lyricon.app.bridge.BridgeSourceStatus
import io.github.proify.lyricon.common.PackageNames
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class BridgeSourceStatusTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    // Robolectric runs one application. Verify the real destination, then deliver to the test host.
    private val sender = object : ContextWrapper(app) {
        override fun sendOrderedBroadcast(intent: Intent, receiverPermission: String?, resultReceiver: BroadcastReceiver?,
            scheduler: Handler?, initialCode: Int, initialData: String?, initialExtras: Bundle?) {
            assertEquals(PackageNames.SYSTEM_UI, intent.`package`)
            super.sendOrderedBroadcast(Intent(intent).setPackage(app.packageName), receiverPermission,
                resultReceiver, scheduler, initialCode, initialData, initialExtras)
        }
    }

    private fun query() = runBlocking {
        val pending = async(start = CoroutineStart.UNDISPATCHED) { BridgeSourceStatus.query(sender) }
        shadowOf(Looper.getMainLooper()).idle()
        pending.await()
    }

    @Test fun `no System UI receiver does not imply the source is ready`() {
        assertEquals(BridgeSourceStatus.Unavailable, query())
    }

    @Test fun `a caller without the signature permission cannot read the current player`() {
        shadowOf(app).denyPermissions("${PackageNames.APPLICATION}.permission.READ_BRIDGE_SOURCE")
        BridgeSourceStatus.register(app) { BridgeSourceStatus.InUse("music.player", true, true) }
        assertEquals(BridgeSourceStatus.Unavailable, query())
    }

    @Test fun `the signed status channel returns the current snapshot and clears old flags`() {
        shadowOf(app).grantPermissions("${PackageNames.APPLICATION}.permission.READ_BRIDGE_SOURCE")
        var snapshot: BridgeSourceStatus = BridgeSourceStatus.Waiting
        BridgeSourceStatus.register(app) { snapshot }
        for (state in listOf(BridgeSourceStatus.RestartRequired, BridgeSourceStatus.CoreDisabled,
            BridgeSourceStatus.InUse("music.player", true, true), BridgeSourceStatus.InUse("another.player", false, false),
            BridgeSourceStatus.Waiting)) {
            snapshot = state
            assertEquals(state, query())
        }
    }
}
