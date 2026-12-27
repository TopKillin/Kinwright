package com.example.kinwright.director;

import com.example.mobwright.work.BuildTask;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.common.Tags;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Where a kin puts up a building: on fairly flat, open ground near its home, where nothing anybody made is in the way,
 * no trees and no water, and not on top of its chests or another building. Only loaded land is looked at.
 */
public final class BuildSites {
    /** Room left free around its home, and between buildings, in blocks. */
    static final int GAP = 2;
    /** The ground under a building may go this much up or down. Builders dig away what's too high and build on what's low. */
    private static final int BUMPY = 1;

    private BuildSites() {}

    /** @param pos the middle of the building's lowest layer, for {@link BuildTask}, or null with why not */
    public record Site(@Nullable BlockPos pos, String whyNot) {}

    /**
     * @param taken the boxes of other buildings, finished or not
     */
    public static Site find(ServerLevel level, String building, int turn, BlockPos base, int range, Collection<BoundingBox> taken) {
        return find(level, building, turn, base, range, taken, pos -> true);
    }

    /** @param mayGo with Worldwright: not on another faction's land, nor where it's fought over */
    public static Site find(ServerLevel level, String building, int turn, BlockPos base, int range, Collection<BoundingBox> taken,
                            java.util.function.Predicate<BlockPos> mayGo) {
        BoundingBox shape = new BuildTask(building, BlockPos.ZERO, BuildTask.turn(turn), false).box();
        if (shape == null) return new Site(null, "there's no building called " + building + " in config/mobwright/buildings");
        // Nearest first, in rings around its home.
        for (int ring = GAP + 1; ring <= range; ring++) {
            for (BlockPos column : ring(base, ring)) {
                BlockPos center = fits(level, building, turn, column, base, taken);
                if (center != null && mayGo.test(center)) return new Site(center, "");
            }
        }
        return new Site(null, "there's no flat, open ground for " + building + " near its home");
    }

    private static List<BlockPos> ring(BlockPos base, int ring) {
        List<BlockPos> columns = new ArrayList<>();
        for (int i = -ring; i < ring; i++) {
            columns.add(base.offset(i, 0, -ring));
            columns.add(base.offset(ring, 0, i));
            columns.add(base.offset(-i, 0, ring));
            columns.add(base.offset(-ring, 0, -i));
        }
        return columns;
    }

    /** Where the building goes if its middle is above this column, or null. */
    @Nullable
    static BlockPos fits(ServerLevel level, String building, int turn, BlockPos column, BlockPos base, Collection<BoundingBox> taken) {
        if (!level.isLoaded(column)) return null;
        int ground = groundAt(level, column.getX(), column.getZ());
        if (ground == Integer.MIN_VALUE) return null;
        BlockPos center = new BlockPos(column.getX(), ground, column.getZ());
        BoundingBox box = new BuildTask(building, center, BuildTask.turn(turn), false).box();
        if (box == null) return null;
        BoundingBox room = box.inflatedBy(GAP);
        if (room.isInside(new BlockPos(base.getX(), box.minY(), base.getZ()))) return null;
        for (BoundingBox other : taken) if (room.intersects(other)) return null;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (!level.isLoaded(new BlockPos(x, ground, z))) return null;
                int here = groundAt(level, x, z);
                if (here == Integer.MIN_VALUE || Math.abs(here - ground) > BUMPY) return null;
                for (int y = box.minY(); y <= box.maxY() + 1; y++) {
                    if (!mayBuildOn(level.getBlockState(new BlockPos(x, y, z)))) return null;
                }
            }
        }
        return center;
    }

    /** The top of the solid ground here, ignoring plants and snow. MIN_VALUE if it's water or a tree. */
    private static int groundAt(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockState top = level.getBlockState(new BlockPos(x, y, z));
        if (!top.getFluidState().isEmpty() || top.is(BlockTags.LOGS)) return Integer.MIN_VALUE;
        return y;
    }

    /**
     * What builders may clear away, like Mobwright's own builders: earth, stone and plants. Leaves and logs mean a tree,
     * which they don't cut, so it goes elsewhere.
     */
    static boolean mayBuildOn(BlockState state) {
        if (!state.getFluidState().isEmpty() || state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) return false;
        return state.isAir() || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Tags.Blocks.GRAVELS)
                || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.SNOW) || state.is(BlockTags.SMALL_FLOWERS)
                || state.is(BlockTags.TALL_FLOWERS) || state.is(BlockTags.SAPLINGS) || state.canBeReplaced();
    }
}
