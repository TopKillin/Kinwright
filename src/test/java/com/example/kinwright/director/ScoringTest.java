package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.kinwright.kin.KinRecord;
import com.example.kinwright.kin.KinSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Deciding what to do and sharing the work out, without a world. */
class ScoringTest {
    private static final Rules RULES = Rules.DEFAULT;
    private static final long NOW = 100_000;
    private static final KinSettings.Traits KEEN = new KinSettings.Traits(0.8, 0.8);
    private static final UUID ALEX = new UUID(1, 1);

    private static KinRecord kin() {
        KinRecord record = new KinRecord(UUID.randomUUID(), "settler", Level.OVERWORLD, BlockPos.ZERO, BlockPos.ZERO, NOW - 100);
        record.lastSeen.put(ALEX, NOW - 100);
        return record;
    }

    private static Map<Supply, Double> needs(double wood, double stone, double food) {
        Map<Supply, Double> needs = new EnumMap<>(Supply.class);
        needs.put(Supply.WOOD, wood);
        needs.put(Supply.STONE, stone);
        needs.put(Supply.FOOD, food);
        return needs;
    }

    private static Scoring.PlayerView alex(double health) {
        return new Scoring.PlayerView(ALEX, "Alex", true, health, -1, true);
    }

    private static Option best(KinRecord kin, KinSettings.Traits traits, Map<Supply, Double> needs, List<Scoring.PlayerView> players) {
        return Scoring.options(kin, traits, needs, Map.of(), players, NOW, RULES, null).get(0);
    }

    @Test
    void gathersWhatItIsMostShortOf() {
        Option best = best(kin(), KEEN, needs(0.2, 0.9, 0), List.of());
        assertEquals("gather:stone", best.key());
    }

    @Test
    void staysIdleWhenTheChestsAreFull() {
        assertEquals("idle", best(kin(), KEEN, needs(0, 0, 0), List.of(alex(1))).key());
    }

    @Test
    void diligentKinCareMoreAboutSupplies() {
        double lazy = best(kin(), new KinSettings.Traits(0, 0.5), needs(1, 0, 0), List.of()).score();
        double keen = best(kin(), new KinSettings.Traits(1, 0.5), needs(1, 0, 0), List.of()).score();
        assertTrue(keen > lazy);
    }

    @Test
    void doesNotGoWhereThereIsNothingToGet() {
        List<Option> options = Scoring.options(kin(), KEEN, needs(1, 0, 0), Map.of(Supply.WOOD, "there are no trees nearby"), List.of(), NOW, RULES, null);
        assertEquals("idle", options.get(0).key());
        Option wood = options.stream().filter(option -> option.key().equals("gather:wood")).findFirst().orElseThrow();
        assertEquals(0, wood.score());
        assertTrue(wood.why().contains("no trees"), wood.why());
    }

    @Test
    void aHurtPlayerComesBeforeWood() {
        Option best = best(kin(), KEEN, needs(1, 0, 0), List.of(alex(0.2)));
        assertEquals("check_on:" + ALEX, best.key());
        assertEquals(Option.Reason.HURT, best.reason());
    }

    @Test
    void aPlayerWhoDiedComesFirst() {
        Scoring.PlayerView died = new Scoring.PlayerView(ALEX, "Alex", true, 1, NOW - 200, true);
        Option best = best(kin(), KEEN, needs(1, 1, 1), List.of(died));
        assertEquals(Option.Reason.DIED, best.reason());
        // Once it has been to see them, that's done.
        KinRecord visited = kin();
        visited.lastVisit.put(ALEX, NOW - 100);
        assertNotEquals(Option.Reason.DIED, best(visited, KEEN, needs(0, 0, 0), List.of(died)).reason());
    }

    @Test
    void missesPlayersItHasNotSeenForLong() {
        KinRecord kin = kin();
        assertEquals("idle", best(kin, KEEN, needs(0, 0, 0), List.of(alex(1))).key());
        kin.lastSeen.put(ALEX, NOW - RULES.lonelyTicks() - 20);
        Option best = best(kin, KEEN, needs(0, 0, 0), List.of(alex(1)));
        assertEquals(Option.Reason.MISSED, best.reason());
    }

    @Test
    void nobodyVisitsAPlayerInAnotherDimension() {
        Scoring.PlayerView away = new Scoring.PlayerView(ALEX, "Alex", false, 0.1, -1, true);
        assertEquals("idle", best(kin(), KEEN, needs(0, 0, 0), List.of(away)).key());
    }

    @Test
    void sticksWithWhatItIsDoing() {
        // Stone is a little more wanted, but it's already getting wood.
        List<Option> options = Scoring.options(kin(), KEEN, needs(0.6, 0.7, 0), Map.of(), List.of(), NOW, RULES, "gather:wood");
        assertEquals("gather:wood", options.get(0).key());
    }

