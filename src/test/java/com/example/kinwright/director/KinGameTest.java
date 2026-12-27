package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.kinwright.TestWorld;
import com.example.kinwright.achieve.Achievement;
import com.example.kinwright.achieve.Achievements;
import com.example.kinwright.achieve.Counter;
import com.example.kinwright.chunk.KinChunks;
import com.example.kinwright.kin.KinData;
import com.example.kinwright.kin.KinFile;
import com.example.kinwright.kin.KinRecord;
import com.example.kinwright.kin.KinSettings;
import com.example.kinwright.link.Territory;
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
        Achievements.use(List.of(), false); // only the tests about them have any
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
        Achievements.use(List.of(), false);
        Territory.Holder.testing = null;
    }

    /** Worldwright, made up: who owns which land is a rule, and so is where it's fought over. */
    private static final class Land implements Territory {
        java.util.function.Function<BlockPos, String> owners = pos -> null;
        java.util.function.Predicate<BlockPos> fighting = pos -> false;
        final List<String> influence = new ArrayList<>();

        @Override public String owner(Level level, BlockPos pos) { return owners.apply(pos); }
        @Override public boolean contested(Level level, BlockPos pos) { return fighting.test(pos); }
        @Override public String pledgeOf(net.minecraft.world.entity.player.Player player) { return null; }
        @Override public boolean factionExists(Level level, String faction) { return true; }
        @Override public String addInfluence(Level level, BlockPos pos, String faction, float amount) {
            influence.add(faction + " +" + amount + " at " + pos.toShortString());
            return null;
        }
    }

    @Test
    void defendsItsHomeWhenTheLandIsFoughtOver() {
        BlockPos base = new BlockPos(-8, -60, 72);
        kin(0, 0.5, 0.5);
        Land land = new Land();
        land.owners = pos -> "townsfolk";
        Territory.Holder.testing = land;
        Rules.testing = FAST;
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(100, () -> PlayerDirector.brainOf(npc) != null && "townsfolk".equals(PlayerDirector.brainOf(npc).faction())),
                "it sides with whoever owns its home");
        assertNotEquals(Phase.DEFEND, PlayerDirector.brainOf(npc).phase());
        land.fighting = pos -> pos.distManhattan(base) < 32;
        assertTrue(game.waitFor(100, () -> PlayerDirector.brainOf(npc).phase() == Phase.DEFEND), "a raid: it defends its home. It thinks: "
                + game.call(level -> PlayerDirector.brainOf(npc).lastOptions()));
        assertTrue((boolean) game.call(level -> npc.role() instanceof com.example.mobwright.npc.Role.Guard), "as a guard");
        assertEquals(1L, (long) game.call(level -> KinData.of(level.getServer()).get(npc.getUUID()).counts.get(Counter.DEFENDED)));
        land.fighting = pos -> false;
        assertTrue(game.waitFor(100, () -> PlayerDirector.brainOf(npc).phase() != Phase.DEFEND), "and when it's over, it stops");
        assertFalse((boolean) game.call(level -> npc.role() instanceof com.example.mobwright.npc.Role.Guard));
    }

    @Test
    void doesntGatherOnAnotherFactionsLand() {
        BlockPos base = new BlockPos(-8, -60, -8);
        BlockPos chest = base.offset(2, 0, 0);
        BlockPos foot = base.offset(12, 0, -4);
        kin(4, 1, 0);
        Land land = new Land();
        // Only its home is town land: every tree in the test world is on bandit land.
        land.owners = pos -> pos.distManhattan(base) <= 5 ? "townsfolk" : "bandits";
        Territory.Holder.testing = land;
        Rules.testing = FAST;
        game.run(level -> {
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            tree(level, foot);
        });
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(100, () -> PlayerDirector.brainOf(npc) != null && PlayerDirector.brainOf(npc).lastOptions().stream()
                .anyMatch(option -> option.why().contains("on another faction's land"))), "the only tree is on bandit land. It thinks: "
                + game.call(level -> PlayerDirector.brainOf(npc).lastOptions()));
        assertNotEquals(Option.Kind.GATHER, PlayerDirector.brainOf(npc).goal().kind());
        land.owners = pos -> "townsfolk"; // the townsfolk took it
        game.run(level -> PlayerDirector.brainOf(npc).forgetSites());
        assertTrue(game.waitFor(200, () -> PlayerDirector.brainOf(npc).goal().kind() == Option.Kind.GATHER), "now it goes");
        game.run(level -> level.setBlock(foot.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2));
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

    private static void builder(String building, boolean materials) {
        Map<Supply, Integer> wants = new EnumMap<>(Supply.class);
        for (Supply supply : Supply.values()) wants.put(supply, 0);
        KinFile.use(Map.of("settler", new KinSettings(1.0, 0.0, wants, List.of(new KinSettings.BuildPlan(building, 0, materials)))));
    }

    /**
     * Saves a little building of 3 by 3: a floor of planks, with these blocks on top of it in the corners. It's made out
     * of the way, and taken down again.
     */
    private void saveBuilding(String name, net.minecraft.world.level.block.Block... corners) {
        game.run(level -> {
            BlockPos from = new BlockPos(-14, -61, -14);
            for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) level.setBlock(from.offset(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            BlockPos[] spots = {from.offset(0, 1, 0), from.offset(2, 1, 0), from.offset(0, 1, 2), from.offset(2, 1, 2)};
            for (int i = 0; i < corners.length; i++) level.setBlock(spots[i], corners[i].defaultBlockState(), 2);
            try {
                com.example.mobwright.work.Buildings.save(level, name, net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(from, from.offset(2, 1, 2)));
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 3; z++) {
                    level.setBlock(from.offset(x, 0, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    level.setBlock(from.offset(x, 1, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        });
    }

    private KinRecord.Built built(NpcEntity npc, String building) {
        KinRecord record = KinData.of(game.server()).get(npc.getUUID());
        return record == null ? null : record.builds.get(KinRecord.buildKey(0, building));
    }

    @Test
    void earnsAnAchievement() {
        BlockPos base = new BlockPos(-8, -60, 40);
        BlockPos chest = base.offset(2, 0, 0);
        kin(2, 1, 0);
        Achievements.use(List.of(new Achievement("kin_test_timber", "Test Timber", "Gather 3 logs", Counter.WOOD, 3),
                new Achievement("kin_test_home", "Test Home", "Finish a building", Counter.BUILT, 1)), true);
        Rules.testing = FAST;
        game.run(level -> {
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            tree(level, base.offset(-6, 0, 0));
        });
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(4000, () -> {
                    KinRecord record = KinData.of(game.server()).get(npc.getUUID());
                    return record != null && record.earned.containsKey("kin_test_timber");
                }), "it gathers enough logs for it. It is: " + game.call(level -> npc.worker().status()));
        KinRecord record = game.call(level -> KinData.of(level.getServer()).get(npc.getUUID()));
        assertFalse(record.earned.containsKey("kin_test_home"));
        // The next one, as the director sees it.
        assertTrue(PlayerDirector.brainOf(npc).lastOptions().stream().anyMatch(option -> option.why().contains("'Test Home'"))
                        || Achievements.next(record).containsKey(Counter.BUILT), "and it knows what's next");
    }

    @Test
    void putsUpABuildingForFree() {
        BlockPos base = new BlockPos(36, -60, 24);
        saveBuilding("kin_free_hut", Blocks.OAK_LOG, Blocks.OAK_LOG, Blocks.OAK_LOG, Blocks.OAK_LOG);
        builder("kin_free_hut", false);
        Land land = new Land();
        land.owners = pos -> "townsfolk";
        Territory.Holder.testing = land;
        Rules.testing = FAST;
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(200, () -> PlayerDirector.brainOf(npc) != null && PlayerDirector.brainOf(npc).goal().kind() == Option.Kind.BUILD),
                "it decides to build. It thinks: " + game.call(level -> PlayerDirector.brainOf(npc).lastOptions()));
        KinRecord.Built started = game.call(level -> built(npc, "kin_free_hut"));
        assertNotNull(started, "it picked a place");
        assertTrue(started.center().distManhattan(new BlockPos(base.getX(), -61, base.getZ())) <= 2 * (Builds.RANGE + 1));
        assertEquals(-61, started.center().getY(), "on the ground, so its floor is the ground");
        assertTrue(Math.abs(started.center().getX() - base.getX()) > 2 || Math.abs(started.center().getZ() - base.getZ()) > 2, "not where it lives");
        assertTrue(game.waitFor(3000, () -> built(npc, "kin_free_hut").finished()),
                "it builds it. It is: " + game.call(level -> npc.worker().status()));
        game.run(level -> {
            BlockPos center = started.center();
            assertTrue(level.getBlockState(center).is(Blocks.OAK_PLANKS), "the floor is there");
            assertTrue(level.getBlockState(center.offset(-1, 1, -1)).is(Blocks.OAK_LOG), "and the corners");
            assertTrue(level.getBlockState(center.offset(1, 1, 1)).is(Blocks.OAK_LOG));
        });
        assertTrue(game.waitFor(200, () -> PlayerDirector.brainOf(npc).goal().kind() != Option.Kind.BUILD), "and then it's done with it");
        assertEquals(1L, (long) game.call(level -> KinData.of(level.getServer()).get(npc.getUUID()).counts.get(Counter.BUILT)), "one building finished");
        assertEquals(List.of("townsfolk +25.0 at " + started.center().toShortString()), land.influence, "which makes the land more theirs");
    }

    @Test
    void craftsWhatItBuildsWith() {
        BlockPos base = new BlockPos(36, -60, 60);
        BlockPos chest = base.offset(2, 0, 0);
        saveBuilding("kin_stair_hut", Blocks.OAK_STAIRS, Blocks.OAK_STAIRS);
        builder("kin_stair_hut", true);
        Rules.testing = FAST;
        game.run(level -> {
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            ((Container) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.OAK_LOG, 8));
        });
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(3000, () -> built(npc, "kin_stair_hut") != null && built(npc, "kin_stair_hut").finished()),
                "it makes planks and stairs from the logs, and builds with them. It is: " + game.call(level -> npc.worker().status())
                        + ". It thinks: " + game.call(level -> PlayerDirector.brainOf(npc).lastOptions()));
        BlockPos center = game.call(level -> built(npc, "kin_stair_hut").center());
        game.run(level -> {
            assertTrue(level.getBlockState(center).is(Blocks.OAK_PLANKS));
            assertTrue(level.getBlockState(center.offset(-1, 1, -1)).is(Blocks.OAK_STAIRS), "stairs in the corners");
            // 9 planks and 2 stairs (6 planks, which make 4) is 15 planks: 4 logs.
            assertEquals(4, count((Container) level.getBlockEntity(chest), Items.OAK_LOG), "it used what it needed, no more");
            // Everything a recipe gives counts: four stairs from one go, and planks for the floor.
            long crafted = KinData.of(level.getServer()).get(npc.getUUID()).counts.getOrDefault(Counter.CRAFTED, 0L);
            assertTrue(crafted >= 4, "it counted what it crafted: " + crafted);
        });
    }

    @Test
    void getsTheRightKindOfWood() {
        BlockPos base = new BlockPos(40, -60, -8);
        BlockPos chest = base.offset(2, 0, 0);
        saveBuilding("kin_oak_hut");
        builder("kin_oak_hut", true);
        Rules.testing = FAST;
        game.run(level -> {
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            ((Container) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.SPRUCE_LOG, 8));
            tree(level, base.offset(-12, 0, 6));
        });
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(400, () -> PlayerDirector.brainOf(npc) != null && PlayerDirector.brainOf(npc).goal().kind() == Option.Kind.GATHER),
                "spruce logs don't make oak planks, so it goes for oak. It thinks: " + game.call(level -> PlayerDirector.brainOf(npc).lastOptions()));
        assertTrue(game.waitFor(4000, () -> built(npc, "kin_oak_hut") != null && built(npc, "kin_oak_hut").finished()),
                "and builds with it. It is: " + game.call(level -> npc.worker().status()) + ". It thinks: "
                        + game.call(level -> PlayerDirector.brainOf(npc).lastOptions()));
        game.run(level -> assertEquals(8, count((Container) level.getBlockEntity(chest), Items.SPRUCE_LOG), "the spruce is still there"));
    }

    @Test
    void asksForWhatItCantMake() {
        BlockPos base = new BlockPos(36, -60, 96);
        BlockPos chest = base.offset(2, 0, 0);
        saveBuilding("kin_glass_hut", Blocks.GLASS);
        builder("kin_glass_hut", true);
        Rules.testing = FAST;
        game.run(level -> {
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            ((Container) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.OAK_LOG, 4));
        });
        NpcEntity npc = place(base);
        assertTrue(game.waitFor(3000, () -> PlayerDirector.brainOf(npc) != null && PlayerDirector.brainOf(npc).buildWaitWhy.contains("Glass")),
                "it builds what it can, then asks for glass. It is: " + game.call(level -> npc.worker().status() + ", " + PlayerDirector.brainOf(npc).phase()
                        + ", " + built(npc, "kin_glass_hut") + ", task " + Builds.task(level, built(npc, "kin_glass_hut"))
                        + ". It thinks: " + PlayerDirector.brainOf(npc).lastOptions()));
        KinRecord.Built waiting = game.call(level -> built(npc, "kin_glass_hut"));
        assertFalse(waiting.finished());
        game.run(level -> assertTrue(level.getBlockState(waiting.center()).is(Blocks.OAK_PLANKS), "the floor is done"));
        game.run(level -> {
            ((Container) level.getBlockEntity(chest)).setItem(1, new ItemStack(Items.GLASS));
            PlayerDirector.brainOf(npc).buildWaitUntil.clear(); // instead of waiting two minutes to look again
        });
        assertTrue(game.waitFor(2000, () -> built(npc, "kin_glass_hut").finished()), "someone brought glass, so it finishes");
        game.run(level -> assertTrue(level.getBlockState(waiting.center().offset(-1, 1, -1)).is(Blocks.GLASS)));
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
        KinRecord record = game.call(level -> KinData.of(level.getServer()).get(npc.getUUID()));
        assertTrue(record.counts.getOrDefault(Counter.WOOD, 0L) >= 4, "it counted the logs: " + record.counts);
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
        // It may already be off to the tree: helpers work within 12 blocks of the player.
        double apart = game.call(level -> (double) npc.distanceTo(alex));
        assertTrue(apart <= 13, "beside them, but " + apart + " blocks away");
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
