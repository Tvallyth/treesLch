package net.kdt.pojavlaunch.mirrors;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * Pure-JVM tests for the per-host circuit breaker in DownloadMirror: repeated failures put a
 * host on cooldown, a success clears it, the cooldown expires on its own, and hosts are
 * tracked independently of each other.
 */
public class DownloadMirrorHostHealthTest {

    private static final String HOST_A = "https://a.example.test/assets/1";
    private static final String HOST_B = "https://b.example.test/assets/1";

    @Before
    public void resetHealth() {
        DownloadMirror.resetHostHealth();
    }

    @Test
    public void failuresBelowThresholdDoNotCoolDown() {
        DownloadMirror.recordHostSuccess(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        assertFalse(DownloadMirror.isHostCoolingDown(HOST_A));
    }

    @Test
    public void repeatedFailuresCoolTheHostDown() {
        DownloadMirror.recordHostSuccess(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        assertTrue(DownloadMirror.isHostCoolingDown(HOST_A));
    }

    @Test
    public void successClearsTheFailureCount() {
        DownloadMirror.recordHostSuccess(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        DownloadMirror.recordHostSuccess(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        assertFalse(DownloadMirror.isHostCoolingDown(HOST_A));
    }

    @Test
    public void hostsAreTrackedIndependently() {
        DownloadMirror.recordHostSuccess(HOST_A);
        DownloadMirror.recordHostSuccess(HOST_B);
        DownloadMirror.recordHostFailure(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        assertTrue(DownloadMirror.isHostCoolingDown(HOST_A));
        assertFalse(DownloadMirror.isHostCoolingDown(HOST_B));
    }

    @Test
    public void cooldownExpiresOnItsOwn() throws Exception {
        long original = DownloadMirror.HOST_COOLDOWN_MS;
        try {
            DownloadMirror.HOST_COOLDOWN_MS = 1;
            DownloadMirror.recordHostSuccess(HOST_A);
            DownloadMirror.recordHostFailure(HOST_A);
            DownloadMirror.recordHostFailure(HOST_A);
            assertTrue(DownloadMirror.isHostCoolingDown(HOST_A));
            Thread.sleep(50);
            assertFalse(DownloadMirror.isHostCoolingDown(HOST_A));
            // Expiry must reset the failure count: one new failure is not enough again.
            DownloadMirror.recordHostFailure(HOST_A);
            assertFalse(DownloadMirror.isHostCoolingDown(HOST_A));
        } finally {
            DownloadMirror.HOST_COOLDOWN_MS = original;
        }
    }

    @Test
    public void flappingHostStillTripsAfterEnoughFailuresInWindow() {
        // A success clears the CONSECUTIVE counter, so the old breaker never tripped on a host
        // that fails every other file. The rolling-window trigger must catch it.
        for (int i = 0; i < 3; i++) {
            DownloadMirror.recordHostFailure(HOST_A);
            DownloadMirror.recordHostSuccess(HOST_A);
        }
        // End on a failure so the cooldown is still active when we check it.
        DownloadMirror.recordHostFailure(HOST_A);
        assertTrue("four failures in a minute must cool the host down even with successes between",
                DownloadMirror.isHostCoolingDown(HOST_A));
    }

    @Test
    public void resetClearsAllHealthState() {
        DownloadMirror.recordHostFailure(HOST_A);
        DownloadMirror.recordHostFailure(HOST_A);
        assertTrue(DownloadMirror.isHostCoolingDown(HOST_A));
        DownloadMirror.resetHostHealth();
        assertFalse(DownloadMirror.isHostCoolingDown(HOST_A));
    }
}
