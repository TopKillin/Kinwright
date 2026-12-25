package com.example.kinwright.director;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Counting what a kin has: in the chests and barrels around its home, and in its bags. Only loaded chunks are looked at. */
public final class Supplies {
    /** How far above and below its home it counts chests. */
    private static final int UP_AND_DOWN = 6;

    private Supplies() {}

    public static Map<Supply, Integer> count(ServerLevel level, BlockPos base, int range, Container bags) {
        Map<Supply, Integer> have = new EnumMap<>(Supply.class);
        for (Supply supply : Supply.values()) have.put(supply, 0);
        add(have, bags);
        for (Container chest : chests(level, base, range)) add(have, chest);
        return have;
    }

    /** The chests and barrels around its home, in loaded chunks. */
    public static List<Container> chests(ServerLevel level, BlockPos base, int range) {
        List<Container> chests = new ArrayList<>();
        for (int cx = (base.getX() - range) >> 4; cx <= (base.getX() + range) >> 4; cx++) {
            for (int cz = (base.getZ() - range) >> 4; cz <= (base.getZ() + range) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (Map.Entry<BlockPos, BlockEntity> each : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = each.getKey();
                    if (!(each.getValue() instanceof ChestBlockEntity || each.getValue() instanceof BarrelBlockEntity)) continue;
                    if (Math.abs(pos.getX() - base.getX()) > range || Math.abs(pos.getZ() - base.getZ()) > range
                            || Math.abs(pos.getY() - base.getY()) > UP_AND_DOWN) continue;
                    chests.add((Container) each.getValue());
                }
            }
        }
        return chests;
    }

    /** How many of this item are in these. */
    public static int count(List<Container> containers, Item item) {
        int count = 0;
        for (Container container : containers) {
            for (int i = 0; i < container.getContainerSize(); i++) if (container.getItem(i).is(item)) count += container.getItem(i).getCount();
        }
        return count;
    }

    private static void add(Map<Supply, Integer> have, Container container) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            for (Supply supply : Supply.values()) if (supply.is(stack)) have.merge(supply, stack.getCount(), Integer::sum);
        }
    }

    /** How much it's missing, from 0 (enough) to 1 (none at all). */
    public static double need(int have, int wants) {
        if (wants <= 0) return 0;
        return Math.max(0, Math.min(1, 1 - have / (double) wants));
    }

    public static int count(Container bags, Supply supply) {
        int count = 0;
        for (int i = 0; i < bags.getContainerSize(); i++) if (supply.is(bags.getItem(i))) count += bags.getItem(i).getCount();
        return count;
    }

    public static int freeSlots(Container bags) {
        int free = 0;
        for (int i = 0; i < bags.getContainerSize(); i++) if (bags.getItem(i).isEmpty()) free++;
        return free;
    }
}
