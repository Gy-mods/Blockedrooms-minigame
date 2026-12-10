package me.sirsz.blockedrooms.game;

/**
 * One player's stamina, 0 to 1 (shown on the XP bar). Sprinting drains it; after a short rest without sprinting it
 * refills. Once it's empty the player can't sprint until it's back to {@code unlockAt}.
 */
final class StaminaBar {

    private final double drainPerTick;
    private final double refillPerTick;
    private final int restTicks;
    private final double unlockAt;
    private double value = 1;
    private int rested;
    private boolean exhausted;
    private int boostTicks;

    /**
     * @param sprintSeconds how long a full bar lasts while sprinting
     * @param refillSeconds how long an empty bar takes to fill up again
     * @param restSeconds   how long without sprinting before it starts filling
     * @param unlockAt      after running dry, sprinting is allowed again from this much (0-1)
     */
    StaminaBar(double sprintSeconds, double refillSeconds, double restSeconds, double unlockAt) {
        this.drainPerTick = 1 / Math.max(0.05, sprintSeconds * 20);
        this.refillPerTick = 1 / Math.max(0.05, refillSeconds * 20);
        this.restTicks = (int) Math.round(restSeconds * 20);
        this.unlockAt = Math.max(0, Math.min(1, unlockAt));
    }

    /** Energy shot: a full bar that doesn't drain for {@code ticks}. */
    void boost(int ticks) {
        boostTicks = Math.max(boostTicks, ticks);
        value = 1;
        exhausted = false;
    }

    /** Ticks of energy shot left. */
    int boostTicks() {
        return boostTicks;
    }

    /** One server tick; returns true when the player's right to sprint changed (see {@link #exhausted()}). */
    boolean tick(boolean sprinting) {
        boolean wasExhausted = exhausted;
        if (boostTicks > 0) {
            boostTicks--;
            value = 1;
            exhausted = false;
            rested = 0;
            return wasExhausted;
        }
        if (sprinting) {
            rested = 0;
            if (!exhausted) {
                value -= drainPerTick;
                if (value <= 0) {
                    value = 0;
                    exhausted = true;
                }
            }
        } else {
            if (rested < restTicks) {
                rested++;
            } else {
                value = Math.min(1, value + refillPerTick);
            }
            if (exhausted && value >= unlockAt) {
                exhausted = false;
            }
        }
        return wasExhausted != exhausted;
    }

    double value() {
        return value;
    }

    /** Ran dry and not yet refilled to the unlock level: no sprinting. */
    boolean exhausted() {
        return exhausted;
    }
}