    @Test
    void onlyOneKinVisitsAPlayer() {
        Map<UUID, List<Option>> options = new LinkedHashMap<>();
        UUID ann = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        options.put(ann, Scoring.options(kin(), KEEN, needs(0, 0, 0), Map.of(), List.of(alex(0.1)), NOW, RULES, null));
        options.put(bob, Scoring.options(kin(), new KinSettings.Traits(0.8, 0.4), needs(0, 0, 0), Map.of(), List.of(alex(0.1)), NOW, RULES, null));
        Map<UUID, Option> chosen = Scoring.share(options, Map.of(ann, "Ann", bob, "Bob"));
        assertEquals(Option.Kind.CHECK_ON, chosen.get(ann).kind(), "the more caring one goes");
        assertEquals("idle", chosen.get(bob).key());
    }

    @Test
    void theSecondGathererPicksSomethingElse() {
        Map<UUID, List<Option>> options = new LinkedHashMap<>();
        UUID ann = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        options.put(ann, Scoring.options(kin(), KEEN, needs(1, 0.8, 0), Map.of(), List.of(), NOW, RULES, null));
        options.put(bob, Scoring.options(kin(), KEEN, needs(1, 0.8, 0), Map.of(), List.of(), NOW, RULES, null));
        Map<UUID, Option> chosen = Scoring.share(options, Map.of(ann, "Ann", bob, "Bob"));
        assertEquals(java.util.Set.of("gather:wood", "gather:stone"), java.util.Set.of(chosen.get(ann).key(), chosen.get(bob).key()));
    }

    // ------------------------------------------------------------------ helping players

    private static Scoring.PlayerView busy(Activity doing, double distance, boolean wantsHelp) {
        return new Scoring.PlayerView(ALEX, "Alex", true, 1, -1, true, doing, distance, wantsHelp);
    }

    private static List<Option> options(Map<Supply, Double> needs, Scoring.PlayerView player, Rules rules, UUID invitedBy) {
        return Scoring.options(kin(), KEEN, needs, Map.of(), List.of(player), NOW, rules, null, invitedBy);
    }

    @Test
    void helpsAPlayerWhoIsChoppingNearby() {
        Option best = options(needs(0, 0, 0), busy(Activity.CHOPPING, 10, true), RULES, null).get(0);
        assertEquals("help:" + ALEX + ":chopping", best.key());
        assertEquals(Supply.WOOD, best.supply(), "it cuts wood to help");
        assertEquals("help Alex chop trees", best.label());
    }

    @Test
    void helpsMoreWithWhatItNeedsAnyway() {
        double spare = options(needs(0, 0, 0), busy(Activity.CHOPPING, 10, true), RULES, null).get(0).score();
        Option needed = options(needs(1, 0, 0), busy(Activity.CHOPPING, 10, true), RULES, null).get(0);
        assertEquals("help:" + ALEX + ":chopping", needed.key(), "chopping beside Alex beats chopping alone");
        assertTrue(needed.score() > spare, needed.why());
    }

    @Test
    void leavesPlayersAloneWhoSaidNo() {
        assertTrue(options(needs(0, 0, 0), busy(Activity.CHOPPING, 10, false), RULES, null).stream().noneMatch(option -> option.kind() == Option.Kind.HELP));
        assertTrue(options(needs(0, 0, 0), busy(Activity.CHOPPING, 10, true), RULES.withHelp(false, 48, 600, 6000), null).stream()
                .noneMatch(option -> option.kind() == Option.Kind.HELP), "nor anyone, with helping off");
    }

    @Test
    void doesNotNoticePlayersFarAway() {
        assertTrue(options(needs(0, 0, 0), busy(Activity.MINING, RULES.helpRange() + 1, true), RULES, null).stream()
                .noneMatch(option -> option.kind() == Option.Kind.HELP));
    }

    @Test
    void aFightComesBeforeWork() {
        Option best = options(needs(1, 1, 1), busy(Activity.FIGHTING, 20, true), RULES, null).get(0);
        assertEquals("help:" + ALEX + ":fighting", best.key());
        assertNull(best.supply());
    }

    @Test
    void caringKinAreKeenerToHelp() {
        Scoring.PlayerView alex = busy(Activity.FARMING, 10, true);
        double cold = Scoring.options(kin(), new KinSettings.Traits(0.5, 0), needs(0, 0, 0), Map.of(), List.of(alex), NOW, RULES, null, null).get(0).score();
        double warm = Scoring.options(kin(), new KinSettings.Traits(0.5, 1), needs(0, 0, 0), Map.of(), List.of(alex), NOW, RULES, null, null).get(0).score();
        assertTrue(warm > cold);
    }

