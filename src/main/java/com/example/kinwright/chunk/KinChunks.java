package com.example.kinwright.chunk;

import com.example.kinwright.KinwrightMod;
import com.example.kinwright.Rules;
import com.example.kinwright.kin.KinData;
import com.example.kinwright.kin.KinRecord;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent;
import net.neoforged.neoforge.common.world.chunk.TicketController;
import net.neoforged.neoforge.common.world.chunk.TicketHelper;
import net.neoforged.neoforge.common.world.chunk.TicketSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps the chunks around busy kin loaded, so they work on while no player is near. Each kin has a square of chunks
 * around itself that moves with it. NeoForge saves the tickets with the world, so they're back after a restart; the
 * kin's {@link KinRecord#chunks} says which are its own, so none are left behind.
 */
public final class KinChunks {
    public static final TicketController CONTROLLER = new TicketController(KinwrightMod.id("kin"), KinChunks::validate);

    /** The kin allowed to keep chunks loaded, chosen by the director at every think. */
    private static Set<UUID> allowed = Set.of();
    /** Tickets found when each world loaded, to check against the kin once the server runs. */
    private static final Map<ResourceKey<Level>, Map<UUID, TicketSet>> FOUND = new HashMap<>();

    private KinChunks() {}

    public static void register(RegisterTicketControllersEvent event) { event.register(CONTROLLER); }

    private static void validate(ServerLevel level, TicketHelper helper) {
        FOUND.put(level.dimension(), new HashMap<>(helper.getEntityTickets()));
    }

    public static Set<UUID> allowed() { return allowed; }

    /**
     * Picks who may keep chunks loaded: the first ones of {@code busy}, as many as the rules allow.
     *
     * @param busy kin with something to do, the ones that need it most first
     */
    public static void choose(List<UUID> busy, Rules rules, boolean anyoneOnline) {
        if (!rules.chunkLoading() || !anyoneOnline && !rules.withoutPlayers()) {
            allowed = Set.of();
            return;
        }
        allowed = new LinkedHashSet<>(busy.subList(0, Math.min(busy.size(), rules.maxLoaders())));
    }

    /** Moves every kin's square to where it is now, or takes it away. Runs every second. */
    public static void update(MinecraftServer server, Rules rules) {
        if (!FOUND.isEmpty()) cleanUp(server);
        for (KinRecord record : new ArrayList<>(KinData.of(server).all())) {
            ServerLevel level = server.getLevel(record.dimension);
            if (level == null) continue;
            Entity entity = level.getEntity(record.id);
            BlockPos at = entity != null ? entity.blockPosition() : record.pos;
            apply(server, level, record, allowed.contains(record.id) ? square(at, rules.chunkRadius()) : new LongOpenHashSet());
        }
    }

    /** Before a kin appears somewhere else: its square goes there first, so it doesn't land in an unloaded chunk. */
    public static boolean moveTo(MinecraftServer server, ServerLevel level, KinRecord record, Vec3 spot, Rules rules) {
        if (!allowed.contains(record.id)) return false;
        apply(server, level, record, square(BlockPos.containing(spot), rules.chunkRadius()));
        return true;
    }

    public static void release(MinecraftServer server, KinRecord record) {
        ServerLevel level = server.getLevel(record.dimension);
        if (level != null) apply(server, level, record, new LongOpenHashSet());
        else record.chunks.clear();
    }

    static LongSet square(BlockPos center, int radius) {
        LongSet chunks = new LongOpenHashSet();
        int cx = center.getX() >> 4;
        int cz = center.getZ() >> 4;
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) chunks.add(ChunkPos.asLong(cx + x, cz + z));
        return chunks;
    }

    private static void apply(MinecraftServer server, ServerLevel level, KinRecord record, LongSet wanted) {
        if (wanted.equals(record.chunks)) return;
        // New ones first, so the chunk it stands in never drops out in between.
        for (long chunk : wanted) {
            if (!record.chunks.contains(chunk)) CONTROLLER.forceChunk(level, record.id, ChunkPos.getX(chunk), ChunkPos.getZ(chunk), true, true);
        }
        for (long chunk : record.chunks) {
            if (!wanted.contains(chunk)) CONTROLLER.forceChunk(level, record.id, ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false, true);
        }
        record.chunks.clear();
        record.chunks.addAll(wanted);
        KinData.of(server).setDirty();
    }

    /** Takes away saved tickets that no kin owns any more, for example after the kin file changed while the server was off. */
    public static void cleanUp(MinecraftServer server) {
        if (server.overworld() == null) return; // tried again once the worlds are there
        KinData data = KinData.of(server);
        for (Map.Entry<ResourceKey<Level>, Map<UUID, TicketSet>> world : FOUND.entrySet()) {
            ServerLevel level = server.getLevel(world.getKey());
            if (level == null) continue;
            for (Map.Entry<UUID, TicketSet> owner : world.getValue().entrySet()) {
                KinRecord record = data.get(owner.getKey());
                for (LongSet set : List.of(owner.getValue().ticking(), owner.getValue().nonTicking())) {
                    for (long chunk : set) {
                        boolean ours = record != null && record.dimension.equals(world.getKey()) && record.chunks.contains(chunk);
                        if (!ours) CONTROLLER.forceChunk(level, owner.getKey(), ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false, set == owner.getValue().ticking());
                    }
                }
            }
        }
        FOUND.clear();
    }

    /** How many chunks kin keep loaded now, in all worlds. */
    public static int total(MinecraftServer server) {
        return KinData.of(server).all().stream().mapToInt(record -> record.chunks.size()).sum();
    }
}
