package com.example.kinwright.kin;

import com.example.kinwright.director.Supply;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * What the kin file says about one Mobwright NPC.
 *
 * @param diligent from 0 to 1: how much it cares about full chests. Null: each one of them is a bit different
 * @param caring   from 0 to 1: how much it cares about the players. Null: each one of them is a bit different
 * @param wants    how many of each supply it likes to have at home
 * @param builds   Mobwright buildings it puts up near its home, one after the other
 * @param faction  with Worldwright: the id of the faction it sides with, {@link #NO_FACTION}, or {@link #LAND} for whoever
 *                 owns the land its home is on
 */
public record KinSettings(@Nullable Double diligent, @Nullable Double caring, Map<Supply, Integer> wants, List<BuildPlan> builds,
                          String faction) {
    public static final String LAND = "land";
    public static final String NO_FACTION = "none";
    public static final KinSettings DEFAULT = new KinSettings(null, null, defaultWants(), List.of(), LAND);

    public KinSettings(@Nullable Double diligent, @Nullable Double caring, Map<Supply, Integer> wants) {
        this(diligent, caring, wants, List.of(), LAND);
    }

    public KinSettings(@Nullable Double diligent, @Nullable Double caring, Map<Supply, Integer> wants, List<BuildPlan> builds) {
        this(diligent, caring, wants, builds, LAND);
    }

    /**
     * One building from config/mobwright/buildings.
     *
     * @param turn      0, 90, 180 or 270 degrees
     * @param materials false to build it without blocks from the chests
     */
    public record BuildPlan(String building, int turn, boolean materials) {}

    public static Map<Supply, Integer> defaultWants() {
        Map<Supply, Integer> wants = new EnumMap<>(Supply.class);
        for (Supply supply : Supply.values()) wants.put(supply, supply.normally);
        return wants;
    }

    public int wants(Supply supply) { return wants.getOrDefault(supply, 0); }

    /** Its character. What the file leaves out comes from the NPC's UUID, so it's the same every time. */
    public Traits traits(UUID npc) {
        Random random = new Random(npc.getMostSignificantBits() ^ npc.getLeastSignificantBits());
        double rolledDiligent = 0.3 + random.nextDouble() * 0.6;
        double rolledCaring = 0.3 + random.nextDouble() * 0.6;
        return new Traits(diligent != null ? diligent : rolledDiligent, caring != null ? caring : rolledCaring);
    }

    public record Traits(double diligent, double caring) {}
}
