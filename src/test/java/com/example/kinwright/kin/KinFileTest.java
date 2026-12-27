package com.example.kinwright.kin;

import com.example.kinwright.director.Supply;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class KinFileTest {
    @Test
    void readsKinAndFillsInTheRest() {
        List<String> problems = new ArrayList<>();
        Map<String, KinSettings> kin = KinFile.parse("""
                { "kin": {
                    "settler": { "diligent": 0.9, "wants": { "wood": 10 } },
                    "_note": { },
                    "farmer": { }
                } }
                """, problems);
        assertEquals(List.of(), problems);
        assertEquals(List.of("settler", "farmer"), List.copyOf(kin.keySet()));
        assertEquals(10, kin.get("settler").wants(Supply.WOOD));
        assertEquals(Supply.STONE.normally, kin.get("settler").wants(Supply.STONE));
        assertEquals(0.9, kin.get("settler").traits(UUID.randomUUID()).diligent());
    }

    @Test
    void eachNpcHasItsOwnCharacterButAlwaysTheSame() {
        UUID one = new UUID(5, 7);
        KinSettings.Traits first = KinSettings.DEFAULT.traits(one);
        assertEquals(first, KinSettings.DEFAULT.traits(one));
        assertNotEquals(first, KinSettings.DEFAULT.traits(new UUID(9, 2)));
        assertTrue(first.caring() >= 0.3 && first.caring() <= 0.9);
    }

    @Test
    void saysWhatIsWrong() {
        List<String> problems = new ArrayList<>();
        Map<String, KinSettings> kin = KinFile.parse("""
                { "kin": { "settler": { "caring": 3, "wants": { "gold": 5 }, "speed": 2 }, "broken": 4 } }
                """, problems);
        assertTrue(kin.containsKey("settler"), "what can be used is kept");
        assertEquals(4, problems.size(), problems.toString());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("caring must be a number from 0 to 1")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("no supply called 'gold'")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'speed' isn't an option")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'broken' needs { }")));
    }

    @Test
    void readsBuildings() {
        List<String> problems = new ArrayList<>();
        Map<String, KinSettings> kin = KinFile.parse("""
                { "kin": { "settler": { "builds": ["cottage", { "building": "shed", "turn": 90, "materials": false },
                                                   { "building": "barn", "turn": 45 }, "Big House", 7, { "turn": 180 }] } } }
                """, problems);
        assertEquals(List.of(new KinSettings.BuildPlan("cottage", 0, true), new KinSettings.BuildPlan("shed", 90, false),
                new KinSettings.BuildPlan("barn", 0, true)), kin.get("settler").builds());
        assertEquals(4, problems.size(), problems.toString());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("turn must be 0, 90, 180 or 270")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'Big House' isn't a building name")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("each build is a building's name")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("needs \"building\"")));
        assertEquals(List.of(), KinSettings.DEFAULT.builds(), "nobody builds unless told to");
    }

    @Test
    void remembersItsBuildings() {
        KinRecord record = new KinRecord(new UUID(3, 4), "settler", net.minecraft.world.level.Level.OVERWORLD,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.BlockPos.ZERO, 5);
        record.builds.put(KinRecord.buildKey(0, "cottage"), new KinRecord.Built("cottage", new net.minecraft.core.BlockPos(4, 64, -9), 90, 12, false));
        record.builds.put(KinRecord.buildKey(1, "shed"), new KinRecord.Built("shed", new net.minecraft.core.BlockPos(1, 2, 3), 0, -1, true));
        KinRecord again = KinRecord.load(record.save());
        assertEquals(record.builds, again.builds);
    }

    @Test
    void readsTheFactionItSidesWith() {
        List<String> problems = new ArrayList<>();
        Map<String, KinSettings> kin = KinFile.parse("""
                { "kin": { "a": { }, "b": { "faction": "river_folk" }, "c": { "faction": "none" }, "d": { "faction": "Big Town" } } }
                """, problems);
        assertEquals(KinSettings.LAND, kin.get("a").faction(), "whoever owns its home, unless the file says");
        assertEquals("river_folk", kin.get("b").faction());
        assertEquals(KinSettings.NO_FACTION, kin.get("c").faction());
        assertEquals(KinSettings.LAND, kin.get("d").faction());
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("faction is a Worldwright faction id"));
    }
}
