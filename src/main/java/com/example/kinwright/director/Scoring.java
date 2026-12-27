package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.kinwright.achieve.Achievements;
import com.example.kinwright.achieve.Counter;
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
     * @param visible   false for spectators: nobody goes to see them
     * @param doing     what they're busy with, or null
     * @param distance  how far they are from the kin, in blocks
     * @param wantsHelp false if they turned helping off for themselves
     * @param otherSide with Worldwright: they side with another faction than the kin
     */
    public record PlayerView(UUID id, String name, boolean sameDimension, double health, long diedAt, boolean visible,
                             @Nullable Activity doing, double distance, boolean wantsHelp, boolean otherSide) {
        /** Not busy, and close by. */
        public PlayerView(UUID id, String name, boolean sameDimension, double health, long diedAt, boolean visible) {
            this(id, name, sameDimension, health, diedAt, visible, null, 8, true, false);
        }

        public PlayerView(UUID id, String name, boolean sameDimension, double health, long diedAt, boolean visible,
                          @Nullable Activity doing, double distance, boolean wantsHelp) {
            this(id, name, sameDimension, health, diedAt, visible, doing, distance, wantsHelp, false);
        }
    }

    /** Defending its home when the land is fought over: as urgent as a fight beside a player, more for a caring kin. */
    public static final double DEFEND = 0.75;
    public static final double DEFEND_CARING = 0.2;

    /** What helping a player is worth: fights come before work, and nothing comes before being asked. */
    public static final double ASKED = 0.9;
    public static final double ASKED_ALONG = 0.85;
    public static final double FIGHT = 0.75;
    public static final double WORK_BESIDE = 0.45;
    /** A kin with less of its health than this stays out of fights, and leaves one it's in. */
    public static final double TOO_HURT = 0.35;

    /** Takes fights off the list of a kin that's badly hurt itself. */
    public static List<Option> tooHurtToFight(List<Option> options, double health) {
        if (health >= TOO_HURT) return options;
        List<Option> result = new ArrayList<>();
        for (Option option : options) {
            boolean fight = option.kind() == Option.Kind.HELP && option.activity() == Activity.FIGHTING || option.kind() == Option.Kind.DEFEND;
            result.add(fight ? option.withScore(0, option.why() + ", but it's too hurt to fight (" + Math.round(health * 100) + "% health)") : option);
        }
        result.sort(Comparator.comparingDouble(Option::score).reversed());
        return result;
    }

    /** Gathering beside a player is worth this much more than the same gathering alone, times how much it needs it. */
    public static final double NEEDS_IT_TOO = 0.1;

    /**
     * Everything one kin could do, best first.
     *
     * @param needs   how much of each supply it's missing, from 0 to 1. Empty if it can't look right now
     * @param noSite  supplies it needs but has no place to get, with the reason
     * @param current the key of what it's doing now, or null
     */
    public static List<Option> options(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, Map<Supply, String> noSite,
                                       List<PlayerView> players, long now, Rules rules, @Nullable String current) {
        return options(kin, traits, needs, noSite, players, now, rules, current, null);
    }

    /** @param invitedBy the player who asked it for a hand, or null */
    public static List<Option> options(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, Map<Supply, String> noSite,
                                       List<PlayerView> players, long now, Rules rules, @Nullable String current, @Nullable UUID invitedBy) {
        return options(kin, traits, needs, noSite, players, now, rules, current, invitedBy, null);
    }

    /**
     * The next of its buildings, as the director sees it.
     *
     * @param key   {@link KinRecord#buildKey}
     * @param ready it has a place for it, and some of what it needs, or can build it for free
     * @param why   what it's waiting for, if it isn't ready
     */
    public record BuildView(String key, String building, boolean ready, String why) {}

    /** What putting up a building is worth: less than an empty chest for a lazy kin, more for a diligent one. */
    public static final double BUILD = 0.2;
    public static final double BUILD_DILIGENT = 0.35;

    /** @param build the next building it wants to put up, or null */
    public static List<Option> options(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, Map<Supply, String> noSite,
                                       List<PlayerView> players, long now, Rules rules, @Nullable String current, @Nullable UUID invitedBy,
                                       @Nullable BuildView build) {
        return options(kin, traits, needs, noSite, players, now, rules, current, invitedBy, build, Map.of());
    }

    /** Gathering just for an achievement: at most this much, for a diligent kin that's nearly there. */
    public static final double CHASE = 0.3;
    /** What anything that gets it closer to an achievement is worth more, at most. */
    public static final double CLOSE = 0.1;

    /**
     * @param goals the next achievement it could earn with each counter. Gathering is worth doing for one even with full
     *              chests, if it has come far enough
     */
    public static List<Option> options(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, Map<Supply, String> noSite,
                                       List<PlayerView> players, long now, Rules rules, @Nullable String current, @Nullable UUID invitedBy,
                                       @Nullable BuildView build, Map<Counter, Achievements.Next> goals) {
        return options(kin, traits, needs, noSite, players, now, rules, current, invitedBy, build, goals, null);
    }

    /** @param attacked why its home needs defending, or null if it doesn't */
    public static List<Option> options(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, Map<Supply, String> noSite,
                                       List<PlayerView> players, long now, Rules rules, @Nullable String current, @Nullable UUID invitedBy,
                                       @Nullable BuildView build, Map<Counter, Achievements.Next> goals, @Nullable String attacked) {
        List<Option> options = new ArrayList<>();
        options.add(Option.idle(IDLE, "nothing better to do"));
        if (attacked != null) {
            options.add(new Option(Option.Kind.DEFEND, null, null, "", Option.Reason.NONE, DEFEND + DEFEND_CARING * traits.caring(), attacked));
        }
        if (build != null) {
            options.add(Option.build(build.key(), build.ready() ? BUILD + BUILD_DILIGENT * traits.diligent() : 0,
                    "wants to build " + build.building() + (build.why().isEmpty() ? "" : ", " + build.why())));
        }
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
            Option help = help(traits, player, needs, rules, player.id().equals(invitedBy));
            if (help != null) options.add(help);
        }
        for (Supply supply : Supply.values()) {
            Achievements.Next goal = goals.get(Counter.of(supply));
            // Only while it can look: needs are empty while it's asleep.
            if (goal == null || needs.isEmpty() || needs.getOrDefault(supply, 0.0) > 0 || noSite.containsKey(supply)) continue;
            options.add(new Option(Option.Kind.GATHER, supply, null, "", Option.Reason.NONE, 0.05 + CHASE * traits.diligent() * goal.progress(),
                    "the chests are full enough, but it's going for " + describe(goal)));
        }
        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            Achievements.Next closest = null;
            for (Counter counter : counters(option)) {
                Achievements.Next goal = goals.get(counter);
                if (goal != null && (closest == null || goal.progress() > closest.progress())) closest = goal;
            }
            if (closest == null || option.score() <= 0 || option.why().contains(describe(closest))) continue;
            options.set(i, option.withScore(option.score() + CLOSE * closest.progress(), option.why() + ", and it's on its way to " + describe(closest)));
        }
        List<Option> result = new ArrayList<>();
        for (Option option : options) {
            boolean keep = option.key().equals(current) && option.score() > 0 && option.kind() != Option.Kind.IDLE;
            result.add(keep ? option.withScore(option.score() + KEEP_GOING, option.why() + ", and it's already on it") : option);
        }
        result.sort(Comparator.comparingDouble(Option::score).reversed());
        return result;
    }

    /** Like "'Timber!' (12 of 16 logs gathered)". */
    static String describe(Achievements.Next goal) {
        return "'" + goal.achievement().title() + "' (" + goal.have() + " of " + goal.achievement().amount() + " " + goal.achievement().counter().what + ")";
    }

    /** What doing this counts towards. */
    static List<Counter> counters(Option option) {
        return switch (option.kind()) {
            case IDLE -> List.of();
            case GATHER -> List.of(Counter.of(option.supply()));
            case CHECK_ON -> List.of(Counter.VISITS);
            case BUILD -> List.of(Counter.BUILT);
            case DEFEND -> List.of(Counter.DEFENDED);
            case HELP -> switch (option.activity()) {
                case FOLLOWING -> List.of();
                case FIGHTING -> List.of(Counter.MONSTERS, Counter.HELPED);
                default -> List.of(Counter.of(option.activity().supply), Counter.HELPED);
            };
        };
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

    @Nullable
    private static Option help(KinSettings.Traits traits, PlayerView player, Map<Supply, Double> needs, Rules rules, boolean asked) {
        if (!player.visible() || !player.sameDimension()) return null;
        Activity doing = player.doing();
        if (asked) {
            if (doing == null) return Option.help(player.id(), player.name(), Activity.FOLLOWING, ASKED_ALONG, player.name() + " asked it to come along");
            return Option.help(player.id(), player.name(), doing, ASKED, player.name() + " asked for a hand, and is " + doing.id());
        }
        if (!rules.helping() || !player.wantsHelp() || doing == null || doing == Activity.FOLLOWING || player.distance() > rules.helpRange()) return null;
        double caring = 0.5 + 0.5 * traits.caring();
        String why = player.name() + " is " + doing.id() + " " + Math.round(player.distance()) + " blocks away";
        if (player.otherSide()) return Option.help(player.id(), player.name(), doing, 0, why + ", but they side with another faction");
        if (doing == Activity.FIGHTING) return Option.help(player.id(), player.name(), doing, FIGHT * caring, why);
        double need = needs.getOrDefault(doing.supply, 0.0);
        if (need > 0) {
            // Whatever it would get alone, it gets beside them too, and in company.
            double alone = need * (0.25 + 0.45 * traits.diligent());
            return Option.help(player.id(), player.name(), doing, Math.max(WORK_BESIDE * caring, alone) + NEEDS_IT_TOO * need,
                    why + ", and it needs " + doing.supply.id() + " anyway");
        }
        return Option.help(player.id(), player.name(), doing, WORK_BESIDE * caring, why);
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
        Map<UUID, List<String>> helping = new HashMap<>();
        while (chosen.size() < options.size()) {
            UUID bestKin = null;
            Option best = null;
            for (Map.Entry<UUID, List<Option>> kin : options.entrySet()) {
                if (chosen.containsKey(kin.getKey())) continue;
                for (Option option : kin.getValue()) {
                    Option adjusted = adjust(option, gathering, visited, helping);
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
            if (best.kind() == Option.Kind.HELP && best.activity() != Activity.FIGHTING) {
                helping.computeIfAbsent(best.player(), player -> new ArrayList<>()).add(names.getOrDefault(bestKin, "another kin"));
            }
        }
        for (UUID kin : options.keySet()) chosen.putIfAbsent(kin, Option.idle(IDLE, "nothing better to do"));
        return chosen;
    }

    /** Null if it can't be done because someone else does it. */
    @Nullable
    private static Option adjust(Option option, Map<Supply, List<String>> gathering, Set<UUID> visited, Map<UUID, List<String>> helping) {
        if (option.kind() == Option.Kind.CHECK_ON && visited.contains(option.player())) return null;
        if (option.kind() == Option.Kind.HELP && option.activity() != Activity.FIGHTING && helping.containsKey(option.player())) {
            // Asked along is between that kin and the player; working beside them, one helper is a hand, three are a crowd.
            if (option.activity() == Activity.FOLLOWING) return option;
            List<String> others = helping.get(option.player());
            return option.withScore(option.score() - SHARED * others.size(), option.why() + ", but " + String.join(" and ", others) + " already helps");
        }
        if (option.kind() != Option.Kind.GATHER || !gathering.containsKey(option.supply())) return option;
        List<String> others = gathering.get(option.supply());
        return option.withScore(option.score() - SHARED * others.size(), option.why() + ", but " + String.join(" and ", others) + " already gets it");
    }
}
