package me.sirsz.blockedrooms.game;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RulesTest {

    private static final SpawnPlan.Rules RULES = new SpawnPlan.Rules(800, 1.0, 0.15, 0.5, 0.2);

    @Test
    void spawnPlanFollowsTheRules() {
        for (long area : new long[]{100, 1681, 5000, 10_201, 40_000, 90_601}) {
            int lastTotal = 0;
            int lastMimics = 0;
            int lastArmor = 0;
            for (int round = 1; round <= 9; round++) {
                SpawnPlan plan = SpawnPlan.forRound(area, round, 9, RULES);
                assertTrue(plan.skeletons() >= 1, "always skeletons");
                assertTrue(plan.mimics() <= plan.skeletons(), "never more mimics than skeletons");
                assertTrue(plan.armorStands() <= Math.ceil(plan.total() * 0.2), "few armor stands");
                assertTrue(plan.total() >= lastTotal, "never fewer monsters later");
                assertTrue(plan.mimics() >= lastMimics || plan.mimics() + 1 >= lastMimics);
                assertTrue(plan.armorStands() >= lastArmor);
                if (round == 1) {
                    assertEquals(0, plan.mimics());
                    assertEquals(0, plan.armorStands());
                }
                lastTotal = plan.total();
                lastMimics = plan.mimics();
                lastArmor = plan.armorStands();
            }
        }
    }

    @Test
    void testArenaNumbers() {
        // 41 x 41 maze: 2 skeletons in round 1, about twice as many monsters in round 9
        SpawnPlan first = SpawnPlan.forRound(1681, 1, 9, RULES);
        SpawnPlan last = SpawnPlan.forRound(1681, 9, 9, RULES);
        assertEquals(new SpawnPlan(2, 0, 0), first);
        assertEquals(new SpawnPlan(2, 1, 1), last);
        // Bigger maze, more of everything
        SpawnPlan big = SpawnPlan.forRound(101 * 101, 9, 9, RULES);
        assertTrue(big.total() >= 25 && big.armorStands() >= 4 && big.mimics() >= 9, big.toString());
    }

    @Test
    void staminaDrainsWhileSprintingAndRefillsAfterARest() {
        // 5 s of sprinting, 6 s to refill, 1 s rest, unlock at 20%
        StaminaBar bar = new StaminaBar(5, 6, 1, 0.2);
        for (int tick = 0; tick < 50; tick++) {
            assertFalse(bar.tick(true));
        }
        assertEquals(0.5, bar.value(), 1e-6);
        // Rest: nothing for a second, then it climbs
        for (int tick = 0; tick < 20; tick++) {
            bar.tick(false);
        }
        assertEquals(0.5, bar.value(), 1e-6);
        bar.tick(false);
        assertTrue(bar.value() > 0.5);
        // Run dry: no sprinting until 20% again
        int ticks = 0;
        while (!bar.exhausted()) {
            bar.tick(true);
            ticks++;
        }
        assertTrue(ticks > 50 && ticks <= 52);
        assertEquals(0, bar.value());
        // Still holding sprint: no refill
        for (int tick = 0; tick < 40; tick++) {
            bar.tick(true);
        }
        assertEquals(0, bar.value());
        int toUnlock = 0;
        while (bar.exhausted()) {
            bar.tick(false);
            toUnlock++;
        }
        // 1 s rest + 20% of 6 s
        assertEquals(20 + 24, toUnlock, 1);
        assertTrue(bar.value() >= 0.2);
        // Energy shot: full at once, no drain while it lasts, then normal again
        bar.boost(100);
        assertEquals(1, bar.value());
        for (int tick = 0; tick < 100; tick++) {
            bar.tick(true);
        }
        assertEquals(1, bar.value());
        bar.tick(true);
        assertTrue(bar.value() < 1);
    }
}
