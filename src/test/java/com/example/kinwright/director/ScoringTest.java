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
}
