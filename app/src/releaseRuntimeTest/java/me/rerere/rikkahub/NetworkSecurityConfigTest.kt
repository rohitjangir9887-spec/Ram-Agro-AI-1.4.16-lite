package me.rerere.rikkahub

import android.security.NetworkSecurityPolicy
import org.junit.Assert.*
import org.junit.Test

class NetworkSecurityConfigTest {
    @Test fun remoteCleartextIsDeniedAndLocalCallbackAllowed() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertFalse(policy.isCleartextTrafficPermitted("example.com"))
        assertFalse(policy.isCleartextTrafficPermitted("integrate.api.nvidia.com"))
        assertFalse(policy.isCleartextTrafficPermitted("192.168.0.10"))
        assertTrue(policy.isCleartextTrafficPermitted("localhost"))
        assertTrue(policy.isCleartextTrafficPermitted("127.0.0.1"))
    }
}
