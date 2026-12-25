package com.example.kinwright.director;

import javax.annotation.Nullable;

/** What a player is busy with, as far as kin can tell, and what a kin does to help. */
public enum Activity {
    CHOPPING("chopping", Supply.WOOD),
    MINING("mining", Supply.STONE),
    FARMING("farming", Supply.FOOD),
    FIGHTING("fighting", null),
    /** Nothing in particular: a kin that was asked along just follows. */
    FOLLOWING("following", null);

    private final String id;
    /** What a kin gathers to help, with its Mobwright job. Null for fighting and following. */
    @Nullable public final Supply supply;

    Activity(String id, @Nullable Supply supply) {
        this.id = id;
        this.supply = supply;
    }

    public String id() { return id; }

    /** Says what a helper does, after "help Alex". */
    public String helping() {
        return switch (this) {
            case CHOPPING -> "chop trees";
            case MINING -> "mine";
            case FARMING -> "farm";
            case FIGHTING -> "fight";
            case FOLLOWING -> "come along";
        };
    }
}
