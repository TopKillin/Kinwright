package com.example.kinwright.kin;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Every kin in the world, saved in the Overworld's data folder as kinwright_kin.dat, whichever dimension they are in. */
public final class KinData extends SavedData {
    private static final String NAME = "kinwright_kin";
    private static final Factory<KinData> FACTORY = new Factory<>(KinData::new, KinData::load, null);

    private final Map<UUID, KinRecord> records = new LinkedHashMap<>();
    /** Players who turned helping off for themselves. */
    private final Set<UUID> noHelp = new HashSet<>();

    public static KinData of(MinecraftServer server) { return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME); }

    public Collection<KinRecord> all() { return records.values(); }

    @Nullable
    public KinRecord get(UUID id) { return records.get(id); }

    public void add(KinRecord record) {
        records.put(record.id, record);
        setDirty();
    }

    public void remove(UUID id) {
        if (records.remove(id) != null) setDirty();
    }

    /** False if the player said kin shouldn't come and help them unasked. */
    public boolean wantsHelp(UUID player) { return !noHelp.contains(player); }

    public void setWantsHelp(UUID player, boolean wants) {
        if (wants ? noHelp.remove(player) : noHelp.add(player)) setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (KinRecord record : records.values()) list.add(record.save());
        tag.put("Kin", list);
        ListTag players = new ListTag();
        for (UUID player : noHelp) players.add(NbtUtils.createUUID(player));
        tag.put("NoHelp", players);
        return tag;
    }

    private static KinData load(CompoundTag tag, HolderLookup.Provider registries) {
        KinData data = new KinData();
        for (Tag each : tag.getList("Kin", Tag.TAG_COMPOUND)) {
            KinRecord record = KinRecord.load((CompoundTag) each);
            data.records.put(record.id, record);
        }
        for (Tag each : tag.getList("NoHelp", Tag.TAG_INT_ARRAY)) data.noHelp.add(NbtUtils.loadUUID(each));
        return data;
    }
}
