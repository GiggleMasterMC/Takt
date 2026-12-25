package io.github.smolblackhole.takt.features.spawning;

import java.util.List;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.jetbrains.annotations.Nullable;

public final class StructurePieceIndex {
    // Keep small starts on the linear path and bound the heap cost of unusually wide starts
    private static final int MIN_PIECES = 512;
    private static final int MAX_CHUNKS = 1024;
    private static final int MAX_REFERENCES = 131_072;

    private final int minX;
    private final int minZ;
    private final int width;
    private final int depth;
    private final int[] chunkOffsets;
    private final BoundingBox[] boxes;

    private StructurePieceIndex(
            int minX, int minZ, int width, int depth, int[] chunkOffsets, BoundingBox[] boxes) {
        this.minX = minX;
        this.minZ = minZ;
        this.width = width;
        this.depth = depth;
        this.chunkOffsets = chunkOffsets;
        this.boxes = boxes;
    }

    @Nullable
    public static StructurePieceIndex forJigsaw(List<StructurePiece> pieces) {
        if (pieces.size() < MIN_PIECES) {
            return null;
        }

        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        long references = 0;
        for (var piece : pieces) {
            if (piece.getClass() != PoolElementStructurePiece.class) {
                return null;
            }
            var box = piece.getBoundingBox();
            int fromX = chunk(box.minX());
            int toX = chunk(box.maxX());
            int fromZ = chunk(box.minZ());
            int toZ = chunk(box.maxZ());
            minX = Math.min(minX, fromX);
            minZ = Math.min(minZ, fromZ);
            maxX = Math.max(maxX, toX);
            maxZ = Math.max(maxZ, toZ);
            references += (long) (toX - fromX + 1) * (toZ - fromZ + 1);
            if (references > MAX_REFERENCES) {
                return null;
            }
        }

        int width = maxX - minX + 1;
        int depth = maxZ - minZ + 1;
        if ((long) width * depth > MAX_CHUNKS) {
            return null;
        }

        var offsets = new int[width * depth + 1];
        var boxes = new BoundingBox[(int) references];
        fillChunks(pieces, minX, minZ, width, offsets, null);
        prepareWriteCursors(offsets);
        fillChunks(pieces, minX, minZ, width, offsets, boxes);
        return new StructurePieceIndex(minX, minZ, width, depth, offsets, boxes);
    }

    private static void prepareWriteCursors(int[] offsets) {
        // Slot i + 1 starts as the write cursor for chunk i and ends at its exclusive limit
        int start = 0;
        for (int i = 1; i < offsets.length; i++) {
            int count = offsets[i];
            offsets[i] = start;
            start += count;
        }
    }

    private static void fillChunks(
            List<StructurePiece> pieces,
            int minX,
            int minZ,
            int width,
            int[] offsets,
            @Nullable BoundingBox[] boxes) {
        for (var piece : pieces) {
            var box = piece.getBoundingBox();
            int firstColumn = chunk(box.minX()) - minX;
            int lastColumn = chunk(box.maxX()) - minX;
            int lastRow = chunk(box.maxZ()) - minZ;
            for (int row = chunk(box.minZ()) - minZ; row <= lastRow; row++) {
                int rowStart = row * width;
                for (int column = firstColumn; column <= lastColumn; column++) {
                    int offset = offsets[rowStart + column + 1]++;
                    if (boxes != null) {
                        boxes[offset] = box;
                    }
                }
            }
        }
    }

    public boolean contains(int x, int y, int z) {
        int column = chunk(x) - minX;
        int row = chunk(z) - minZ;
        if (column < 0 || column >= width || row < 0 || row >= depth) {
            return false;
        }
        int slot = row * width + column;
        int limit = chunkOffsets[slot + 1];
        for (int i = chunkOffsets[slot]; i < limit; i++) {
            if (boxes[i].isInside(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    private static int chunk(int block) {
        return SectionPos.blockToSectionCoord(block);
    }

    // Structure starts own the index so unloading a start also releases its buckets
    public interface Source {
        @Nullable
        StructurePieceIndex takt$pieceIndex();
    }
}
