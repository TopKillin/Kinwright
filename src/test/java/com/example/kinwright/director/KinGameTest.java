package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.kinwright.TestWorld;
import com.example.kinwright.chunk.KinChunks;
import com.example.kinwright.kin.KinData;
import com.example.kinwright.kin.KinFile;
import com.example.kinwright.kin.KinRecord;
import com.example.kinwright.kin.KinSettings;
import com.example.mobwright.mob.Mobs;
import com.example.mobwright.npc.NpcEntity;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Kin in a running game, with real Mobwright NPCs. The test world is flat: the grass is at y -61. */
@ExtendWith(EphemeralTestServerProvider.class)
class KinGameTest {
    /** Thinks twice a second, so the tests don't wait long. */
    private static final Rules FAST = new Rules(true, 10, 12, 64, 6000, 20 * 60 * 20, 0.5, 6000, 96, true, 1, 5, true);

    @TempDir
    Path folder;
    private TestWorld game;

    @BeforeEach
    void setUp(MinecraftServer server) throws Exception {
        game = new TestWorld(server);
        Files.createDirectories(folder.resolve("npcs"));
        Files.writeString(folder.resolve("npcs/test.yml"), "settler:\n  name: Sam\n  health: 40\n"
                + "porter:\n  name: Pip\n  role: { type: worker, jobs: [] }\n");
        game.run(level -> {
            Mobs.reload(server, folder);
            for (int x = -1; x <= 2; x++) for (int z = -1; z <= 6; z++) level.setChunkForced(x, z, true);
        });
        PlayerDirector.countFakePlayers = true;
    }

    @AfterEach
    void cleanUp() {
        game.run(level -> {
            List<Entity> all = new ArrayList<>();
            level.getAllEntities().forEach(all::add);
            all.forEach(Entity::discard);
        });
        game.ticks(2);
        Rules.testing = null;
        PlayerDirector.countFakePlayers = false;
        KinFile.use(Map.of());
    }

    private static void kin(int wood, double diligent, double caring) { kin("settler", wood, diligent, caring); }

    private static void kin(String id, int wood, double diligent, double caring) {
        Map<com.example.kinwright.director.Supply, Integer> wants = new EnumMap<>(Supply.class);
        wants.put(Supply.WOOD, wood);
        wants.put(Supply.STONE, 0);
        wants.put(Supply.FOOD, 0);
        KinFile.use(Map.of(id, new KinSettings(diligent, caring, wants)));
    }

    private NpcEntity place(BlockPos at) { return place("settler", at); }

    private NpcEntity place(String id, BlockPos at) {
        NpcEntity npc = game.call(level -> NpcEntity.place(level, Mobs.npcs().get(id), Vec3.atBottomCenterOf(at), 0));
        assertNotNull(npc);
        game.ticks(2);
        return npc;
    }

