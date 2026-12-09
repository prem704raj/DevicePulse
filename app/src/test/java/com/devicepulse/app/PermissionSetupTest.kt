package com.devicepulse.app
import org.junit.Assert.*
import org.junit.Test
class PermissionSetupTest {
    @Test fun newInstallWalksAllMissingAccessOnce() {
        var step = 0
        for (expected in 1..5) {
            step = PermissionSetupPlan.next(step, false, false, false, false)
            assertEquals(expected, step)
        }
    }
    @Test fun grantedOrUnsupportedFeaturesAreSkipped() {
        assertEquals(5, PermissionSetupPlan.next(0, true, true, true, true))
        assertEquals(3, PermissionSetupPlan.next(0, true, true, false, true))
        assertEquals(5, PermissionSetupPlan.next(3, false, false, false, true))
    }
    @Test fun denialNeverRestartsAnEarlierStep() {
        assertEquals(2, PermissionSetupPlan.next(1, false, false, false, false))
        assertEquals(5, PermissionSetupPlan.next(4, false, false, false, false))
    }
}
