package com.example.kinwright.director;

/** Where a kin is in carrying out its goal. */
public enum Phase {
    /** Nothing going on: it does what its Mobwright file says. */
    NONE(false),
    /** Walking to where it will gather. */
    GO(true),
    /** Gathering, with a Mobwright job. */
    WORK(false),
    /** Walking back home. */
    RETURN(true),
    /** Putting things in the chests at home. */
    DELIVER(false),
    /** Walking to a player. */
    VISIT(true),
    /** Talking to that player. */
    CHAT(true),
    /** Walking over to a player to help them. */
    JOIN(true),
    /** Working beside a player with a Mobwright job, or guarding them in a fight. */
    HELP(false),
    /** Coming along with a player who asked it to, while they aren't busy with anything it can help with. */
    FOLLOW(true),
    /** Putting up a building with Mobwright's builder job, near its home. */
    BUILD(false),
    /** Guarding its home while the land is fought over, with Worldwright. */
    DEFEND(false);

    /** Whether {@link DirectorGoal} is in charge of it, instead of Mobwright's own goals. */
    public final boolean directed;

    Phase(boolean directed) { this.directed = directed; }
}
