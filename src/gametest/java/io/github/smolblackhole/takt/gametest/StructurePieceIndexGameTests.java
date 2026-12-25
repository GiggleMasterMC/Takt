package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.spawning.StructurePieceIndex;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

public final class StructurePieceIndexGameTests {
    @GameTest
    public void largeJigsawChecksTheSameBlocksAsTheLinearSearch(GameTestHelper helper) {
        var fixture = new JigsawFixture(helper.getLevel());
        var checks = new JigsawFixture.BoxChecks();
        var random = new Random(91812);
        var pieces = new ArrayList<StructurePiece>();
        for (int i = 0; i < 700; i++) {
            int x = random.nextInt(-96, 96);
            int y = random.nextInt(0, 60);
            int z = random.nextInt(-96, 96);
            var box =
                    new BoundingBox(
                            x,
                            y,
                            z,
                            x + random.nextInt(19),
                            y + random.nextInt(12),
                            z + random.nextInt(19));
            pieces.add(fixture.piece(box, checks));
        }

        var start = fixture.village(pieces);
        helper.assertTrue(
                ((StructurePieceIndex.Source) (Object) start).takt$pieceIndex() != null,
                "The fixture must exercise the index");
        var pos = new BlockPos.MutableBlockPos();
        long linearChecks = 0;
        long indexedChecks = 0;
        for (int i = 0; i < 4_000; i++) {
            pos.set(random.nextInt(-112, 120), random.nextInt(-8, 80), random.nextInt(-112, 120));
            var work = assertPieceMatch(helper, start, pos, checks);
            linearChecks += work.linearChecks();
            indexedChecks += work.indexedChecks();
        }
        for (var piece : pieces) {
            var box = piece.getBoundingBox();
            var minimum =
                    assertPieceMatch(
                            helper, start, pos.set(box.minX(), box.minY(), box.minZ()), checks);
            linearChecks += minimum.linearChecks();
            indexedChecks += minimum.indexedChecks();
            var maximum =
                    assertPieceMatch(
                            helper, start, pos.set(box.maxX(), box.maxY(), box.maxZ()), checks);
            linearChecks += maximum.linearChecks();
            indexedChecks += maximum.indexedChecks();
        }
        helper.assertTrue(linearChecks > 0, "The baseline must inspect structure-piece boxes");
        helper.assertTrue(
                indexedChecks * 4 < linearChecks,
                "The index must reduce box checks by at least 75%: "
                        + indexedChecks
                        + " / "
                        + linearChecks);
        helper.succeed();
    }

    @GameTest
    public void indexesSparseChunksAndKeepsLargeStartsBounded(GameTestHelper helper) {
        var fixture = new JigsawFixture(helper.getLevel());
        var left = fixture.piece(new BoundingBox(-32, 0, -16, -17, 7, -1));
        var right = fixture.piece(new BoundingBox(0, 0, -16, 16, 7, -1));
        var pieces = new ArrayList<StructurePiece>(Collections.nCopies(511, left));
        helper.assertTrue(
                StructurePieceIndex.forJigsaw(pieces) == null, "Small start stays linear");
        pieces.add(right);
        var index = StructurePieceIndex.forJigsaw(pieces);
        helper.assertTrue(index != null, "Index the threshold-sized start");
        helper.assertTrue(index.contains(-32, 0, -16), "First bucket");
        helper.assertFalse(index.contains(-1, 0, -1), "Empty bucket between pieces");
        helper.assertTrue(index.contains(16, 7, -1), "Last bucket includes the far edge");
        helper.assertFalse(index.contains(16, 8, -1), "Respect vertical bounds");

        pieces.set(511, fixture.piece(new BoundingBox(16384, 0, 0, 16384, 7, 0)));
        helper.assertTrue(StructurePieceIndex.forJigsaw(pieces) == null, "Reject wide grids");
        var broad = fixture.piece(new BoundingBox(0, 0, 0, 511, 7, 511));
        helper.assertTrue(
                StructurePieceIndex.forJigsaw(Collections.nCopies(512, broad)) == null,
                "Bound the number of references");
        helper.succeed();
    }

    private static Work assertPieceMatch(
            GameTestHelper helper,
            StructureStart start,
            BlockPos pos,
            JigsawFixture.BoxChecks checks) {
        var manager = helper.getLevel().structureManager();
        checks.reset();
        boolean linear = manager.structureHasPieceAt(pos.getX(), pos.getY(), pos.getZ(), start);
        int linearChecks = checks.count();
        checks.reset();
        boolean indexed = manager.structureHasPieceAt(pos, start);
        int indexedChecks = checks.count();
        helper.assertTrue(
                indexed == linear,
                "Structure piece result differs from the linear search at " + pos);
        return new Work(linearChecks, indexedChecks);
    }

    private record Work(int linearChecks, int indexedChecks) {}
}
