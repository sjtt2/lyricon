package io.github.proify.lyricon.app.bridge

/** Separate from the public lyrics bridge: restarting SystemUI requires an authenticated sender. */
object SystemUiRestartProtocol {
    const val EXTRA_RESTART = "restart"
    const val NO_RECEIVER = 0

    fun action(appPackage: String) = "$appPackage.action.SYSTEM_UI_RESTART"

    fun isTrustedSender(expectedPackage: String, expectedUid: Int?, senderPackage: String?, senderUid: Int) =
        expectedUid != null && expectedUid > 0 && senderUid == expectedUid && senderPackage == expectedPackage
}