    @Test
    void comesAlongWhenAsked() {
        // Asked along, it goes even when Alex turned unasked help off, and from far away.
        Option idle = options(needs(1, 0, 0), busy(null, 300, false), RULES, ALEX).get(0);
        assertEquals("help:" + ALEX + ":following", idle.key());
        Option chopping = options(needs(1, 0, 0), busy(Activity.CHOPPING, 300, false), RULES, ALEX).get(0);
        assertEquals("help:" + ALEX + ":chopping", chopping.key(), "and helps with what Alex starts doing");
        assertTrue(chopping.score() > idle.score());
        Scoring.PlayerView died = new Scoring.PlayerView(ALEX, "Alex", true, 1, NOW - 200, true, null, 10, true);
        assertEquals("check_on:" + ALEX, options(needs(0, 0, 0), died, RULES, ALEX).get(0).key(), "but Alex dying comes first");
    }

    @Test
    void twoHelpersAreEnough() {
        UUID sam = UUID.randomUUID();
        UUID pip = UUID.randomUUID();
        UUID kit = UUID.randomUUID();
        Map<UUID, List<Option>> options = new LinkedHashMap<>();
        for (UUID each : List.of(sam, pip, kit)) {
            options.put(each, Scoring.options(kin(), KEEN, needs(0, 0, 0), Map.of(), List.of(busy(Activity.MINING, 10, true)), NOW, RULES, null, null));
        }
        Map<UUID, Option> chosen = Scoring.share(options, Map.of(sam, "Sam", pip, "Pip", kit, "Kit"));
        long helping = chosen.values().stream().filter(option -> option.kind() == Option.Kind.HELP).count();
        assertEquals(2, helping, "the third would only be in the way: " + chosen.values());
    }

    @Test
    void aBadlyHurtKinStaysOutOfFights() {
        List<Option> options = options(needs(0.5, 0, 0), busy(Activity.FIGHTING, 10, true), RULES, null);
        assertEquals("help:" + ALEX + ":fighting", options.get(0).key());
        List<Option> hurt = Scoring.tooHurtToFight(options, 0.2);
        assertEquals("gather:wood", hurt.get(0).key());
        assertSame(options, Scoring.tooHurtToFight(options, 0.9));
    }

    @Test
    void everyoneJoinsAFight() {
        Map<UUID, List<Option>> options = new LinkedHashMap<>();
        Map<UUID, String> names = new LinkedHashMap<>();
        for (int i = 0; i < 3; i++) {
            UUID each = UUID.randomUUID();
            options.put(each, Scoring.options(kin(), KEEN, needs(0, 0, 0), Map.of(), List.of(busy(Activity.FIGHTING, 10, true)), NOW, RULES, null, null));
            names.put(each, "Kin " + i);
        }
        assertTrue(Scoring.share(options, names).values().stream().allMatch(option -> option.key().equals("help:" + ALEX + ":fighting")));
    }

    private static List<Option> withBuild(Map<Supply, Double> needs, Scoring.BuildView build, KinSettings.Traits traits, String current) {
        return Scoring.options(kin(), traits, needs, Map.of(), List.of(), NOW, RULES, current, null, build);
    }

    @Test
    void buildsWhenThereIsNothingMoreUrgent() {
        Scoring.BuildView cottage = new Scoring.BuildView("0:cottage", "cottage", true, "");
        assertEquals(Option.Kind.BUILD, withBuild(needs(0, 0, 0), cottage, KEEN, null).get(0).kind());
        assertEquals("build:0:cottage", withBuild(needs(0, 0, 0), cottage, KEEN, null).get(0).key());
        assertEquals("build cottage", withBuild(needs(0, 0, 0), cottage, KEEN, null).get(0).label());
        assertEquals(Option.Kind.GATHER, withBuild(needs(1, 0, 0), cottage, KEEN, null).get(0).kind(), "an empty chest comes first");
        assertEquals(Option.Kind.BUILD, withBuild(needs(1, 0, 0), cottage, KEEN, "build:0:cottage").get(0).kind(), "unless it's already at it");
        Option lazy = withBuild(needs(0, 0, 0), cottage, new KinSettings.Traits(0, 0.5), null).get(0);
        Option keen = withBuild(needs(0, 0, 0), cottage, new KinSettings.Traits(1, 0.5), null).get(0);
        assertTrue(keen.score() > lazy.score() && lazy.score() > Scoring.IDLE, "diligent kin are keener, but all of them build");
    }

    @Test
    void doesntBuildWhatItCantGetOnWith() {
        Scoring.BuildView waiting = new Scoring.BuildView("0:cottage", "cottage", false, "once it has 20 wood more");
        Option build = withBuild(needs(0, 0, 0), waiting, KEEN, null).stream().filter(option -> option.kind() == Option.Kind.BUILD).findFirst().orElseThrow();
        assertEquals(0, build.score());
        assertTrue(build.why().contains("20 wood"), build.why());
        assertEquals(Option.Kind.IDLE, withBuild(needs(0, 0, 0), waiting, KEEN, null).get(0).kind());
    }

