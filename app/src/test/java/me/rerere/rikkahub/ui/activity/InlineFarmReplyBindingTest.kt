package me.rerere.rikkahub.ui.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineFarmReplyBindingTest {
    @Test fun hideOrDestroyReleasesReferenceWithoutStoppingAcceptedGeneration() {
        val actions = mutableListOf<String>()
        val binding = InlineFarmReplyBinding<String>(
            retain = { actions += "retain:$it" }, release = { actions += "release:$it" },
            stop = { actions += "stop:$it" },
        )
        binding.start("same") { actions += "dispatch:$it" }
        binding.detach()
        binding.detach()
        assertEquals(listOf("retain:same", "dispatch:same", "release:same"), actions)
    }

    @Test fun recreationReattachesSameThreadWithoutDispatchingAgain() {
        val actions = mutableListOf<String>()
        fun binding() = InlineFarmReplyBinding<String>(
            retain = { actions += "retain:$it" }, release = { actions += "release:$it" },
            stop = { actions += "stop:$it" },
        )
        val first = binding()
        first.start("same") { actions += "dispatch:$it" }
        first.detach()
        val restored = binding()
        restored.restore("same")
        restored.detach()
        assertEquals(listOf("retain:same", "dispatch:same", "release:same",
            "retain:same", "release:same"), actions)
    }

    @Test fun onlyExplicitStopCancelsAndNeverTwice() {
        val actions = mutableListOf<String>()
        val binding = InlineFarmReplyBinding<String>(
            retain = { actions += "retain:$it" }, release = { actions += "release:$it" },
            stop = { actions += "stop:$it" },
        )
        binding.start("same") { actions += "dispatch:$it" }
        binding.stopExplicitly()
        binding.stopExplicitly()
        binding.detach()
        binding.stopExplicitly()
        assertEquals(listOf("retain:same", "dispatch:same", "stop:same", "release:same"), actions)
    }

    @Test fun duplicateStartOrRestoreCannotDispatchAgain() {
        val sent = mutableListOf<String>()
        val binding = InlineFarmReplyBinding<String>(retain = {}, release = {}, stop = {})
        binding.start("same", { sent += it })
        assertTrue(runCatching { binding.start("other", { sent += it }) }.isFailure)
        assertTrue(runCatching { binding.restore("same") }.isFailure)
        binding.detach()
        assertTrue(runCatching { binding.start("other", { sent += it }) }.isFailure)
        assertEquals(listOf("same"), sent)
    }
}
