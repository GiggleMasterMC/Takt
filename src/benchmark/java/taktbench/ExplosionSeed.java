package taktbench;

import java.util.Map;
import net.minecraft.server.level.ServerLevel;

/** Repeat the same ray lengths for each wave, independent of world RNG during startup */
@Probe("explosion-seed")
public final class ExplosionSeed implements SampleProbe {
    private static ExplosionSeed current;
    private int blastsThisTick;
    private long explosions;

    @Override
    public void start(int ticks) {
        current = this;
    }

    public static void seedBlast(ServerLevel level) {
        if (current != null) {
            level.getRandom().setSeed(187234L + ++current.blastsThisTick);
            current.explosions++;
        }
    }

    @Override
    public void finishTick() {
        blastsThisTick = 0;
    }

    @Override
    public void stop() {
        current = null;
    }

    @Override
    public void write(Map<String, Long> totals) {
        totals.put("explosions", explosions);
    }
}
