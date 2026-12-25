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
 */
public record Option(Kind kind, @Nullable Supply supply, @Nullable UUID player, String playerName, Reason reason, double score, String why,
                     @Nullable Activity activity) {
    public enum Kind { IDLE, GATHER, CHECK_ON, HELP }

    public Option(Kind kind, @Nullable Supply supply, @Nullable UUID player, String playerName, Reason reason, double score, String why) {
        this(kind, supply, player, playerName, reason, score, why, null);
    }

    /** Helping a player with what they're doing. */
    public static Option help(UUID player, String playerName, Activity activity, double score, String why) {
        return new Option(Kind.HELP, activity.supply, player, playerName, Reason.NONE, score, why, activity);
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
        };
    }

    public Option withScore(double score, String why) { return new Option(kind, supply, player, playerName, reason, score, why, activity); }

    /** A few words for /kin list. */
    public String label() {
        return switch (kind) {
            case IDLE -> "idle";
            case GATHER -> "gather " + supply.id();
            case CHECK_ON -> "check on " + playerName;
            case HELP -> "help " + playerName + " " + activity.helping();
        };
    }
}
