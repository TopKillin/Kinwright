package com.example.kinwright.director;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import net.minecraft.server.MinecraftServer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Telling what a player is busy with from what they break and hit. */
@ExtendWith(EphemeralTestServerProvider.class)
class PlayerActivityTest {
    private static final UUID ALEX = new UUID(7, 7);
    private static final long STALE = 600;

    @AfterEach
    void forget() { PlayerActivity.forget(ALEX); }

    private static void breaks(Activity activity, int times, long from) {
        for (int i = 0; i < times; i++) PlayerActivity.note(ALEX, activity, new BlockPos(i, 64, 0), from + i * 20L, STALE);
    }

    @Test
    void aFewLogsInARowIsChopping() {
        breaks(Activity.CHOPPING, PlayerActivity.IN_A_ROW - 1, 1000);
        assertNull(PlayerActivity.of(ALEX, 1100, STALE), "one or two logs could be anything");
        breaks(Activity.CHOPPING, 1, 1100);
        PlayerActivity.Doing doing = PlayerActivity.of(ALEX, 1110, STALE);
        assertNotNull(doing);
        assertEquals(Activity.CHOPPING, doing.activity());
        assertNull(PlayerActivity.of(ALEX, 1100 + STALE + 1, STALE), "after a while without one, they've stopped");
    }

    @Test
    void whatTheyDidLastCounts() {
        breaks(Activity.CHOPPING, 5, 1000);
        breaks(Activity.MINING, 3, 1200);
        assertEquals(Activity.MINING, PlayerActivity.of(ALEX, 1300, STALE).activity());
    }

    @Test
    void aFightComesFirstAndIsSoonOver() {
        breaks(Activity.MINING, 5, 1000);
        PlayerActivity.note(ALEX, Activity.FIGHTING, BlockPos.ZERO, 1100, STALE);
        assertEquals(Activity.FIGHTING, PlayerActivity.of(ALEX, 1110, STALE).activity(), "one blow is enough");
        assertEquals(Activity.MINING, PlayerActivity.of(ALEX, 1100 + PlayerActivity.FIGHT_TICKS + 1, STALE).activity());
    }

    @Test
    void knowsTheBlocks(MinecraftServer server) {
        // Block tags are only filled in once a game has started.
        assertEquals(Activity.CHOPPING, PlayerActivity.activityOf(Blocks.BIRCH_LOG.defaultBlockState()));
        assertEquals(Activity.MINING, PlayerActivity.activityOf(Blocks.DEEPSLATE.defaultBlockState()));
        assertEquals(Activity.MINING, PlayerActivity.activityOf(Blocks.IRON_ORE.defaultBlockState()));
        assertEquals(Activity.FARMING, PlayerActivity.activityOf(Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7)));
        assertNull(PlayerActivity.activityOf(Blocks.WHEAT.defaultBlockState()), "trampling seedlings isn't farming");
        assertNull(PlayerActivity.activityOf(Blocks.DIRT.defaultBlockState()));
    }
}
