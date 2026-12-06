package io.github.proify.lyricon.xposed.systemui.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.proify.lyricon.app.bridge.SystemUiRestartProtocol
import io.github.proify.lyricon.xposed.BuildConfig
import io.github.proify.lyricon.xposed.logger.YLog

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class SystemUiRestartReceiver : BroadcastReceiver() {
    private val handler = Handler(Looper.getMainLooper())
    private var restartPending = false

    override fun onReceive(context: Context, intent: Intent) {
        if (!isOrderedBroadcast || intent.action != ACTION) return
        val appPackage = BuildConfig.APP_PACKAGE_NAME
        val uid = try {
            context.packageManager.getPackageUid(appPackage, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return
        }
        if (!SystemUiRestartProtocol.isTrustedSender(appPackage, uid, sentFromPackage, sentFromUid)) return

        if (intent.getBooleanExtra(SystemUiRestartProtocol.EXTRA_RESTART, false) && !restartPending) {
            // Return the old PID before exiting. Android will bring SystemUI back up.
            restartPending = handler.postDelayed({
                YLog.info(TAG, "Restart requested by Lyricon settings")
                Process.killProcess(Process.myPid())
            }, REPLY_GRACE_MS)
            if (!restartPending) return
        }
        resultCode = Process.myPid()
    }

    companion object {
        private const val TAG = "SystemUiRestartReceiver"
        private const val REPLY_GRACE_MS = 250L
        private val ACTION = SystemUiRestartProtocol.action(BuildConfig.APP_PACKAGE_NAME)

        fun register(context: Context) {
            ContextCompat.registerReceiver(
                context, SystemUiRestartReceiver(), IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED
            )
        }
    }
}
