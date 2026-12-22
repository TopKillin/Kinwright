package com.example.kinwright.director;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Something a kin could do next, how much it wants to, and why.
 *
 * @param supply what it would gather, for {@link Kind#GATHER}
 * @param player whom it would visit, for {@link Kind#CHECK_ON}
 * @param score  higher wins. Around 0.15 is "nothing better to do", above 0.8 is urgent
 */
public record Option(Kind kind, @Nullable Supply supply, @Nullable UUID player, String playerName, Reason reason, double score, String why) {
    public enum Kind { IDLE, GATHER, CHECK_ON }

    /** Why it would go and see a player. */
    public enum Reason { NONE, DIED, HURT, MISSED }

    public static Option idle(double score, String why) { return new Option(Kind.IDLE, null, null, "", Reason.NONE, score, why); }

    /** The same thing for two options, whatever their score. */
    public String key() {
        return switch (kind) {
            case IDLE -> "idle";
            case GATHER -> "gather:" + supply.id();
            case CHECK_ON -> "check_on:" + player;
        };
    }

    public Option withScore(double score, String why) { return new Option(kind, supply, player, playerName, reason, score, why); }

    /** A few words for /kin list. */
    public String label() {
        return switch (kind) {
            case IDLE -> "idle";
            case GATHER -> "gather " + supply.id();
            case CHECK_ON -> "check on " + playerName;
        };
    }
}
