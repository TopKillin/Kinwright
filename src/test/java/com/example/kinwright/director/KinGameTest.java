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
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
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
    private static final Rules FAST = new Rules(true, 10, 12, 64, 6000, 20 * 60 * 20, 0.5, 6000, 96, true, 1, 5, true,
            true, 48, 600, 6000);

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
        assertTrue(apart < 6, "it came over to them, but is " + apart + " blocks away, at " + npc.position() + ", and they at " + alex.position()
                + ". It is " + PlayerDirector.brainOf(npc).goal().label() + ", " + PlayerDirector.brainOf(npc).phase());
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
        Rules.testing = new Rules(false, 10, 12, 64, 6000, 24000, 0.5, 6000, 96, true, 1, 1, true, true, 48, 600, 6000);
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

    // ------------------------------------------------------------------ helping players

    private FakePlayer player(String name, BlockPos at) {
        return game.call(level -> {
            FakePlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), name));
            player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            level.addNewPlayer(player);
            return player;
        });
    }

    private void chops(FakePlayer player, BlockPos log) {
        game.run(level -> {
            for (int i = 0; i < PlayerActivity.IN_A_ROW; i++) PlayerActivity.note(player.getUUID(), Activity.CHOPPING, log, level.getGameTime(), 600);
        });
    }

    @Test
    void helpsAPlayerWhoIsChopping() {
        BlockPos base = new BlockPos(8, -60, 40);
        kin(0, 0.5, 1); // needs no wood of its own
        Rules.testing = FAST;
        game.run(level -> level.setBlock(base.offset(2, 0, 0), Blocks.CHEST.defaultBlockState(), 2)); // somewhere to put it away
        NpcEntity npc = place(base);
        BlockPos spot = base.offset(16, 0, 0);
        FakePlayer alex = player("Alex", spot);
        BlockPos tree = spot.offset(4, 0, 3);
        game.run(level -> tree(level, tree));
        chops(alex, spot.offset(-3, 0, 0));
        assertTrue(game.waitFor(600, () -> PlayerDirector.brainOf(npc).phase() == Phase.HELP),
                "it comes over to help. It is: " + game.call(level -> PlayerDirector.brainOf(npc).goal().label() + ", " + PlayerDirector.brainOf(npc).phase()));
        assertEquals("help:" + alex.getUUID() + ":chopping", PlayerDirector.brainOf(npc).goal().key());
        assertTrue(game.call(level -> (double) npc.distanceTo(alex)) < 8, "beside them");
        // A lumberjack plants a sapling where the trunk stood.
        assertTrue(game.waitFor(1200, () -> !game.server().overworld().getBlockState(tree).is(BlockTags.LOGS)),
                "and fells the tree next to them. It is: " + game.call(level -> npc.worker().status()));

        // Alex stops: after a while it goes home.
        PlayerActivity.forget(alex.getUUID());
        assertTrue(game.waitFor(600, () -> PlayerDirector.brainOf(npc).goal().kind() != Option.Kind.HELP), "it stops helping");
        assertTrue(game.waitFor(1200, () -> PlayerDirector.brainOf(npc).phase() == Phase.NONE), "and goes home");
        assertTrue(game.call(level -> npc.blockPosition().distManhattan(base)) <= 4);
    }

    @Test
    void leavesAPlayerAloneWhoSaidNo() {
        BlockPos base = new BlockPos(8, -60, 56);
        kin(0, 0.5, 1);
        Rules.testing = FAST;
        NpcEntity npc = place(base);
        FakePlayer alex = player("Alex", base.offset(10, 0, 0));
        game.run(level -> KinData.of(level.getServer()).setWantsHelp(alex.getUUID(), false));
        chops(alex, base.offset(10, 0, 2));
        game.ticks(60);
        assertNotEquals(Option.Kind.HELP, PlayerDirector.brainOf(npc).goal().kind());
        game.run(level -> KinData.of(level.getServer()).setWantsHelp(alex.getUUID(), true));
        assertTrue(game.waitFor(100, () -> PlayerDirector.brainOf(npc).goal().kind() == Option.Kind.HELP), "until they say yes again");
    }

    @Test
    void comesAlongWhenAsked() {
        BlockPos base = new BlockPos(8, -60, 88);
        kin(0, 0, 0); // even one that doesn't care much comes when asked
        Rules.testing = FAST;
        NpcEntity npc = place(base);
        FakePlayer alex = player("Alex", base.offset(5, 0, 0));
        assertTrue((boolean) game.call(level -> PlayerDirector.askAlong(npc, alex)));
        game.ticks(4);
        assertTrue((boolean) game.call(level -> PlayerDirector.askAlong(npc, alex)), "holding the button clicks again");
        assertTrue(game.waitFor(200, () -> PlayerDirector.brainOf(npc).phase() == Phase.FOLLOW),
                "it comes along. It is: " + PlayerDirector.brainOf(npc).goal().label() + ", " + PlayerDirector.brainOf(npc).phase());
        game.run(level -> alex.teleportTo(base.getX() + 25.5, base.getY(), base.getZ() + 10.5));
        assertTrue(game.waitFor(600, () -> npc.distanceTo(alex) < 6), "and follows them");

        // Asking again lets it go.
        assertTrue((boolean) game.call(level -> PlayerDirector.askAlong(npc, alex)));
        assertNotEquals(Option.Kind.HELP, PlayerDirector.brainOf(npc).goal().kind());
        assertTrue(game.waitFor(1200, () -> PlayerDirector.brainOf(npc).phase() == Phase.NONE), "and it goes home");
    }

    @Test
    void stepsIntoAFight() {
        BlockPos base = new BlockPos(-8, -60, 100);
        kin(0, 0.5, 1);
        Rules.testing = FAST;
        NpcEntity npc = place(base);
        FakePlayer alex = player("Alex", base.offset(10, 0, 0));
        Zombie zombie = game.call(level -> {
            Zombie mob = EntityType.ZOMBIE.create(level);
            mob.moveTo(base.getX() + 13.5, base.getY(), base.getZ() + 0.5);
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET)); // no burning in the sun
            level.addFreshEntity(mob);
            PlayerActivity.note(alex.getUUID(), Activity.FIGHTING, mob.blockPosition(), level.getGameTime(), 600);
            return mob;
        });
        assertTrue(game.waitFor(400, () -> PlayerDirector.brainOf(npc).phase() == Phase.HELP),
                "it comes to help. It is: " + PlayerDirector.brainOf(npc).goal().label() + ", " + PlayerDirector.brainOf(npc).phase());
        assertTrue(game.waitFor(400, () -> npc.getTarget() == zombie || !zombie.isAlive()), "and goes for the zombie");

        // Badly hurt, it gets out of there.
        game.run(level -> npc.setHealth(npc.getMaxHealth() * 0.2f));
        assertTrue(game.waitFor(100, () -> PlayerDirector.brainOf(npc).phase() == Phase.RETURN), "and backs off when it's badly hurt");
        game.ticks(40);
        assertNotEquals("help:" + alex.getUUID() + ":fighting", PlayerDirector.brainOf(npc).goal().key(), "and doesn't go back in");
    }
}
