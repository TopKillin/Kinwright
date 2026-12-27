package com.example.kinwright.link;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

/**
 * Faction land, from the Worldwright mod if it's installed. Without it there are no factions: nobody owns any land and
 * nothing is ever contested, so kin do what they did before.
 */
public interface Territory {
    /** The id of the faction that owns the land here, or null. */
    @Nullable
    String owner(Level level, BlockPos pos);

    /** Being fought over: a raid, a siege. */
    boolean contested(Level level, BlockPos pos);

    /** The faction a player sides with, or null. */
    @Nullable
    String pledgeOf(Player player);

    boolean factionExists(Level level, String faction);

    /** @return null if done, otherwise why not */
    @Nullable
    String addInfluence(Level level, BlockPos pos, String faction, float amount);

    Territory NONE = new Territory() {
        @Override public String owner(Level level, BlockPos pos) { return null; }
        @Override public boolean contested(Level level, BlockPos pos) { return false; }
        @Override public String pledgeOf(Player player) { return null; }
        @Override public boolean factionExists(Level level, String faction) { return false; }
        @Override public String addInfluence(Level level, BlockPos pos, String faction, float amount) { return "Worldwright isn't installed"; }
    };

    /** Worldwright, or {@link #NONE}. Tests set {@link Holder#testing}. */
    static Territory get() {
        if (Holder.testing != null) return Holder.testing;
        return Holder.WORLDWRIGHT != null ? Holder.WORLDWRIGHT : NONE;
    }

    final class Holder {
        /** For tests: used instead of Worldwright when set. */
        @Nullable public static Territory testing;
        @Nullable static final Territory WORLDWRIGHT = WorldwrightTerritory.connect();

        private Holder() {}
    }
}
