package com.example.kinwright.director;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.function.Predicate;

/**
 * Finding a place to gather a supply. Only chunks that are loaded already are searched: looking further would load the
 * world around every kin. Mobwright's job then does the work there.
 */
public final class Sites {
    /** Below this many trees or bare stone columns in a chunk, it isn't worth the walk. */
    private static final int LEAST_TREES = 1;
    private static final int LEAST_STONE = 6;
    /** How far around its home the farmer looks for fields. */
    private static final int FIELDS = 16;
    /** A tree, but nowhere to stand beside it. */
    private static final BlockPos NO_ROOM = new BlockPos(0, Integer.MIN_VALUE, 0);

    /**
     * @param pos    where to go, or null if there's no such place
     * @param whyNot what it says if there's none
     */
    public record Site(@Nullable BlockPos pos, String whyNot) {
        static Site at(BlockPos pos) { return new Site(pos.immutable(), ""); }

        static Site none(String why) { return new Site(null, why); }
    }

    private Sites() {}

    /** How far around a site the Mobwright job works. */
    public static int workRange(Supply supply) { return supply == Supply.FOOD ? FIELDS : 16; }

    public static Site find(ServerLevel level, Supply supply, BlockPos base, int range) { return find(level, supply, base, range, null); }

    /** @param log for wood: only trees of this kind count. Null for any */
    public static Site find(ServerLevel level, Supply supply, BlockPos base, int range, @Nullable Block log) {
        return find(level, supply, base, range, log, pos -> true);
    }

    /** @param mayGo with Worldwright: not on another faction's land, nor where it's fought over */
    public static Site find(ServerLevel level, Supply supply, BlockPos base, int range, @Nullable Block log, Predicate<BlockPos> mayGo) {
        return switch (supply) {
            case WOOD -> bestChunk(level, base, range, true, log, mayGo);
            case STONE -> bestChunk(level, base, range, false, null, mayGo);
            case FOOD -> fields(level, base);
        };
    }

    /** The loaded chunk with the most trees, or bare stone, for its distance. */
    private static Site bestChunk(ServerLevel level, BlockPos base, int range, boolean trees, @Nullable Block log, Predicate<BlockPos> mayGo) {
        BlockPos best = null;
        boolean elsewhere = false;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int cx = (base.getX() - range) >> 4; cx <= (base.getX() + range) >> 4; cx++) {
            for (int cz = (base.getZ() - range) >> 4; cz <= (base.getZ() + range) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                int found = 0;
                BlockPos spot = null;
                // Trunks are one block wide, so every column is looked at. Bare stone is plentiful, so every other one.
                int step = trees ? 1 : 2;
                for (int x = step - 1; x < 16; x += step) {
                    for (int z = step - 1; z < 16; z += step) {
                        BlockPos column = trees ? trunkAt(chunk, x, z, log) : stoneAt(chunk, x, z);
                        if (column == null) continue;
                        found++;
                        if (column == NO_ROOM) continue;
                        // The one nearest the middle of the chunk, so the job finds more around it.
                        BlockPos middle = chunk.getPos().getMiddleBlockPosition(column.getY());
                        if (spot == null || column.distManhattan(middle) < spot.distManhattan(middle)) spot = column;
                    }
                }
                if (found < (trees ? LEAST_TREES : LEAST_STONE) || spot == null) continue;
                if (!mayGo.test(spot)) {
                    elsewhere = true;
                    continue;
                }
                double distance = Math.sqrt(spot.distSqr(base));
                if (distance > range) continue;
                double score = found * (trees ? 4 : 1) - distance / 8;
                if (score > bestScore) {
                    bestScore = score;
                    best = spot;
                }
            }
        }
        if (best != null) return Site.at(best);
        if (elsewhere) return Site.none(trees ? "the trees nearby are on another faction's land" : "the stone nearby is on another faction's land");
        if (log != null) return Site.none("there are no " + log.getName().getString().toLowerCase(java.util.Locale.ROOT) + " trees nearby");
        return Site.none(trees ? "there are no trees nearby" : "there's no bare stone nearby");
    }

    /**
     * Where it can stand beside a tree trunk in this column. Null if this isn't a trunk: the top is wild leaves, and
     * under them a log standing on the ground. Only leaves are left after a tree is cut, so those don't count.
     * {@link #NO_ROOM} if it's a trunk with nowhere free beside it.
     */
    @Nullable
    static BlockPos trunkAt(LevelChunk chunk, int x, int z) { return trunkAt(chunk, x, z, null); }

    @Nullable
    static BlockPos trunkAt(LevelChunk chunk, int x, int z, @Nullable Block kind) {
        BlockState top = chunk.getBlockState(chunk.getPos().getBlockAt(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z));
        if (!(top.getBlock() instanceof LeavesBlock) || top.getValue(LeavesBlock.PERSISTENT)) return null;
        BlockPos log = chunk.getPos().getBlockAt(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        if (!chunk.getBlockState(log).is(BlockTags.LOGS) || kind != null && !chunk.getBlockState(log).is(kind)) return null;
        while (chunk.getBlockState(log.below()).is(BlockTags.LOGS) && log.getY() > chunk.getMinBuildHeight()) log = log.below();
        if (!chunk.getBlockState(log.below()).is(BlockTags.DIRT)) return null;
        // Near the trunk, in this chunk, with room for its head. Short trees have leaves at head height right beside it.
        for (int away = 1; away <= 3; away++) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos stand = log.relative(side, away);
                if ((stand.getX() >> 4) != chunk.getPos().x || (stand.getZ() >> 4) != chunk.getPos().z) continue;
                if (chunk.getBlockState(stand).isAir() && chunk.getBlockState(stand.above()).isAir()) return stand;
            }
        }
        return NO_ROOM;
    }

    /** Where it can stand on bare stone in this column, or null. */
    @Nullable
    private static BlockPos stoneAt(LevelChunk chunk, int x, int z) {
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        BlockPos pos = chunk.getPos().getBlockAt(x, top, z);
        BlockState state = chunk.getBlockState(pos);
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.COBBLESTONE) ? pos.above() : null;
    }

    private static Site fields(ServerLevel level, BlockPos base) {
        for (BlockPos pos : BlockPos.betweenClosed(base.offset(-FIELDS, -4, -FIELDS), base.offset(FIELDS, 4, FIELDS))) {
            if (!level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.FARMLAND) || state.is(Blocks.SWEET_BERRY_BUSH)) return Site.at(base);
        }
        return Site.none("there are no fields or berry bushes at home");
    }
}
