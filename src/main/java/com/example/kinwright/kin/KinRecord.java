package com.example.kinwright.kin;

import com.example.kinwright.director.Supply;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What is remembered about one kin, also while its chunk isn't loaded. Saved with the world in {@link KinData}.
 * The NPC itself stays a plain Mobwright NPC.
 */
public final class KinRecord {
    public final UUID id;
    public String npcId;
    public ResourceKey<Level> dimension;
    /** Where it was last seen by the game. */
    public BlockPos pos;
    /** Where it lives: its chests are around here. Its Mobwright home when it first became kin. */
    public BlockPos base;
    /** When it became kin, in game ticks. */
    public long since;
    /** When it last saw each player. */
    public final Map<UUID, Long> lastSeen = new HashMap<>();
    /** When it last went to see how each player was. */
    public final Map<UUID, Long> lastVisit = new HashMap<>();
    /** How much of each supply it was missing the last time it could look, from 0 to 1. */
    public final Map<Supply, Double> needs = new EnumMap<>(Supply.class);
    /** The chunks it keeps loaded now, as {@link net.minecraft.world.level.ChunkPos#toLong()}. */
    public final LongSet chunks = new LongOpenHashSet();
    /** What it was doing, for /kin list while it isn't loaded. */
    public String doing = "Settling in.";

    public KinRecord(UUID id, String npcId, ResourceKey<Level> dimension, BlockPos pos, BlockPos base, long since) {
        this.id = id;
        this.npcId = npcId;
        this.dimension = dimension;
        this.pos = pos;
        this.base = base;
        this.since = since;
    }

    /** When it last saw this player. Players it never met count from the day it became kin. */
    public long lastSaw(UUID player) { return lastSeen.getOrDefault(player, since); }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Npc", npcId);
        tag.putString("Dimension", dimension.location().toString());
        tag.putLong("Pos", pos.asLong());
        tag.putLong("Base", base.asLong());
        tag.putLong("Since", since);
        tag.put("Seen", times(lastSeen));
        tag.put("Visited", times(lastVisit));
        CompoundTag needTag = new CompoundTag();
        needs.forEach((supply, need) -> needTag.putDouble(supply.id(), need));
        tag.put("Needs", needTag);
        tag.putLongArray("Chunks", chunks.toLongArray());
        tag.putString("Doing", doing);
        return tag;
    }

    public static KinRecord load(CompoundTag tag) {
        KinRecord record = new KinRecord(tag.getUUID("Id"), tag.getString("Npc"),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("Dimension"))),
                BlockPos.of(tag.getLong("Pos")), BlockPos.of(tag.getLong("Base")), tag.getLong("Since"));
        readTimes(tag.getCompound("Seen"), record.lastSeen);
        readTimes(tag.getCompound("Visited"), record.lastVisit);
        CompoundTag needTag = tag.getCompound("Needs");
        for (String key : needTag.getAllKeys()) {
            Supply supply = Supply.byId(key);
            if (supply != null) record.needs.put(supply, needTag.getDouble(key));
        }
        for (long chunk : tag.getLongArray("Chunks")) record.chunks.add(chunk);
        record.doing = tag.getString("Doing");
        return record;
    }

    private static CompoundTag times(Map<UUID, Long> times) {
        CompoundTag tag = new CompoundTag();
        times.forEach((player, time) -> tag.putLong(player.toString(), time));
        return tag;
    }

    private static void readTimes(CompoundTag tag, Map<UUID, Long> into) {
        for (String key : tag.getAllKeys()) {
            try {
                into.put(UUID.fromString(key), tag.getLong(key));
            } catch (IllegalArgumentException ignored) {
                // not a player id: skip it
            }
        }
    }
}