    /** An oak with leaves that grew by themselves, standing on the grass. */
    private static void tree(ServerLevel level, BlockPos foot) {
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false).setValue(LeavesBlock.DISTANCE, 1);
        for (int y = 0; y < 5; y++) level.setBlock(foot.above(y), Blocks.OAK_LOG.defaultBlockState(), 2);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                for (int y = 4; y <= 5; y++) if (x != 0 || z != 0 || y == 5) level.setBlock(foot.offset(x, y, z), leaves, 2);
            }
        }
    }

    private static int count(Container chest, net.minecraft.world.item.Item item) {
        int count = 0;
        for (int i = 0; i < chest.getContainerSize(); i++) if (chest.getItem(i).is(item)) count += chest.getItem(i).getCount();
        return count;
    }

    @Test
    void cutsWoodAndBringsItHome() {
        BlockPos base = new BlockPos(8, -60, 8);
        BlockPos chest = base.offset(2, 0, 0);
        BlockPos foot = new BlockPos(24, -60, 8);
        kin(4, 1, 0);
        Rules.testing = FAST;
        game.run(level -> {
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            tree(level, foot);
        });
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(200, () -> PlayerDirector.brainOf(npc) != null && PlayerDirector.brainOf(npc).goal().kind() == Option.Kind.GATHER),
                "it decides to get wood");
        assertEquals(Supply.WOOD, PlayerDirector.brainOf(npc).goal().supply());
        // waitFor already runs this on the game's thread, so no game.call inside.
        assertTrue(game.waitFor(4000, () -> count((Container) game.server().overworld().getBlockEntity(chest), Items.OAK_LOG) >= 4),
                "the logs end up in the chest at home. It is: " + game.call(level -> npc.worker().status()));
        game.run(level -> assertFalse(level.getBlockState(foot).is(Blocks.OAK_LOG), "the tree is gone"));
        assertTrue(game.waitFor(400, () -> PlayerDirector.brainOf(npc).phase() == Phase.NONE), "and then it rests");
        assertEquals("idle", PlayerDirector.brainOf(npc).goal().key(), "the chest is full enough now");
    }

    @Test
    void bringsFoodToAHurtPlayer() {
        BlockPos base = new BlockPos(8, -60, 72);
        // A worker by its file, so it carries things even before the director gives it anything to do.
        kin("porter", 0, 0.5, 1);
        Rules.testing = FAST;
        NpcEntity npc = place("porter", base);
        game.run(level -> npc.worker().bags().addItem(new ItemStack(Items.BREAD, 5)));
        FakePlayer alex = game.call(level -> {
            FakePlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "Alex"));
            player.moveTo(base.getX() + 12.5, base.getY(), base.getZ() + 0.5);
            level.addNewPlayer(player);
            player.setHealth(4);
            return player;
        });
        assertTrue(game.waitFor(1200, () -> alex.getInventory().countItem(Items.BREAD) > 0),
                "it walks over and hands over some bread. It is: " + game.call(level -> npc.worker().status()));
        double apart = game.call(level -> (double) npc.distanceTo(alex));
        assertTrue(apart < 6, "it came over to them, but is " + apart + " blocks away");
        KinRecord record = game.call(level -> KinData.of(level.getServer()).get(npc.getUUID()));
        assertTrue(record.lastVisit.containsKey(alex.getUUID()));
        assertTrue(game.waitFor(1200, () -> PlayerDirector.brainOf(npc).phase() == Phase.NONE), "then it goes home");
        assertTrue(game.call(level -> npc.blockPosition().distManhattan(base)) <= 4);
        assertEquals("idle", PlayerDirector.brainOf(npc).goal().key(), "and doesn't go straight back");
    }

    @Test
    void busyKinKeepTheirChunksLoaded() {
        // No thinking here: the test chooses who may load chunks.
        Rules rules = FAST.withChunks(true, 1, 1, true);
        Rules.testing = new Rules(false, 10, 12, 64, 6000, 24000, 0.5, 6000, 96, true, 1, 1, true);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        BlockPos far = new BlockPos(1000, -60, 1000);
        KinRecord one = new KinRecord(first, "settler", Level.OVERWORLD, far, far, 0);
        KinRecord two = new KinRecord(second, "settler", Level.OVERWORLD, far.offset(500, 0, 0), far, 0);
        game.run(level -> {
            KinData.of(level.getServer()).add(one);
            KinData.of(level.getServer()).add(two);
            KinChunks.choose(List.of(first, second), rules, true);
            KinChunks.update(level.getServer(), rules);
        });
        assertEquals(9, one.chunks.size(), "a 3x3 square");
        assertEquals(0, two.chunks.size(), "only one may");
        game.ticks(5);
        game.run(level -> assertNotNull(level.getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4), "it's loaded"));

        game.run(level -> {
            one.pos = far.offset(100, 0, 0);
            KinChunks.update(level.getServer(), rules);
        });
        assertTrue(one.chunks.contains(ChunkPos.asLong((far.getX() + 100) >> 4, far.getZ() >> 4)), "the square moves along");
        assertFalse(one.chunks.contains(ChunkPos.asLong(far.getX() >> 4, far.getZ() >> 4)));

        game.run(level -> {
            KinChunks.choose(List.of(first), rules.withChunks(true, 1, 5, false), false);
            KinChunks.update(level.getServer(), rules);
        });
        assertEquals(0, one.chunks.size(), "nobody is online, so it rests");

        game.run(level -> {
            KinChunks.release(level.getServer(), one);
            KinData.of(level.getServer()).remove(first);
            KinData.of(level.getServer()).remove(second);
        });
    }
}
