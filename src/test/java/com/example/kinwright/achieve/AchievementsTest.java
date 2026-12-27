package com.example.kinwright.achieve;

import com.example.kinwright.kin.KinRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AchievementsTest {
    private static KinRecord kin() { return new KinRecord(new UUID(1, 2), "settler", Level.OVERWORLD, BlockPos.ZERO, BlockPos.ZERO, 0); }

    @AfterEach
    void cleanUp() { Achievements.use(List.of(), true); }

    @Test
    void theExampleFileIsFine() {
        List<String> problems = new ArrayList<>();
        boolean[] announce = {false};
        List<Achievement> all = Achievements.parse(Achievements.EXAMPLE, problems, announce);
        assertEquals(List.of(), problems);
        assertEquals(14, all.size());
        assertTrue(announce[0]);
        assertEquals(new Achievement("timber", "Timber!", "Gather 16 logs", Counter.WOOD, 16), all.get(0));
        for (Counter counter : Counter.values()) {
            assertTrue(all.stream().anyMatch(each -> each.counter() == counter), "something to earn for " + counter.what);
        }
    }

    @Test
    void saysWhatIsWrong() {
        List<String> problems = new ArrayList<>();
        List<Achievement> all = Achievements.parse("""
                { "announce": false, "achievements": {
                    "a": { "counter": "gold", "amount": 3 },
                    "b": { "counter": "wood", "amount": 0 },
                    "c": { "counter": "wood", "amount": 5, "reward": "cake" },
                    "d": 7
                } }
                """, problems, new boolean[]{true});
        assertEquals(4, problems.size(), problems.toString());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'a' needs a counter. Available: wood, stone")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'b': amount must be a number from 1 up")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'reward' isn't an option")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("'d' needs { }")));
        assertEquals(List.of("c"), all.stream().map(Achievement::id).toList(), "what can be used is kept");
        assertEquals("c", all.get(0).title(), "without a title it's called by its id");
    }

    @Test
    void earnsWhatItDidEnoughFor() {
        Achievements.use(List.of(new Achievement("first", "First", "", Counter.WOOD, 2), new Achievement("second", "Second", "", Counter.WOOD, 10),
                new Achievement("fight", "Fight", "", Counter.MONSTERS, 1)), false);
        KinRecord kin = kin();
        assertEquals("first", Achievements.next(kin).get(Counter.WOOD).achievement().id(), "the one that takes least comes first");
        kin.counts.put(Counter.WOOD, 3L);
        assertEquals(List.of("first"), Achievements.award(null, kin, Component.literal("Sam")).stream().map(Achievement::id).toList());
        assertEquals(List.of(), Achievements.award(null, kin, Component.literal("Sam")), "once");
        Achievements.Next next = Achievements.next(kin).get(Counter.WOOD);
        assertEquals("second", next.achievement().id());
        assertEquals(0.3, next.progress(), 1e-9);
        assertEquals(7, next.left());
        assertEquals("fight", Achievements.next(kin).get(Counter.MONSTERS).achievement().id());
        assertFalse(Achievements.next(kin).containsKey(Counter.STONE), "nothing to earn there");
    }

    @Test
    void remembersWhatItEarned() {
        KinRecord kin = kin();
        kin.counts.put(Counter.STONE, 40L);
        kin.counts.put(Counter.BUILT, 1L);
        kin.earned.put("stone_age", 1234L);
        KinRecord again = KinRecord.load(kin.save());
        assertEquals(kin.counts, again.counts);
        assertEquals(kin.earned, again.earned);
    }

    @Test
    void tellsEveryone() {
        Component text = Achievements.announcement(Component.literal("Sam"), new Achievement("timber", "Timber!", "Gather 16 logs", Counter.WOOD, 16));
        assertEquals("Sam has made the achievement [Timber!]", text.getString());
    }
}
