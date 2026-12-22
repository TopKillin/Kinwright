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
}
