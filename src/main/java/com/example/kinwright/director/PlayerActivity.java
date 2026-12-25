package com.example.kinwright.director;

import com.example.kinwright.KinwrightMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What each player is busy with: chopping trees, mining, farming or fighting, from the blocks they break and what they
 * hit. One block isn't enough: a player is chopping once they've cut a few logs in a row.
 */
@EventBusSubscriber(modid = KinwrightMod.MODID)
public final class PlayerActivity {
    /** Blocks broken, close together in time, before it counts as busy with it. */
    static final int IN_A_ROW = 3;
    /** A fight is over this long after the last blow. */
    static final long FIGHT_TICKS = 10 * 20;

    /** Where a player is busy, and since when. */
    public record Doing(Activity activity, BlockPos pos, long lastAt) {}

    private static final class Track {
        BlockPos pos;
        long lastAt;
        int count;
    }

    private static final Map<UUID, Map<Activity, Track>> PLAYERS = new HashMap<>();

    private PlayerActivity() {}

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) { PLAYERS.clear(); }

    @SubscribeEvent
    static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) { PLAYERS.remove(event.getEntity().getUUID()); }

    @SubscribeEvent
    static void broke(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player instanceof FakePlayer && !PlayerDirector.countFakePlayers) return;
        Activity activity = activityOf(event.getState());
        if (activity != null) note(player.getUUID(), activity, event.getPos(), player.level().getGameTime(), Long.MAX_VALUE);
    }

    @SubscribeEvent
    static void attacked(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Enemy) {
            note(player.getUUID(), Activity.FIGHTING, event.getTarget().blockPosition(), player.level().getGameTime(), Long.MAX_VALUE);
        }
    }

    @SubscribeEvent
    static void hurt(LivingIncomingDamageEvent event) {
        Entity source = event.getSource().getEntity();
        if (event.getEntity() instanceof ServerPlayer player && source instanceof Enemy) {
            note(player.getUUID(), Activity.FIGHTING, source.blockPosition(), player.level().getGameTime(), Long.MAX_VALUE);
        }
    }

    /** Which activity breaking this block is part of, or null. Only ripe crops count as farming. */
    @Nullable
    static Activity activityOf(BlockState state) {
        if (state.is(BlockTags.LOGS)) return Activity.CHOPPING;
        if (state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Tags.Blocks.ORES) || state.is(Blocks.COBBLESTONE) || state.is(BlockTags.BASE_STONE_NETHER)) {
            return Activity.MINING;
        }
        if (state.getBlock() instanceof CropBlock crop) return crop.isMaxAge(state) ? Activity.FARMING : null;
        return null;
    }

    /**
     * Counts one more block or blow.
     *
     * @param staleTicks after this long without one, it starts counting again
     */
    public static void note(UUID player, Activity activity, BlockPos pos, long now, long staleTicks) {
        Track track = PLAYERS.computeIfAbsent(player, id -> new EnumMap<>(Activity.class)).computeIfAbsent(activity, each -> new Track());
        if (now - track.lastAt > Math.min(staleTicks, 30 * 20)) track.count = 0;
        track.count++;
        track.lastAt = now;
        track.pos = pos.immutable();
    }

    /**
     * What the player is busy with right now, or null. A fight comes first; otherwise what they did last.
     *
     * @param staleTicks how long after the last block it's over
     */
    @Nullable
    public static Doing of(UUID player, long now, long staleTicks) {
        Map<Activity, Track> tracks = PLAYERS.get(player);
        if (tracks == null) return null;
        Track fight = tracks.get(Activity.FIGHTING);
        if (fight != null && now - fight.lastAt <= FIGHT_TICKS) return new Doing(Activity.FIGHTING, fight.pos, fight.lastAt);
        Doing latest = null;
        for (Map.Entry<Activity, Track> each : tracks.entrySet()) {
            Track track = each.getValue();
            if (each.getKey() == Activity.FIGHTING || track.count < IN_A_ROW || now - track.lastAt > staleTicks) continue;
            if (latest == null || track.lastAt > latest.lastAt()) latest = new Doing(each.getKey(), track.pos, track.lastAt);
        }
        return latest;
    }

    /** For tests. */
    public static void forget(UUID player) { PLAYERS.remove(player); }
}
