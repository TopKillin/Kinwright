package com.example.kinwright.director;

import com.example.kinwright.kin.KinData;
import com.example.kinwright.kin.KinRecord;
import com.example.kinwright.kin.KinSettings;
import com.example.mobwright.work.BuildTask;
import com.example.mobwright.work.Task;
import com.example.mobwright.work.TaskBoard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The buildings a kin puts up, one after the other, in the order of its file. The building itself is Mobwright's: a task
 * on its task board that its builder job works on. Kinwright picks the place, crafts the parts from what's in the chests
 * at home, and makes sure the wood and stone it takes are gathered.
 */
public final class Builds {
    /** How far from its home a building may go. */
    public static final int RANGE = 24;
    /** After it ran out of something it can't make, it looks again this much later whether someone brought it. */
    static final int WAIT_TICKS = 2 * 60 * 20;

    private Builds() {}

    /** The next building in its file that isn't finished, or null if they all are. */
    public record Next(String key, KinSettings.BuildPlan plan, @Nullable KinRecord.Built built) {}

    @Nullable
    public static Next next(KinRecord record, KinSettings settings) {
        for (int i = 0; i < settings.builds().size(); i++) {
            KinSettings.BuildPlan plan = settings.builds().get(i);
            String key = KinRecord.buildKey(i, plan.building());
            KinRecord.Built built = record.builds.get(key);
            if (built == null || !built.finished()) return new Next(key, plan, built);
        }
        return null;
    }

    /** Its task on Mobwright's task board, or null if it's not there: finished, or never put there. */
    @Nullable
    public static BuildTask task(ServerLevel level, @Nullable KinRecord.Built built) {
        if (built == null || built.task() < 0) return null;
        for (Task task : TaskBoard.of(level).tasks()) if (task.number() == built.task() && task instanceof BuildTask build) return build;
        return null;
    }

    /** Where the buildings of every kin in this world are, and every building on Mobwright's task board. */
    public static List<BoundingBox> taken(ServerLevel level) {
        List<BoundingBox> taken = new ArrayList<>();
        for (KinRecord kin : KinData.of(level.getServer()).all()) {
            if (!kin.dimension.equals(level.dimension())) continue;
            for (KinRecord.Built built : kin.builds.values()) {
                BoundingBox box = new BuildTask(built.building(), built.center(), BuildTask.turn(built.turn()), false).box();
                if (box != null) taken.add(box);
            }
        }
        for (Task task : TaskBoard.of(level).tasks()) {
            if (task instanceof BuildTask build && build.box() != null) taken.add(build.box());
        }
        return taken;
    }

    /** Puts it on Mobwright's task board. */
    public static KinRecord.Built begin(ServerLevel level, KinRecord record, Next next, BlockPos center) {
        BuildTask task = new BuildTask(next.plan().building(), center, BuildTask.turn(next.plan().turn()), next.plan().materials());
        TaskBoard.of(level).add(task);
        KinRecord.Built built = new KinRecord.Built(next.plan().building(), center, next.plan().turn(), task.number(), false);
        record.builds.put(next.key(), built);
        KinData.of(level.getServer()).setDirty();
        return built;
    }

