package net.kdt.pojavlaunch.customcontrols.gamepad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Locks the joystick math contract.
 *
 * <p>The radial deadzone is NOT applied here on purpose: android_gamepad_remapper
 * (Remapper.handleJoystickInput) already zeroes both axes inside the deadzone and
 * rescales outside it before delivering values to {@link GamepadJoystick}. These
 * tests therefore feed already-processed values and assert the pure trigonometry,
 * so a future change cannot silently re-introduce a double deadzone or break the
 * 8-way direction mapping that drives movement keys.
 *
 * <p>InputDevice is unused by the math methods, so null is safe in a JVM test.
 */
public class GamepadJoystickTest {

    private static final double EPS = 1e-6;

    private GamepadJoystick stick() {
        return new GamepadJoystick(0, 1, null);
    }

    private GamepadJoystick at(float x, float y) {
        GamepadJoystick s = stick();
        s.setXAxisValue(x);
        s.setYAxisValue(y);
        return s;
    }

    @Test
    public void idleStickArrivesAsCenterAndReportsNone() {
        // The remapper delivers (0,0) for a stick resting inside its deadzone.
        GamepadJoystick s = at(0f, 0f);
        assertEquals(0d, s.getMagnitude(), EPS);
        assertEquals(GamepadJoystick.DIRECTION_NONE, s.getHeightDirection());
        assertEquals(0d, s.getAngleRadian(), EPS);
    }

    @Test
    public void magnitudeIsRadialHypot() {
        assertEquals(1d, at(0.6f, 0.8f).getMagnitude(), EPS);
        assertEquals(Math.sqrt(2d), at(1f, -1f).getMagnitude(), EPS);
    }

    @Test
    public void cardinalDirectionsMapCorrectly() {
        assertEquals(GamepadJoystick.DIRECTION_EAST, at(1f, 0f).getHeightDirection());
        assertEquals(GamepadJoystick.DIRECTION_NORTH, at(0f, -1f).getHeightDirection());
        assertEquals(GamepadJoystick.DIRECTION_WEST, at(-1f, 0f).getHeightDirection());
        assertEquals(GamepadJoystick.DIRECTION_SOUTH, at(0f, 1f).getHeightDirection());
    }

    @Test
    public void diagonalDirectionsMapCorrectly() {
        assertEquals(GamepadJoystick.DIRECTION_NORTH_EAST, at(1f, -1f).getHeightDirection());
        assertEquals(GamepadJoystick.DIRECTION_NORTH_WEST, at(-1f, -1f).getHeightDirection());
        assertEquals(GamepadJoystick.DIRECTION_SOUTH_WEST, at(-1f, 1f).getHeightDirection());
        assertEquals(GamepadJoystick.DIRECTION_SOUTH_EAST, at(1f, 1f).getHeightDirection());
    }

    @Test
    public void angleDegreeStaysInRange() {
        for (float x = -1f; x <= 1f; x += 0.25f) {
            for (float y = -1f; y <= 1f; y += 0.25f) {
                double deg = at(x, y).getAngleDegree();
                assertTrue("degree out of range: " + deg, deg >= 0d && deg < 360d);
            }
        }
    }
}