    private static Map<com.example.kinwright.achieve.Counter, com.example.kinwright.achieve.Achievements.Next> goal(
            com.example.kinwright.achieve.Counter counter, long have, long amount) {
        return Map.of(counter, new com.example.kinwright.achieve.Achievements.Next(
                new com.example.kinwright.achieve.Achievement("timber", "Timber!", "", counter, amount), have));
    }

    private static List<Option> withGoals(Map<Supply, Double> needs, KinSettings.Traits traits,
                                          Map<com.example.kinwright.achieve.Counter, com.example.kinwright.achieve.Achievements.Next> goals) {
        return Scoring.options(kin(), traits, needs, Map.of(), List.of(), NOW, RULES, null, null, null, goals);
    }

    @Test
    void goesForAnAchievementItIsCloseTo() {
        KinSettings.Traits diligent = new KinSettings.Traits(1, 0.5);
        Option best = withGoals(needs(0, 0, 0), diligent, goal(com.example.kinwright.achieve.Counter.WOOD, 12, 16)).get(0);
        assertEquals(Option.Kind.GATHER, best.kind(), "full chests, but three quarters of the way to Timber!");
        assertEquals(Supply.WOOD, best.supply());
        assertTrue(best.why().contains("'Timber!' (12 of 16 logs gathered)"), best.why());
        assertEquals(Option.Kind.IDLE, withGoals(needs(0, 0, 0), diligent, goal(com.example.kinwright.achieve.Counter.WOOD, 1, 16)).get(0).kind(),
                "not when it has hardly started");
        assertEquals(Option.Kind.IDLE, withGoals(needs(0, 0, 0), new KinSettings.Traits(0, 0.5), goal(com.example.kinwright.achieve.Counter.WOOD, 12, 16))
                .get(0).kind(), "and a lazy kin can't be bothered");
        assertTrue(withGoals(Map.of(), diligent, goal(com.example.kinwright.achieve.Counter.WOOD, 12, 16)).stream()
                .noneMatch(option -> option.kind() == Option.Kind.GATHER), "nor while it's asleep and can't look");
    }

    @Test
    void whatLeadsToAnAchievementIsWorthMore() {
        Option plain = withGoals(needs(0.5, 0.5, 0), KEEN, Map.of()).get(0);
        List<Option> close = withGoals(needs(0.5, 0.5, 0), KEEN, goal(com.example.kinwright.achieve.Counter.STONE, 30, 32));
        assertEquals(Supply.STONE, close.get(0).supply(), "stone, which gets it there, comes first now");
        assertEquals(plain.score() + Scoring.CLOSE * 30 / 32.0, close.get(0).score(), 1e-9);
        assertTrue(close.get(0).why().endsWith("and it's on its way to 'Timber!' (30 of 32 stone gathered)"), close.get(0).why());
    }

    @Test
    void defendsItsHomeBeforeAnythingButAsking() {
        List<Option> attacked = Scoring.options(kin(), KEEN, needs(1, 1, 1), Map.of(), List.of(busy(Activity.CHOPPING, 10, true)), NOW, RULES,
                null, null, null, Map.of(), "its home is being fought over");
        assertEquals(Option.Kind.DEFEND, attacked.get(0).kind());
        assertEquals("defend", attacked.get(0).key());
        assertTrue(attacked.get(0).score() > Scoring.FIGHT, "more than a fight beside a player");
        List<Option> hurt = Scoring.tooHurtToFight(attacked, 0.2);
        assertNotEquals(Option.Kind.DEFEND, hurt.get(0).kind(), "but not when it's badly hurt itself");
        assertTrue(Scoring.options(kin(), KEEN, needs(1, 1, 1), Map.of(), List.of(), NOW, RULES, null, null, null, Map.of(), null).stream()
                .noneMatch(option -> option.kind() == Option.Kind.DEFEND), "and not while all is quiet");
    }

    @Test
    void leavesPlayersOfAnotherFactionAloneUnlessAsked() {
        Scoring.PlayerView rival = new Scoring.PlayerView(ALEX, "Alex", true, 1, -1, true, Activity.CHOPPING, 10, true, true);
        Option help = options(needs(0, 0, 0), rival, RULES, null).stream().filter(option -> option.kind() == Option.Kind.HELP).findFirst().orElseThrow();
        assertEquals(0, help.score());
        assertTrue(help.why().contains("another faction"), help.why());
        assertEquals(Option.Kind.HELP, options(needs(0, 0, 0), rival, RULES, ALEX).get(0).kind(), "asked along, it comes anyway");
    }
}