    /** What the building still needs, and what of it there is. */
    /** @param raw of what it has to gather, the things themselves: so many spruce logs, so much cobblestone */
    public record Needs(Map<Item, Integer> missing, Map<Item, Integer> inStore, Map<Supply, Integer> toGather, Map<Item, Integer> cantMake,
                        Map<Item, Integer> raw, Map<Item, Integer> rawInStore) {
        /** How many of this it still has to get: what's at home of exactly this kind counts, other kinds don't. */
        public int shortOf(Item item) { return Math.max(0, raw.getOrDefault(item, 0) - rawInStore.getOrDefault(item, 0)); }

        /** Of each supply, how much it still has to gather for the building. Spruce logs at home don't make oak planks. */
        public Map<Supply, Integer> toFetch() {
            Map<Supply, Integer> fetch = new EnumMap<>(Supply.class);
            for (Item each : raw.keySet()) {
                int shortBy = shortOf(each);
                if (shortBy <= 0) continue;
                for (Supply supply : Supply.values()) if (supply.is(new ItemStack(each))) fetch.merge(supply, shortBy, Integer::sum);
            }
            return fetch;
        }

        /** Of each supply, how much of what the building still takes isn't at home yet, from 0 to 1. */
        public Map<Supply, Double> need() {
            Map<Supply, Double> need = new EnumMap<>(Supply.class);
            Map<Supply, Integer> fetch = toFetch();
            for (Supply supply : Supply.values()) {
                int total = 0;
                for (Map.Entry<Item, Integer> each : raw.entrySet()) if (supply.is(new ItemStack(each.getKey()))) total += each.getValue();
                if (total > 0 && fetch.getOrDefault(supply, 0) > 0) need.put(supply, fetch.get(supply) / (double) total);
            }
            return need;
        }

        /** The kind of log it's most short of, or null if it has all the wood it needs. */
        @Nullable
        public Block log() {
            Item best = null;
            for (Item each : raw.keySet()) {
                if (!Supply.WOOD.is(new ItemStack(each)) || shortOf(each) <= 0) continue;
                if (best == null || shortOf(each) > shortOf(best)) best = each;
            }
            return best instanceof BlockItem block ? block.getBlock() : null;
        }

        /** Some of it can be built right now, or made from what's there: oak logs don't make spruce stairs. */
        public boolean ready() {
            if (missing.isEmpty()) return true;
            for (int each : inStore.values()) if (each > 0) return true;
            for (int each : rawInStore.values()) if (each > 0) return true;
            return false;
        }

        /** Like "5 Glass Pane and 2 Torch". */
        public String cantMakeText() { return listOf(cantMake); }
    }

    /**
     * @param stores the chests at home, and its bags
     */
    public static Needs needs(ServerLevel level, Next next, @Nullable BlockPos center, List<Container> stores) {
        Map<Item, Integer> missing;
        if (!next.plan().materials()) {
            missing = Map.of();
        } else {
            BuildTask task = task(level, next.built());
            if (task == null) task = new BuildTask(next.plan().building(), center == null ? BlockPos.ZERO : center, BuildTask.turn(next.plan().turn()), true);
            missing = task.missing();
        }
        return needs(level, missing, stores);
    }

    public static Needs needs(ServerLevel level, Map<Item, Integer> missing, List<Container> stores) {
        Map<Item, Integer> inStore = new LinkedHashMap<>();
        Map<Supply, Integer> toGather = new EnumMap<>(Supply.class);
        Map<Item, Integer> cantMake = new LinkedHashMap<>();
        Map<Item, Integer> raw = new LinkedHashMap<>();
        missing.forEach((item, amount) -> {
            int there = Supplies.count(stores, item);
            inStore.put(item, Math.min(there, amount));
            int shortBy = amount - there;
            if (shortBy <= 0) return;
            Crafter.Made made = Crafter.madeOf(level, item, shortBy);
            if (made != null) {
                toGather.merge(made.supply(), made.amount(), Integer::sum);
                raw.merge(made.raw(), made.amount(), Integer::sum);
            } else {
                cantMake.put(item, shortBy);
            }
        });
        Map<Item, Integer> rawInStore = new LinkedHashMap<>();
        for (Item each : raw.keySet()) rawInStore.put(each, Supplies.count(stores, each));
        return new Needs(missing, inStore, toGather, cantMake, raw, rawInStore);
    }

    /**
     * Crafts what the building needs from what's at home: planks, stairs, doors and so on.
     *
     * @return how many of the blocks the building takes it made, as many as the recipes give. Planks made on the way to stairs don't count
     */
    public static int craftParts(ServerLevel level, BuildTask task, List<Container> stores) {
        int made = 0;
        for (Map.Entry<Item, Integer> each : task.missing().entrySet()) {
            int shortBy = each.getValue() - Supplies.count(stores, each.getKey());
            if (shortBy > 0) made += Crafter.craft(level, stores, each.getKey(), shortBy, task.missing());
        }
        return made;
    }

    static String listOf(Map<Item, Integer> items) {
        List<String> parts = new ArrayList<>();
        items.forEach((item, amount) -> parts.add(amount + " " + new ItemStack(item).getHoverName().getString()));
        if (parts.size() <= 1) return String.join("", parts);
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }
}
