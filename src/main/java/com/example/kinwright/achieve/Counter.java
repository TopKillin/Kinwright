package com.example.kinwright.achieve;

import com.example.kinwright.director.Supply;

import javax.annotation.Nullable;
import java.util.Locale;

/** What a kin keeps count of, for its achievements. */
public enum Counter {
    /** Logs it gathered, alone or beside a player. */
    WOOD("logs gathered"),
    /** Stone it mined. */
    STONE("stone gathered"),
    /** Food it gathered. */
    FOOD("food gathered"),
    /** Buildings it finished. */
    BUILT("buildings finished"),
    /** Things it crafted for its buildings. */
    CRAFTED("things crafted"),
    /** Monsters it defeated. */
    MONSTERS("monsters defeated"),
    /** Times it pitched in with a player's work or fight. */
    HELPED("times it helped a player"),
    /** Times it went to see how a player was. */
    VISITS("visits to players"),
    /** Food it gave to hurt players. */
    GIFTS("gifts of food"),
    /** Times it went home to defend it, with Worldwright. */
    DEFENDED("times it defended its home");

    public final String what;

    Counter(String what) { this.what = what; }

    public String id() { return name().toLowerCase(Locale.ROOT); }

    @Nullable
    public static Counter byId(String id) {
        for (Counter counter : values()) if (counter.id().equals(id)) return counter;
        return null;
    }

    /** What gathering this supply counts towards. */
    public static Counter of(Supply supply) {
        return switch (supply) {
            case WOOD -> WOOD;
            case STONE -> STONE;
            case FOOD -> FOOD;
        };
    }
}
