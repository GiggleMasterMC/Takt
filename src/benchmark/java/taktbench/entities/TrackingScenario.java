package taktbench.entities;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;
import taktbench.Probe;
import taktbench.Scenario;

/** Follow a cohort from VMP staging through the player scan, removal and a new arrival */
@Probe(value = "tracking", replay = true)
public final class TrackingScenario implements Scenario {
    private static final int TNT = 3000;
    private static final int REMOVE = 500;
    private static final int HANDOFF = 200;
    private static final int REMOVE_AT = HANDOFF + 120;
    private static final int REPLACE_AT = REMOVE_AT + 2;
    private static Scan scan;

    private final List<PrimedTnt> staging = new ArrayList<>();
    private final List<PrimedTnt> tracked = new ArrayList<>();
    private final StringBuilder trace =
            new StringBuilder(
                    "age,staged_tnt,handled_tnt,retained,departed,repeated,added,handled\n");
    private int age;
    private long stagedVisits;
    private long trackedVisits;

    @Override
    public boolean tick(MinecraftServer server, int tick) throws IOException {

        var player = server.getPlayerList().getPlayerByName("SavePlain");
        if (player == null) {
            throw new IllegalStateException("Tracking requires the SavePlain Carpet player");
        }
        if (age == 0) {
            if (!player.level().isPositionEntityTicking(player.blockPosition().offset(4, 0, 4)))
                return false;
            for (int i = 0; i < TNT; i++) {
                spawn(player);
            }
        } else {
            var observed = scan;
            scan = null;
            checkScan(age, observed);
        }
        if (age == HANDOFF / 2) {
            // Cross a section while the tracker is still staged
            var moved = staging.getFirst();
            moved.setPos(moved.position().add(0, 16, 0));
        }
        if (age == REPLACE_AT - HANDOFF) {
            spawn(player);
        }
        if (age == REMOVE_AT) {
            var departing = tracked.subList(0, REMOVE);
            departing.forEach(Entity::discard);
            departing.clear();
        }
        if (age == REPLACE_AT) {
            tracked.forEach(Entity::discard);
            Files.writeString(Path.of("taktbench-tracking.csv"), trace);
            return true;
        }
        age++;
        scan = new Scan();
        return false;
    }

    private void spawn(ServerPlayer player) {
        var tnt =
                new PrimedTnt(
                        player.level(), player.getX() + 4, player.getY(), player.getZ() + 4, null);
        tnt.setNoGravity(true);
        tnt.setDeltaMovement(Vec3.ZERO);
        tnt.setFuse(Short.MAX_VALUE);
        if (!player.level().addFreshEntity(tnt)) {
            throw new IllegalStateException("Failed to spawn tracked TNT");
        }
        staging.add(tnt);
    }

    private void checkScan(int age, Scan observed) {
        if (age == HANDOFF) {
            var batch = staging.subList(0, TNT);
            // VMP chooses the initial order from a hash set. Require every member exactly once,
            // then compare that order directly on every subsequent tick
            if (observed.tracked.size() != TNT
                    || !new HashSet<>(observed.tracked).containsAll(batch)) {
                throw new IllegalStateException("Incomplete VMP handoff at age " + age);
            }
            tracked.addAll(observed.tracked);
            batch.clear();
        }
        if (age == REPLACE_AT) {
            tracked.add(staging.removeFirst());
        }
        if (observed.wrongSection
                || !observed.staging.equals(staging)
                || !observed.tracked.equals(tracked)
                || observed.retained + observed.added != observed.handled) {
            throw new IllegalStateException(
                    "VMP scan mismatch at age "
                            + age
                            + ", staged "
                            + observed.staging.size()
                            + "/"
                            + staging.size()
                            + ", tracked "
                            + observed.tracked.size()
                            + "/"
                            + tracked.size()
                            + ", wrong section "
                            + observed.wrongSection);
        }
        stagedVisits += observed.staging.size();
        trackedVisits += observed.tracked.size();
        trace.append(age)
                .append(',')
                .append(observed.staging.size())
                .append(',')
                .append(observed.tracked.size())
                .append(',')
                .append(observed.retained)
                .append(',')
                .append(observed.departed)
                .append(',')
                .append(observed.repeated)
                .append(',')
                .append(observed.added)
                .append(',')
                .append(observed.handled)
                .append('\n');
    }

    @Override
    public Map<String, Long> result() {
        return Map.of(
                "staged",
                stagedVisits,
                "handled",
                trackedVisits,
                "survivors",
                (long) tracked.size());
    }

    private static final class Scan {
        final List<PrimedTnt> staging = new ArrayList<>();
        final List<PrimedTnt> tracked = new ArrayList<>();
        boolean wrongSection;
        int retained;
        int departed;
        int repeated;
        int added;
        int handled;
    }

    public static void staged(Entity entity, SectionPos current) {
        if (scan != null && entity instanceof PrimedTnt tnt) {
            scan.staging.add(tnt);
            scan.wrongSection |= !SectionPos.of(tnt).equals(current);
        }
    }

    public static void handled(Entity entity) {
        if (scan != null) {
            scan.handled++;
            if (entity instanceof PrimedTnt tnt) {
                scan.tracked.add(tnt);
            }
        }
    }

    public static void firstPass(boolean retained) {
        if (scan != null) {
            if (retained) {
                scan.retained++;
            } else {
                scan.departed++;
            }
        }
    }

    public static void secondPass(boolean known) {
        if (scan != null) {
            if (known) {
                scan.repeated++;
            } else {
                scan.added++;
            }
        }
    }
}
