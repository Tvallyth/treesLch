package net.kdt.pojavlaunch.utils;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Backoff must stay bounded and jittered so parallel downloads do not retry in lockstep. */
public class DownloadBackoffTest {

    @Test
    public void backoffGrowsWithAttemptAndStaysWithinJitterBounds() {
        for (int attempt = 0; attempt < 3; attempt++) {
            long base = 1500L * (attempt + 1);
            for (int i = 0; i < 200; i++) {
                long value = DownloadUtils.backoffMillis(attempt);
                assertTrue("backoff below base: " + value, value >= base);
                assertTrue("backoff above bound: " + value, value <= base + 750);
            }
        }
    }

    @Test
    public void backoffIsNotConstant() {
        boolean sawDifferentValues = false;
        long first = DownloadUtils.backoffMillis(0);
        for (int i = 0; i < 50; i++) {
            if (DownloadUtils.backoffMillis(0) != first) {
                sawDifferentValues = true;
                break;
            }
        }
        assertTrue("backoff must be jittered, got the same value 50 times", sawDifferentValues);
    }
}
