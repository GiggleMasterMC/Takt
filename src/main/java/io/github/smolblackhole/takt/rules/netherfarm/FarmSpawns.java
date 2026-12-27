package io.github.smolblackhole.takt.rules.netherfarm;

import io.github.smolblackhole.takt.rules.netherfarm.FarmSettings.Station;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

public final class FarmSpawns {
    public interface Source {
        FarmSpawns takt$farmSpawns();
    }

    private static final int INACTIVE = -1;
    private static final int SPAWN_RADIUS_SQUARED = 128 * 128;
    private final Site[] sites;

    public FarmSpawns(FarmSettings settings, ResourceKey<Level> dimension) {
        var id = dimension.identifier().toString();
        sites =
                settings.stations().stream()
                        .filter(station -> station.dimension().equals(id))
                        .map(Site::new)
                        .toArray(Site[]::new);
    }

    public boolean blocks(
            ServerLevel level,
            BlockPos pos,
            Player nearest,
            double distanceSquared,
            Iterable<ServerPlayer> players) {
        if (distanceSquared > SPAWN_RADIUS_SQUARED) {
            return false;
        }
        int percent = belowRoofPercent(level, nearest, pos.getY());
        if (percent == INACTIVE || percent == 100) {
            return false;
        }
        for (var player : players) {
            if (player != nearest
                    && !player.isSpectator()
                    && player.isAlive()
                    && player.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)
                            <= SPAWN_RADIUS_SQUARED
                    && belowRoofPercent(level, player, pos.getY()) == INACTIVE) {
                return false;
            }
        }
        return percent == 0 || level.getRandom().nextInt(100) >= percent;
    }

    private int belowRoofPercent(ServerLevel level, Player player, int y) {
        for (var site : sites) {
            if (site.covers(level, player, y)) {
                return site.station.belowRoofPercent();
            }
        }
        return INACTIVE;
    }

    private static final class Site {
        private static final int UNKNOWN = Integer.MIN_VALUE;
        private static final int RETRY_TICKS = 20;
        private final Station station;
        private int roofY;
        private long retryAt;

        Site(Station station) {
            this.station = station;
            roofY = station.roofY().orElse(UNKNOWN);
        }

        boolean covers(ServerLevel level, Player player, int y) {
            if (Math.abs(player.getX() - station.centerX()) > Station.RADIUS
                    || Math.abs(player.getZ() - station.centerZ()) > Station.RADIUS) {
                return false;
            }
            if (roofY == UNKNOWN) {
                long now = level.getGameTime();
                if (now < retryAt) {
                    return false;
                }
                roofY = findRoof(level);
                retryAt = now + RETRY_TICKS;
            }
            return y < roofY && player.getY() > roofY;
        }

        private int findRoof(ServerLevel level) {
            if (!level.dimensionType().hasCeiling()) {
                return UNKNOWN;
            }
            int x = station.centerX();
            int z = station.centerZ();
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) {
                return UNKNOWN;
            }
            var pos = new BlockPos.MutableBlockPos();
            int midpoint = level.getMinY() + level.getHeight() / 2;
            for (int y = level.getMaxY(); y >= midpoint; --y) {
                if (chunk.getBlockState(pos.set(x, y, z)).is(Blocks.BEDROCK)) {
                    return y;
                }
            }
            return UNKNOWN;
        }
    }
}
