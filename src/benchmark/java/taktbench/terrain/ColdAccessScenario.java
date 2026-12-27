package taktbench.terrain;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import taktbench.Probe;
import taktbench.Scenario;

@Probe(value = "cold-access", replay = true)
public final class ColdAccessScenario implements Scenario {
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private final Map<ChunkPos, List<String>> references = new HashMap<>();
    private final StringBuilder trace =
            new StringBuilder(
                    "pass,x,z,requested,statusBefore,ticketBefore,statusAfter,ticketAfter,threadWaits,elapsed_ns,thread_cpu_ns,references\n");
    private long structureLookups;
    private long fullLookups;
    private long orderedHash;

    @Override
    public boolean tick(MinecraftServer server, int tick) throws IOException {
        var level = server.getLevel(Level.NETHER);
        if (level == null) {
            throw new IllegalStateException("Cold access requires the Nether");
        }
        // Six distinct chunks exceed the four-entry cache even on the second pass
        for (int pass = 1; pass <= 2; pass++) {
            for (int x = 27; x <= 32; x++) {
                lookup(level, new ChunkPos(x, 0), ChunkStatus.STRUCTURE_REFERENCES, pass);
            }
        }
        for (int x = 27; x <= 32; x++) {
            lookup(level, new ChunkPos(x, 0), ChunkStatus.FULL, 1);
        }
        Files.writeString(Path.of("taktbench-cold-access.csv"), trace);
        return true;
    }

    private void lookup(ServerLevel level, ChunkPos pos, ChunkStatus requested, int pass) {
        var chunks = level.getChunkSource().chunkMap;
        var before = chunks.getUpdatingChunkIfPresent(pos.pack());
        var status = before == null ? null : before.getLatestStatus();
        int ticket = before == null ? -1 : before.getTicketLevel();
        boolean ready = status != null && status.isOrAfter(requested);
        if (requested == ChunkStatus.STRUCTURE_REFERENCES && ready != (pass == 2)) {
            throw new IllegalStateException(
                    "Unexpected status at " + pos + " on pass " + pass + ": " + status);
        }

        Map<Structure, LongSet> found;
        long waits = threadWaits();
        long cpu = THREADS.getCurrentThreadCpuTime();
        long started = System.nanoTime();
        if (requested == ChunkStatus.FULL) {
            var chunk = level.getChunk(pos.x(), pos.z());
            if (!chunk.getPos().equals(pos) || chunk.getPersistedStatus() != ChunkStatus.FULL) {
                throw new IllegalStateException("Wrong full chunk at " + pos);
            }
            found = chunk.getAllReferences();
            fullLookups++;
        } else {
            found =
                    level.structureManager()
                            .getAllStructuresAt(pos.getMinBlockX(), 100, pos.getMinBlockZ());
            structureLookups++;
        }
        long elapsed = System.nanoTime() - started;
        cpu = cpu < 0 ? -1 : THREADS.getCurrentThreadCpuTime() - cpu;
        waits = threadWaits() - waits;
        var after = chunks.getUpdatingChunkIfPresent(pos.pack());
        if (after == null
                || after.getLatestStatus() == null
                || after.getLatestStatus().isBefore(requested)) {
            throw new IllegalStateException("Missing " + requested + " after lookup at " + pos);
        }
        // Registry objects and set iteration order can differ between JVMs
        var registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        var snapshot = new ArrayList<String>();
        found.forEach(
                (structure, starts) -> {
                    var id = registry.getKey(structure);
                    for (long start : starts) {
                        snapshot.add(id + "@" + start);
                    }
                });
        snapshot.sort(null);
        var previous = references.putIfAbsent(pos, snapshot);
        if (previous != null && !previous.equals(snapshot)) {
            throw new IllegalStateException(
                    "Structure references changed at " + pos + " for " + requested);
        }
        orderedHash =
                31 * (31 * (31 * orderedHash + pos.pack()) + requested.getIndex())
                        + snapshot.hashCode();
        trace.append(
                pass
                        + ","
                        + pos.x()
                        + ","
                        + pos.z()
                        + ","
                        + requested
                        + ","
                        + status
                        + ","
                        + ticket
                        + ","
                        + after.getLatestStatus()
                        + ","
                        + after.getTicketLevel()
                        + ","
                        + waits
                        + ","
                        + elapsed
                        + ","
                        + cpu
                        + ","
                        + snapshot.size()
                        + "\n");
    }

    private static long threadWaits() {
        // Includes all waits on the server thread during this request, including nested work
        return THREADS.getThreadInfo(Thread.currentThread().threadId()).getWaitedCount();
    }

    @Override
    public Map<String, Long> result() {
        return Map.of(
                "chunks",
                (long) references.size(),
                "structureLookups",
                structureLookups,
                "fullLookups",
                fullLookups,
                "orderedHash",
                orderedHash);
    }
}
