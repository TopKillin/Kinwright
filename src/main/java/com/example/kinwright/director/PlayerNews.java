package com.example.kinwright.director;

import com.example.kinwright.KinwrightMod;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** What kin hear about players: when each one last died. Not saved. */
@EventBusSubscriber(modid = KinwrightMod.MODID)
public final class PlayerNews {
    private static final Map<UUID, Long> DIED = new HashMap<>();

    private PlayerNews() {}

    /** In game ticks, or -1. */
    public static long diedAt(UUID player) { return DIED.getOrDefault(player, -1L); }

    public static void died(UUID player, long when) { DIED.put(player, when); }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) died(player.getUUID(), player.server.overworld().getGameTime());
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) { DIED.clear(); }
}
