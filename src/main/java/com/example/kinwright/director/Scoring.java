package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.kinwright.kin.KinRecord;
import com.example.kinwright.kin.KinSettings;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Deciding, without touching the world: what each kin could do, how much it wants to, and then sharing the work out so
 * two of them don't do the same thing. {@link PlayerDirector} gathers the facts and carries out the result.
 * Supplies are worth at most 0.7 and players up to 0.95, so a player in trouble comes before an empty chest.
 */
public final class Scoring {
    /** What doing nothing in particular is worth. Anything less isn't worth getting up for. */
    public static final double IDLE = 0.15;
    /** What the goal it's already on is worth more, so it doesn't change its mind every few seconds. */
    public static final double KEEP_GOING = 0.25;
    /** What a supply is worth less for each other kin already getting it. */
    public static final double SHARED = 0.25;
    /** After a visit, it leaves a hurt player alone this long. */
    public static final long VISIT_AGAIN_TICKS = 3 * 60 * 20;

    private Scoring() {}

    /**
     * What a player looks like to the director right now.
     *
     * @param health  from 0 to 1
     * @param diedAt  when they last died, in game ticks, or -1
     * @param visible false for spectators: nobody goes to see them
     */
    public record PlayerView(UUID id, String name, boolean sameDimension, double health, long diedAt, boolean visible) {}

    /**
     * Everything one kin could do, best first.
     *
     * @param needs   how much of each supply it's missing, from 0 to 1. Empty if it can't look right now
     * @param noSite  supplies it needs but has no place to get, with the reason
     * @param current the key of what it's doing now, or null
     */
    public static List<Option> options(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, Map<Supply, String> noSite,
                                       List<PlayerView> players, long now, Rules rules, @Nullable String current) {
        List<Option> options = new ArrayList<>();
        options.add(Option.idle(IDLE, "nothing better to do"));
        for (Map.Entry<Supply, Double> need : needs.entrySet()) {
            if (need.getValue() <= 0) continue;
            Supply supply = need.getKey();
            String percent = Math.round(need.getValue() * 100) + "% short of " + supply.id();
            if (noSite.containsKey(supply)) {
                options.add(new Option(Option.Kind.GATHER, supply, null, "", Option.Reason.NONE, 0, percent + ", but " + noSite.get(supply)));
                continue;
            }
            double score = need.getValue() * (0.25 + 0.45 * traits.diligent());
            options.add(new Option(Option.Kind.GATHER, supply, null, "", Option.Reason.NONE, score, percent));
        }
        for (PlayerView player : players) {
            Option visit = visit(kin, traits, player, now, rules);
            if (visit != null) options.add(visit);
        }
        List<Option> result = new ArrayList<>();
        for (Option option : options) {
            boolean keep = option.key().equals(current) && option.score() > 0 && option.kind() != Option.Kind.IDLE;
            result.add(keep ? option.withScore(option.score() + KEEP_GOING, option.why() + ", and it's already on it") : option);
        }
        result.sort(Comparator.comparingDouble(Option::score).reversed());
        return result;
    }

    @Nullable
    private static Option visit(KinRecord kin, KinSettings.Traits traits, PlayerView player, long now, Rules rules) {
        if (!player.visible()) return null;
        if (!player.sameDimension()) return new Option(Option.Kind.CHECK_ON, null, player.id(), player.name(), Option.Reason.NONE, 0,
                player.name() + " is in another dimension");
        long visited = kin.lastVisit.getOrDefault(player.id(), Long.MIN_VALUE / 2);
        double base;
        Option.Reason reason;
        String why;
        if (player.diedAt() >= 0 && now - player.diedAt() <= rules.diedTicks() && visited < player.diedAt()) {
            reason = Option.Reason.DIED;
            base = 0.95;
            why = player.name() + " died not long ago";
        } else if (player.health() < rules.hurtBelow() && now - visited > VISIT_AGAIN_TICKS) {
            reason = Option.Reason.HURT;
            base = 0.6 + 0.35 * (1 - player.health() / rules.hurtBelow());
            why = player.name() + " is hurt (" + Math.round(player.health() * 100) + "% health)";
        } else {
            long unseen = now - kin.lastSaw(player.id());
            if (unseen <= rules.lonelyTicks()) return null;
            reason = Option.Reason.MISSED;
            base = 0.3 + 0.3 * Math.min(1, (unseen - rules.lonelyTicks()) / (double) rules.lonelyTicks());
            why = "hasn't seen " + player.name() + " for " + unseen / 1200 + " minutes";
        }
        return new Option(Option.Kind.CHECK_ON, null, player.id(), player.name(), reason, base * (0.6 + 0.4 * traits.caring()), why);
    }

    /**
     * Gives each kin one thing to do. The kin that wants something most chooses first; after it, a supply is worth less
     * to the others and its player is taken, so the next one may choose something else.
     *
     * @param options every kin's options, from {@link #options}
     * @param names   what to call each kin in the reasons
     */
    public static Map<UUID, Option> share(Map<UUID, List<Option>> options, Map<UUID, String> names) {
        Map<UUID, Option> chosen = new LinkedHashMap<>();
        Map<Supply, List<String>> gathering = new HashMap<>();
        Set<UUID> visited = new HashSet<>();
        while (chosen.size() < options.size()) {
            UUID bestKin = null;
            Option best = null;
            for (Map.Entry<UUID, List<Option>> kin : options.entrySet()) {
                if (chosen.containsKey(kin.getKey())) continue;
                for (Option option : kin.getValue()) {
                    Option adjusted = adjust(option, gathering, visited);
                    if (adjusted == null) continue;
                    if (best == null || adjusted.score() > best.score()) {
                        best = adjusted;
                        bestKin = kin.getKey();
                    }
                }
            }
            if (bestKin == null) break; // only kin without any options are left
            chosen.put(bestKin, best);
            if (best.kind() == Option.Kind.GATHER) gathering.computeIfAbsent(best.supply(), supply -> new ArrayList<>()).add(names.getOrDefault(bestKin, "another kin"));
            if (best.kind() == Option.Kind.CHECK_ON) visited.add(best.player());
        }
        for (UUID kin : options.keySet()) chosen.putIfAbsent(kin, Option.idle(IDLE, "nothing better to do"));
        return chosen;
    }

    /** Null if it can't be done because someone else does it. */
    @Nullable
    private static Option adjust(Option option, Map<Supply, List<String>> gathering, Set<UUID> visited) {
        if (option.kind() == Option.Kind.CHECK_ON && visited.contains(option.player())) return null;
        if (option.kind() != Option.Kind.GATHER || !gathering.containsKey(option.supply())) return option;
        List<String> others = gathering.get(option.supply());
        return option.withScore(option.score() - SHARED * others.size(), option.why() + ", but " + String.join(" and ", others) + " already gets it");
    }
}
