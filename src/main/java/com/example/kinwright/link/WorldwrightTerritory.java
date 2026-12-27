package com.example.kinwright.link;

import com.example.kinwright.KinwrightMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Worldwright's territory, found by name while the game runs, so Kinwright builds and runs without it. Worldwright
 * keeps {@code WorldwrightApi} stable for this. If it changes anyway, the link turns itself off and says so in the log.
 */
final class WorldwrightTerritory implements Territory {
    private static final String API = "com.example.worldwright.api.WorldwrightApi";

    private final Method owner, contested, pledgeOf, factionExists, addInfluence;
    private boolean broken;

    private WorldwrightTerritory() throws ReflectiveOperationException {
        Class<?> api = Class.forName(API);
        owner = api.getMethod("owner", Level.class, BlockPos.class);
        contested = api.getMethod("contested", Level.class, BlockPos.class);
        pledgeOf = api.getMethod("pledgeOf", Player.class);
        factionExists = api.getMethod("factionExists", Level.class, String.class);
        addInfluence = api.getMethod("addInfluence", Level.class, BlockPos.class, String.class, float.class);
    }

    @Nullable
    static Territory connect() {
        if (ModList.get() == null || !ModList.get().isLoaded("worldwright")) return null;
        try {
            Territory link = new WorldwrightTerritory();
            KinwrightMod.LOGGER.info("Found Worldwright: kin side with factions and defend their land");
            return link;
        } catch (ReflectiveOperationException | LinkageError e) {
            KinwrightMod.LOGGER.error("Worldwright is installed, but this version doesn't work with Kinwright's faction link", e);
            return null;
        }
    }

    @Nullable
    private Object call(Method method, Object... arguments) {
        if (broken) return null;
        try {
            return method.invoke(null, arguments);
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException e) {
            broken = true;
            KinwrightMod.LOGGER.error("Kinwright's Worldwright link stopped working; kin carry on without factions", e);
            return null;
        }
    }

    @Override
    @Nullable
    public String owner(Level level, BlockPos pos) { return (String) call(owner, level, pos); }

    @Override
    public boolean contested(Level level, BlockPos pos) { return Boolean.TRUE.equals(call(contested, level, pos)); }

    @Override
    @Nullable
    public String pledgeOf(Player player) { return (String) call(pledgeOf, player); }

    @Override
    public boolean factionExists(Level level, String faction) { return Boolean.TRUE.equals(call(factionExists, level, faction)); }

    @Override
    @Nullable
    public String addInfluence(Level level, BlockPos pos, String faction, float amount) {
        Object result = call(addInfluence, level, pos, faction, amount);
        return broken ? "Worldwright's link is off" : (String) result;
    }
}
