package me.rerere.rikkahub.ui.pages.setting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnerDashboardPolicyTest {
    @Test fun onlyExactHttpsAdminRootOnPublicDomainIsAccepted() {
        val url = "https://owner.ram-agro.example.com/admin/"
        assertEquals(url, OwnerDashboardPolicy.approvedUrl(url))
        assertEquals("owner.ram-agro.example.com", OwnerDashboardPolicy.host(url))
    }

    @Test fun blankOrUnsafeDestinationCannotOpen() {
        val unsafe = listOf(
            "", " ", "https://owner.example.com/admin", "http://owner.example.com/admin/",
            "https://owner.example.com/", "https://owner.example.com/admin/login",
            "https://owner.example.com/admin/?access_token=fixture",
            "https://owner.example.com/admin/#fixture",
            "https://user:pass@owner.example.com/admin/",
            "https://owner.example.com:443/admin/",
            "https://127.0.0.1/admin/", "https://192.168.1.1/admin/", "https://[::1]/admin/",
            "https://2130706433/admin/", "https://127.1/admin/",
            "https://localhost/admin/", "https://local.lan/admin/", "https://owner.internal/admin/",
            "https://localhost.example.com/admin/", "https://owner.example.com./admin/",
            "https://owner..example.com/admin/", "https://-owner.example.com/admin/",
            "https://owner-.example.com/admin/", "https://owner_example.com/admin/",
            "https://owner.example.com/%61dmin/", "https://owner.example.com//admin/",
            "https://owner.example.com\\@evil.example.com/admin/",
            "https://owner.example.com/admin/\n", " https://owner.example.com/admin/",
            "https://owner.example.com/admin/ ",
            "https://${"a".repeat(64)}.example.com/admin/",
            "intent://owner.example.com/admin/",
        )
        for (url in unsafe) {
            assertNull(url, OwnerDashboardPolicy.approvedUrl(url))
            assertNull(url, OwnerDashboardPolicy.host(url))
        }
    }
}
