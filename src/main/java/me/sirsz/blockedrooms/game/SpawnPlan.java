package me.sirsz.blockedrooms.game;

/**
 * How many monsters of each kind a round gets, from the maze's area and how far into the game the round is.
 *
 * <ul>
 *   <li>Total: one monster per {@code squareBlocksPerMonster} of maze in round 1, growing evenly to
 *       {@code 1 + growth} times that in the last round; at least one.</li>
 *   <li>Round 1: skeletons only.</li>
 *   <li>Armor stands: from round 2, {@code armorStandShare} x progress of the total, rounded (a few or none).</li>
 *   <li>Mimics: from round 2, a share growing from {@code mimicShareStart} to {@code mimicShareEnd}; never more
 *       mimics than skeletons.</li>
 *   <li>Skeletons: the rest.</li>
 * </ul>
 */
public record SpawnPlan(int skeletons, int mimics, int armorStands) {

    public record Rules(double squareBlocksPerMonster, double growth, double mimicShareStart, double mimicShareEnd,
                        double armorStandShare) {
    }

    public static SpawnPlan forRound(long squareBlocks, int round, int rounds, Rules rules) {
        double progress = rounds <= 1 ? 1 : Math.max(0, Math.min(1, (round - 1) / (double) (rounds - 1)));
        double perArea = squareBlocks / Math.max(1, rules.squareBlocksPerMonster());
        int total = (int) Math.max(1, Math.round(perArea * (1 + Math.max(0, rules.growth()) * progress)));
        if (round <= 1) {
            return new SpawnPlan(total, 0, 0);
        }
        int armorStands = (int) Math.round(total * rules.armorStandShare() * progress);
        armorStands = Math.max(0, Math.min(armorStands, total - 1));
        double mimicShare = rules.mimicShareStart() + (rules.mimicShareEnd() - rules.mimicShareStart()) * progress;
        int mimics = (int) Math.max(0, Math.round(total * mimicShare));
        // Never more mimics than skeletons
        mimics = Math.min(mimics, (total - armorStands) / 2);
        return new SpawnPlan(total - armorStands - mimics, mimics, armorStands);
    }

    public int total() {
        return skeletons + mimics + armorStands;
    }
}
