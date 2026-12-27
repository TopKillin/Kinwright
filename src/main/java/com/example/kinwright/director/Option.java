package com.example.kinwright.director;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Something a kin could do next, how much it wants to, and why.
 *
 * @param supply   what it would gather, for {@link Kind#GATHER}, and for {@link Kind#HELP} with chopping, mining or farming
 * @param player   whom it would visit or help, for {@link Kind#CHECK_ON} and {@link Kind#HELP}
 * @param score    higher wins. Around 0.15 is "nothing better to do", above 0.8 is urgent
 * @param activity what it would help with, for {@link Kind#HELP}
 * @param build    which of its buildings, for {@link Kind#BUILD}: {@link com.example.kinwright.kin.KinRecord#buildKey}
 */
public record Option(Kind kind, @Nullable Supply supply, @Nullable UUID player, String playerName, Reason reason, double score, String why,
                     @Nullable Activity activity, @Nullable String build) {
    public enum Kind { IDLE, GATHER, CHECK_ON, HELP, BUILD, DEFEND }

    public Option(Kind kind, @Nullable Supply supply, @Nullable UUID player, String playerName, Reason reason, double score, String why) {
        this(kind, supply, player, playerName, reason, score, why, null, null);
    }

    /** Putting up one of the buildings in its file. */
    public static Option build(String key, double score, String why) {
        return new Option(Kind.BUILD, null, null, "", Reason.NONE, score, why, null, key);
    }

    /** The building's name, for {@link Kind#BUILD}. */
    public String building() { return build == null ? "" : build.substring(build.indexOf(':') + 1); }

    /** Helping a player with what they're doing. */
    public static Option help(UUID player, String playerName, Activity activity, double score, String why) {
        return new Option(Kind.HELP, activity.supply, player, playerName, Reason.NONE, score, why, activity, null);
    }

    /** Why it would go and see a player. */
    public enum Reason { NONE, DIED, HURT, MISSED }

    public static Option idle(double score, String why) { return new Option(Kind.IDLE, null, null, "", Reason.NONE, score, why); }

    /** The same thing for two options, whatever their score. */
    public String key() {
        return switch (kind) {
            case IDLE -> "idle";
            case GATHER -> "gather:" + supply.id();
            case CHECK_ON -> "check_on:" + player;
            case HELP -> "help:" + player + ":" + activity.id();
            case BUILD -> "build:" + build;
            case DEFEND -> "defend";
        };
    }

    public Option withScore(double score, String why) { return new Option(kind, supply, player, playerName, reason, score, why, activity, build); }

    /** A few words for /kin list. */
    public String label() {
        return switch (kind) {
            case IDLE -> "idle";
            case GATHER -> "gather " + supply.id();
            case CHECK_ON -> "check on " + playerName;
            case HELP -> "help " + playerName + " " + activity.helping();
            case BUILD -> "build " + building();
            case DEFEND -> "defend home";
        };
    }
}
