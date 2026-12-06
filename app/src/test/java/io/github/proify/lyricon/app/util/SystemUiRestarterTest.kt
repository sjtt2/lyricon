package io.github.proify.lyricon.app.util

import io.github.proify.lyricon.app.bridge.SystemUiRestartProtocol
import io.github.proify.lyricon.common.PackageNames
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiRestarterTest {
    @Test fun `accept only the OS reported app package and uid`() {
        val app = PackageNames.APPLICATION
        assertTrue(SystemUiRestartProtocol.isTrustedSender(app, 10456, app, 10456))
        assertFalse(SystemUiRestartProtocol.isTrustedSender(app, 10456, app, 2000))
        assertFalse(SystemUiRestartProtocol.isTrustedSender(app, 10456, "other.app", 10456))
        assertFalse(SystemUiRestartProtocol.isTrustedSender(app, 10456, null, 10456))
        assertFalse(SystemUiRestartProtocol.isTrustedSender(app, null, app, 10456))
    }

    @Test fun `wait for a different positive system ui pid`() = runBlocking {
        val answers = listOf(null, 0, 500, 501).iterator()
        assertTrue(SystemUiRestarter.awaitReplacement(500, wait = {}) { answers.next() })
        assertFalse(answers.hasNext())
    }

    @Test fun `same pid is not a successful restart`() = runBlocking {
        assertFalse(SystemUiRestarter.awaitReplacement(500, wait = {}) { 500 })
    }

    @Test fun `missing process after the request is not success`() = runBlocking {
        assertFalse(SystemUiRestarter.awaitReplacement(500, wait = {}) { 0 })
    }
}
