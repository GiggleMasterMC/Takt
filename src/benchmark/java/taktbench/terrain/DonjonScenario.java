package taktbench.terrain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import taktbench.Probe;
import taktbench.Scenario;

@Probe(value = "donjon", replay = true)
public final class DonjonScenario implements Scenario {
    private static final int PIECES = 14_867;
    private static final int QUERIES_PER_TICK = 1_000;

    private final List<BlockPos> queries = new ArrayList<>();
    private StructureStart start;
    private int cursor;
    private long hits;
    private long orderedHash;
    private long checks;
    private long linearChecks;
    private long lookupChecks;

    @Override
    public boolean tick(MinecraftServer server, int tick) throws IOException {
        if (tick == 1) {
            start = load(server);
        }
        var manager = server.overworld().structureManager();
        int end = Math.min(cursor + QUERIES_PER_TICK, queries.size());
        for (; cursor < end; cursor++) {
            var pos = queries.get(cursor);
            // Takt intercepts only the BlockPos overload on the server thread
            checks = 0;
            boolean expected =
                    manager.structureHasPieceAt(pos.getX(), pos.getY(), pos.getZ(), start);
            linearChecks += checks;
            checks = 0;
            boolean actual = manager.structureHasPieceAt(pos, start);
            lookupChecks += checks;
            if (actual != expected) {
                throw new IllegalStateException(
                        "Donjon query " + cursor + " at " + pos + " expected " + expected);
            }
            if (actual) {
                hits++;
            }
            orderedHash = 31 * (31 * orderedHash + pos.asLong()) + (actual ? 1 : 0);
        }
        if (cursor < queries.size()) {
            return false;
        }
        if (hits < 2 * PIECES || hits == cursor || linearChecks == 0 || lookupChecks == 0) {
            throw new IllegalStateException(
                    "Incomplete Donjon replay: " + hits + " hits in " + cursor + " queries");
        }
        Files.writeString(
                Path.of("taktbench-donjon.csv"),
                "linearChecks,lookupChecks\n" + linearChecks + "," + lookupChecks + "\n");
        return true;
    }

    private StructureStart load(MinecraftServer server) throws IOException {
        var pieces = new ArrayList<StructurePiece>();
        for (String line : Files.readAllLines(Path.of("donjon-boxes.csv"))) {
            int[] coords = Arrays.stream(line.split(",", -1)).mapToInt(Integer::parseInt).toArray();
            if (coords.length != 6) {
                throw new IllegalArgumentException("Invalid Donjon box: " + line);
            }
            var box = new CountingBox(coords);
            var min = new BlockPos(box.minX(), box.minY(), box.minZ());
            queries.add(min);
            queries.add(new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
            pieces.add(
                    new PoolElementStructurePiece(
                            server.getStructureTemplateManager(),
                            EmptyPoolElement.INSTANCE,
                            min,
                            0,
                            Rotation.NONE,
                            box,
                            LiquidSettings.IGNORE_WATERLOGGING));
        }
        if (pieces.size() != PIECES) {
            throw new IllegalArgumentException(
                    "Expected " + PIECES + " Donjon boxes, got " + pieces.size());
        }
        var origin = ChunkPos.containing(queries.getFirst());
        var random = new Random(81);
        for (int i = 0; i < 30_000; i++) {
            queries.add(
                    new BlockPos(
                            random.nextInt(-8000, -7750),
                            random.nextInt(20, 120),
                            random.nextInt(64, 370)));
        }
        Collections.shuffle(queries, random);
        // A vanilla jigsaw owns the captured pieces so the replay also runs without the datapack
        var jigsaw =
                server.registryAccess()
                        .lookupOrThrow(Registries.STRUCTURE)
                        .getOrThrow(BuiltinStructures.VILLAGE_PLAINS)
                        .value();
        return new StructureStart(jigsaw, origin, 0, new PiecesContainer(pieces));
    }

    @Override
    public Map<String, Long> result() {
        return Map.of(
                "pieces",
                (long) PIECES,
                "queries",
                (long) cursor,
                "hits",
                hits,
                "orderedHash",
                orderedHash);
    }

    private final class CountingBox extends BoundingBox {
        CountingBox(int[] coords) {
            super(coords[0], coords[1], coords[2], coords[3], coords[4], coords[5]);
        }

        @Override
        public boolean isInside(int x, int y, int z) {
            checks++;
            return super.isInside(x, y, z);
        }
    }
}
