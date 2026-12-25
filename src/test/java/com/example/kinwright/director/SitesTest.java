package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.kinwright.TestWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.*;

/** Finding places to gather, with trees the game grows itself. */
@ExtendWith(EphemeralTestServerProvider.class)
class SitesTest {
    private static String column(ServerLevel level, BlockPos foot) {
        StringBuilder text = new StringBuilder();
        for (int y = 0; y < 9; y++) text.append(y).append('=').append(level.getBlockState(foot.above(y)).getBlock().getDescriptionId().replace("block.minecraft.", "")).append(' ');
        text.append(" top=").append(level.getChunkAt(foot).getHeight(Heightmap.Types.MOTION_BLOCKING, foot.getX(), foot.getZ()));
        text.append(" noLeaves=").append(level.getChunkAt(foot).getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, foot.getX(), foot.getZ()));
        return text.toString();
    }

    @Test
    void looksAgainEveryMinute() {
        Brain brain = new Brain();
        int[] looked = {0};
        java.util.function.Supplier<Sites.Site> look = () -> {
            looked[0]++;
            return Sites.Site.none("nothing");
        };
        brain.site(Supply.WOOD, 0, look);
        brain.site(Supply.WOOD, 100, look);
        assertEquals(1, looked[0], "it remembers for a while");
        brain.site(Supply.WOOD, 100 + 60 * 20 + 1, look);
        assertEquals(2, looked[0], "and then looks again, so it sees trees that grew since");
        brain.forgetSites();
        brain.site(Supply.WOOD, 100 + 60 * 20 + 2, look);
        assertEquals(3, looked[0]);
    }

    @Test
    void findsTreesTheGameGrew(MinecraftServer server) {
        TestWorld game = new TestWorld(server);
        BlockPos base = new BlockPos(200, -60, 200);
        game.run(level -> {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    level.setChunkForced((base.getX() >> 4) + x, (base.getZ() >> 4) + z, true);
                    level.getChunk((base.getX() >> 4) + x, (base.getZ() >> 4) + z); // loads it now, not a few ticks later
                }
            }
        });
        game.ticks(2);
        game.run(level -> {
            assertTrue(Sites.find(level, Supply.WOOD, base, 64).pos() == null, "no trees yet");
            BlockPos foot = base.offset(10, 0, 3);
            var oak = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(TreeFeatures.OAK).value();
            assertTrue(oak.place(level, level.getChunkSource().getGenerator(), level.random, foot), "the oak grew");
            assertTrue(level.getBlockState(foot).is(BlockTags.LOGS), column(level, foot));
            Sites.Site site = Sites.find(level, Supply.WOOD, base, 64);
            assertNotNull(site.pos(), site.whyNot() + ". The trunk: " + column(level, foot) + ". Its chunk is loaded: "
                    + (level.getChunkSource().getChunkNow(foot.getX() >> 4, foot.getZ() >> 4) != null) + ", trunk check: " + Sites.trunkAt(level.getChunkAt(foot), foot.getX() & 15, foot.getZ() & 15)
                    + ", below: " + level.getBlockState(foot.below()) + ", sides: " + java.util.Arrays.stream(net.minecraft.core.Direction.values()).map(side -> level.getBlockState(foot.relative(side)).getBlock().getDescriptionId()).toList());
            assertTrue(site.pos().distManhattan(foot) <= 3, site.pos() + " is beside the tree at " + foot);
            Sites.Site spruce = Sites.find(level, Supply.WOOD, base, 64, Blocks.SPRUCE_LOG);
            assertNull(spruce.pos(), "an oak is no good for spruce planks");
            assertEquals("there are no spruce log trees nearby", spruce.whyNot());
            assertNotNull(Sites.find(level, Supply.WOOD, base, 64, Blocks.OAK_LOG).pos());
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) level.setChunkForced((base.getX() >> 4) + x, (base.getZ() >> 4) + z, false);
            level.setBlock(foot.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        });
    }
}
