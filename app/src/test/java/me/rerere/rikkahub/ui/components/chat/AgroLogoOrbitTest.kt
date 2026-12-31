package me.rerere.rikkahub.ui.components.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class AgroLogoOrbitTest {
    @Test fun orbitUsesSlowPeriodicMotionWithNoNegativeAngle() {
        assertEquals(0f, agroLogoOrbitAngle(-5L), 0.001f)
        assertEquals(0f, agroLogoOrbitAngle(0L), 0.001f)
        assertEquals(90f, agroLogoOrbitAngle(AGRO_ORBIT_PERIOD_MS / 4), 0.001f)
        assertEquals(180f, agroLogoOrbitAngle(AGRO_ORBIT_PERIOD_MS / 2), 0.001f)
        assertEquals(0f, agroLogoOrbitAngle(AGRO_ORBIT_PERIOD_MS), 0.001f)
        assertEquals(90f, agroLogoOrbitAngle(AGRO_ORBIT_PERIOD_MS * 3 + AGRO_ORBIT_PERIOD_MS / 4), 0.001f)
    }
}
