package com.example.kinwright.director;

import com.example.kinwright.KinwrightMod;
import com.example.kinwright.Rules;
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
import com.example.mobwright.npc.Role;
import com.example.mobwright.work.BuildTask;
import com.example.mobwright.work.Job;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.world.entity.monster.Enemy;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * The player director: every few seconds each kin weighs what it could do ({@link Scoring}), the work is shared out, and
 * each one carries out its part. Gathering uses Mobwright's own jobs (lumberjack, miner, farmer) at the place it picked;
 * walking there and back, and visiting players, is {@link DirectorGoal}.
 */
@EventBusSubscriber(modid = KinwrightMod.MODID)
public final class PlayerDirector {
    /** How close a kin has to be to a player to count as having seen them. */
    private static final double SEES = 16;
    /** Kin closer than this to a player don't need chunks of their own: the player's are loaded. */
    private static final double NEAR_PLAYER = 64;
    private static final int DELIVER_TICKS = 60 * 20;
    /** After waking up to find nothing to do, it sleeps this long before it's woken to gather again. */
    private static final int SLEEP_TICKS = 2 * 60 * 20;
    private static final int MOST_PER_TRIP = 64;
    /** After a trip that found nothing, it leaves that supply alone this long. */
    private static final int EMPTY_TRIP_TICKS = 3 * 60 * 20;
    /** How far from the player a helper works or guards. */
    private static final int HELP_RANGE = 12;
    /** A helper further than this from its player walks over again. */
    private static final double HELP_LEASH = 24;
    /** It says out loud that it's helping with something else at most this often, and the same thing again after {@link #SPEAK_AGAIN_TICKS}. */
    private static final int SPEAK_TICKS = 15 * 20;
    private static final int SPEAK_AGAIN_TICKS = 5 * 60 * 20;
    /** It asks for the same blocks again at most this often. */
    private static final int ASK_FOR_BLOCKS_AGAIN_TICKS = 10 * 60 * 20;
    /** How far around its home it fights when the land is fought over. */
    private static final int DEFEND_RANGE = 24;
    /** What a finished building adds to its faction's influence there, out of 100. */
    private static final float BUILT_INFLUENCE = 25;
    /** Clicks on the same kin closer together than this are one click. */
    private static final int ASK_AGAIN_TICKS = 20;

    /** For tests: NeoForge's pretend players count as players too. */
    public static boolean countFakePlayers;

    private static final Map<UUID, Brain> BRAINS = new HashMap<>();
    private static final Set<NpcEntity> WITH_GOAL = Collections.newSetFromMap(new WeakHashMap<>());

    private PlayerDirector() {}

    // ------------------------------------------------------------------ events

    @SubscribeEvent
    static void aboutToStart(ServerAboutToStartEvent event) {
        KinFile.load();
        Achievements.load();
    }

    @SubscribeEvent
    static void started(ServerStartedEvent event) { KinChunks.cleanUp(event.getServer()); }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) { BRAINS.clear(); }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.overworld() == null) return;
        Rules rules = Rules.current();
        int now = server.getTickCount();
        if (rules.enabled() && now % rules.thinkTicks() == 0) think(server, rules);
        if (now % 20 == 0) KinChunks.update(server, rules);
    }

    @SubscribeEvent
    static void joined(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof NpcEntity npc && event.getLevel() instanceof ServerLevel) adopt(npc);
    }

    @SubscribeEvent
    static void left(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof NpcEntity npc) || !(event.getLevel() instanceof ServerLevel level)) return;
        Entity.RemovalReason reason = npc.getRemovalReason();
        if (reason == null || !reason.shouldDestroy()) return; // only unloaded: it's still there
        KinData data = KinData.of(level.getServer());
        KinRecord record = data.get(npc.getUUID());
        if (record == null) return;
        KinChunks.release(level.getServer(), record);
        data.remove(npc.getUUID());
        BRAINS.remove(npc.getUUID());
    }

    // ------------------------------------------------------------------ who is kin

    /** Makes a Mobwright NPC kin if the kin file names its id. Safe to call again. */
    public static void adopt(NpcEntity npc) {
        if (!KinFile.isKin(npc.npcId()) || !(npc.level() instanceof ServerLevel level)) return;
        if (WITH_GOAL.add(npc)) npc.goals().addGoal(DirectorGoal.PRIORITY, new DirectorGoal(npc));
        KinData data = KinData.of(level.getServer());
        KinRecord record = data.get(npc.getUUID());
        if (record == null) {
            BlockPos base = npc.home() != null ? npc.home() : npc.blockPosition();
            data.add(new KinRecord(npc.getUUID(), npc.npcId(), level.dimension(), npc.blockPosition(), base, level.getServer().overworld().getGameTime()));
        } else {
            record.npcId = npc.npcId();
            record.dimension = level.dimension();
            record.pos = npc.blockPosition();
            data.setDirty();
        }
        Brain brain = BRAINS.computeIfAbsent(npc.getUUID(), id -> new Brain());
        if (!brain.seen) {
            brain.seen = true;
            // The game stopped while it was out: Mobwright saved where it was working as its home. It lives at its base.
            KinRecord kin = record(level.getServer(), npc);
            if (brain.phase == Phase.NONE && npc.home() != null && !npc.home().equals(kin.base)) npc.setHome(kin.base);
        }
        if (!record(level.getServer(), npc).chunks.isEmpty() && brain.goal.kind() == Option.Kind.IDLE) brain.woke = true;
    }

    /** After /kin reload: kin that are loaded already. */
    public static void adoptAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) if (entity instanceof NpcEntity npc) adopt(npc);
        }
    }

    private static KinRecord record(MinecraftServer server, NpcEntity npc) { return KinData.of(server).get(npc.getUUID()); }

    @Nullable
    public static Brain brainOf(NpcEntity npc) { return BRAINS.get(npc.getUUID()); }

    @Nullable
    public static Brain brainOf(UUID kin) { return BRAINS.get(kin); }

    /** The loaded NPC of this kin, or null. */
    @Nullable
    public static NpcEntity entityOf(MinecraftServer server, KinRecord record) {
        ServerLevel level = server.getLevel(record.dimension);
        return level != null && level.getEntity(record.id) instanceof NpcEntity npc ? npc : null;
    }

    // ------------------------------------------------------------------ thinking

    /** Every kin decides what to do next, and the work is shared out. */
    public static void think(MinecraftServer server, Rules rules) {
        long now = server.overworld().getGameTime();
        KinData data = KinData.of(server);
        List<ServerPlayer> online = players(server);
        boolean anyone = !online.isEmpty();
        Map<UUID, List<Option>> options = new LinkedHashMap<>();
        Map<UUID, String> names = new HashMap<>();
        for (KinRecord record : new ArrayList<>(data.all())) {
            KinSettings settings = KinFile.of(record.npcId);
            if (settings == null) {
                forget(server, record);
                continue;
            }
            ServerLevel level = server.getLevel(record.dimension);
            NpcEntity npc = entityOf(server, record);
            Brain brain = BRAINS.computeIfAbsent(record.id, id -> new Brain());
            if (level == null) continue;
            if (npc != null && (npc.isHired() || npc.definition() == null)) {
                stop(npc, record, brain, now);
                brain.lastOptions = List.of(Option.idle(1, npc.isHired() ? "it follows a player who hired it" : "its Mobwright file is gone"));
                continue;
            }
            if (!anyone && !rules.withoutPlayers()) {
                if (npc != null) stop(npc, record, brain, now);
                brain.lastOptions = List.of(Option.idle(1, "nobody is online"));
                continue;
            }
            Map<Supply, Double> needs = new EnumMap<>(Supply.class);
            Map<Supply, String> noSite = new EnumMap<>(Supply.class);
            Scoring.BuildView build = null;
            if (npc != null) {
                record.pos = npc.blockPosition();
                notice(npc, record, now);
                brain.faction = factionOf(level, record, settings);
                brain.attacked = Territory.get().contested(level, record.base);
                countGathering(npc, record, brain);
                progress(npc, record, brain, rules, now);
                Achievements.award(server, record, npc.getDisplayName());
                Map<Supply, Integer> have = Supplies.count(level, record.base, rules.chestRange(), npc.worker().bags());
                Builds.Next next = Builds.next(record, settings);
                brain.forBuild = Map.of();
                Map<Supply, Double> forBuild = Map.of();
                Block log = null;
                if (next != null) {
                    BuildLook look = lookAt(level, record, brain, next, have, stores(level, record, npc, rules), now);
                    build = look.view();
                    forBuild = look.need();
                    brain.forBuild = look.toFetch();
                    log = forBuild.getOrDefault(Supply.WOOD, 0.0) > 0 ? look.log() : null;
                }
                Block buildLog = log;
                boolean woodForItself = have.get(Supply.WOOD) < settings.wants(Supply.WOOD);
                Map<Counter, Achievements.Next> goals = Achievements.next(record);
                brain.goals = goals;
                for (Supply supply : Supply.values()) {
                    // What it keeps for itself, or what its building still takes of the right kind, whichever is more.
                    double need = Math.max(Supplies.need(have.get(supply), settings.wants(supply)), forBuild.getOrDefault(supply, 0.0));
                    needs.put(supply, need);
                    record.needs.put(supply, need);
                    if (need <= 0 && !goals.containsKey(Counter.of(supply))) continue;
                    if (brain.emptyUntil.getOrDefault(supply, Long.MIN_VALUE) > now) {
                        noSite.put(supply, "it found nothing the last time it went");
                        continue;
                    }
                    // For its building it needs the right kind of tree; for itself, any kind does.
                    Sites.Site site = brain.site(supply, now, () -> {
                        Predicate<BlockPos> ours = mayGo(level, brain.faction);
                        if (supply != Supply.WOOD || buildLog == null) return Sites.find(level, supply, record.base, rules.siteRange(), null, ours);
                        Sites.Site right = Sites.find(level, supply, record.base, rules.siteRange(), buildLog, ours);
                        return right.pos() == null && woodForItself ? Sites.find(level, supply, record.base, rules.siteRange(), null, ours) : right;
                    });
                    if (site.pos() == null) noSite.put(supply, site.whyNot());
                }
            } else if (now >= brain.noWakeUntil) {
                // Asleep: what it was missing last time is a reason to wake it up and look.
                record.needs.forEach((supply, need) -> needs.put(supply, need * 0.8));
            }
            if (brain.invitedBy != null && brain.invitedBy(now) == null) {
                brain.invitedBy = null;
                if (npc != null) Lines.say(npc, "I'll get back to my own work now.");
            }
            List<Scoring.PlayerView> players = new ArrayList<>();
            Vec3 at = npc != null ? npc.position() : Vec3.atCenterOf(record.pos);
            for (ServerPlayer player : online) {
                PlayerActivity.Doing doing = PlayerActivity.of(player.getUUID(), now, rules.helpStaleTicks());
                String pledge = brain.faction == null ? null : Territory.get().pledgeOf(player);
                players.add(new Scoring.PlayerView(player.getUUID(), player.getGameProfile().getName(), player.level() == level,
                        player.getHealth() / player.getMaxHealth(), PlayerNews.diedAt(player.getUUID()), !player.isSpectator(),
                        doing == null ? null : doing.activity(), Math.sqrt(player.distanceToSqr(at)), data.wantsHelp(player.getUUID()),
                        pledge != null && !pledge.equals(brain.faction)));
            }
            KinSettings.Traits traits = settings.traits(record.id);
            String current = brain.goal.kind() == Option.Kind.IDLE ? null : brain.goal.key();
            List<Option> list = Scoring.options(record, traits, needs, noSite, players, now, rules, current, brain.invitedBy(now), build, brain.goals,
                    npc != null && brain.attacked ? "its home is being fought over" : null);
            if (npc != null) list = Scoring.tooHurtToFight(list, npc.getHealth() / npc.getMaxHealth());
            brain.lastOptions = list;
            options.put(record.id, list);
            names.put(record.id, npc != null ? npc.getDisplayName().getString() : record.npcId);
        }

        Map<UUID, Option> chosen = Scoring.share(options, names);
        List<UUID> busy = new ArrayList<>();
        Map<UUID, Double> farFromPlayers = new HashMap<>();
        for (Map.Entry<UUID, Option> each : chosen.entrySet()) {
            KinRecord record = data.get(each.getKey());
            Brain brain = BRAINS.get(each.getKey());
            Option pick = each.getValue();
            NpcEntity npc = entityOf(server, record);
            if (npc == null) {
                if (pick.kind() != Option.Kind.IDLE) {
                    record.doing = "Asleep, about to wake up to " + pick.label() + ".";
                    brain.woke = true;
                    busy.add(record.id);
                }
            } else {
                if (brain.woke && pick.kind() == Option.Kind.IDLE && brain.phase == Phase.NONE) brain.noWakeUntil = now + SLEEP_TICKS;
                brain.woke = false;
                if (!pick.key().equals(brain.goal.key())) start(npc, record, brain, pick, rules, now);
                else brain.goal = pick;
                record.doing = npc.worker().status();
                if (brain.goal.kind() != Option.Kind.IDLE || brain.phase != Phase.NONE) busy.add(record.id);
            }
            farFromPlayers.put(record.id, distanceToPlayers(server, record));
        }
        // Those far from every player need their own chunks most; then the most eager.
        busy.removeIf(id -> farFromPlayers.get(id) < NEAR_PLAYER);
        busy.sort(Comparator.comparingDouble((UUID id) -> -chosen.get(id).score()));
        KinChunks.choose(busy, rules, anyone);
        data.setDirty();
    }

    /** Everyone playing, in all worlds. Machines from other mods that act as players don't count. */
    static List<ServerPlayer> players(MinecraftServer server) {
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (ServerPlayer player : level.players()) if (countFakePlayers || !(player instanceof FakePlayer)) players.add(player);
        }
        return players;
    }

    private static double distanceToPlayers(MinecraftServer server, KinRecord record) {
        NpcEntity npc = entityOf(server, record);
        Vec3 at = npc != null ? npc.position() : Vec3.atCenterOf(record.pos);
        double closest = Double.MAX_VALUE;
        for (ServerPlayer player : players(server)) {
            if (player.level().dimension().equals(record.dimension)) closest = Math.min(closest, Math.sqrt(player.distanceToSqr(at)));
        }
        return closest;
    }

    /** Players close by count as seen. */
    private static void notice(NpcEntity npc, KinRecord record, long now) {
        for (ServerPlayer player : ((ServerLevel) npc.level()).players()) {
            if (!player.isSpectator() && player.distanceToSqr(npc) <= SEES * SEES) record.lastSeen.put(player.getUUID(), now);
        }
    }

    private static void forget(MinecraftServer server, KinRecord record) {
        NpcEntity npc = entityOf(server, record);
        Brain brain = BRAINS.remove(record.id);
        if (npc != null && brain != null) stop(npc, record, brain, 0);
        KinChunks.release(server, record);
        KinData.of(server).remove(record.id);
    }

    // ------------------------------------------------------------------ carrying it out

    /** A job that only puts things away at home, and keeps what it carries meanwhile. */
    private static Role.Worker homeWorker(Rules rules) {
        return new Role.Worker(List.of(), rules.chestRange(), null, "", 1, "How is the work going?");
    }

    /** Without a goal it does what its file says, unless it still carries something: then it keeps it until it's put away. */
    private static void rest(NpcEntity npc) {
        npc.setRoleOverride(npc.worker().bags().isEmpty() ? null : homeWorker(Rules.current()));
    }

    private static void start(NpcEntity npc, KinRecord record, Brain brain, Option pick, Rules rules, long now) {
        brain.goal = pick;
        brain.countedHelp = null;
        brain.idleThinks = 0;
        switch (pick.kind()) {
            case IDLE -> {
                if (brain.phase == Phase.NONE || brain.phase == Phase.DELIVER) return;
                goHome(npc, record, brain, now, "I'm heading home.");
            }
            case GATHER -> {
                Sites.Site site = brain.site(pick.supply(), now, () -> Sites.Site.none("not looked yet"));
                if (site.pos() == null) {
                    brain.goal = Option.idle(Scoring.IDLE, "nowhere to gather");
                    return;
                }
                int want = KinFile.of(record.npcId).wants(pick.supply());
                double need = record.needs.getOrDefault(pick.supply(), 1.0);
                brain.amount = Math.max(4, Math.min(MOST_PER_TRIP, Math.max((int) Math.ceil(need * want), Math.max(brain.forBuild.getOrDefault(pick.supply(), 0), chasing(brain, pick.supply())))));
                brain.target = site.pos();
                brain.setPhase(Phase.GO, now);
                npc.setRoleOverride(homeWorker(rules));
                say(npc, brain, pick.supply().going());
            }
            case CHECK_ON -> {
                brain.player = pick.player();
                brain.setPhase(Phase.VISIT, now);
                npc.setRoleOverride(homeWorker(rules));
                say(npc, brain, "I'm going to see how " + pick.playerName() + " is doing.");
            }
            case BUILD -> startBuilding(npc, record, brain, pick, rules, now);
            case DEFEND -> {
                brain.player = null;
                npc.setHome(record.base);
                npc.setRoleOverride(new Role.Guard(4, DEFEND_RANGE, true, Set.of()));
                brain.setPhase(Phase.DEFEND, now);
                Lines.say(npc, "Our home is under attack! I'm going back to defend it.");
                say(npc, brain, "I'm defending our home.");
                countUp(npc, record, Counter.DEFENDED, 1);
            }
            case HELP -> {
                brain.player = pick.player();
                brain.setPhase(Phase.JOIN, now);
                npc.setRoleOverride(homeWorker(rules));
                say(npc, brain, pick.activity() == Activity.FOLLOWING ? "I'm coming along with " + pick.playerName() + "."
                        : "I'm going to help " + pick.playerName() + " " + pick.activity().helping() + ".");
            }
        }
    }

    // ------------------------------------------------------------------ achievements

    /** How many more of this it gathers for its next achievement, if it's going for one. */
    private static int chasing(Brain brain, Supply supply) {
        Achievements.Next goal = brain.goals.get(Counter.of(supply));
        return goal == null || !brain.goal.why().contains(Scoring.describe(goal)) ? 0 : (int) Math.min(MOST_PER_TRIP, goal.left());
    }

    /** With Worldwright: the faction it sides with, or null. */
    @Nullable
    private static String factionOf(ServerLevel level, KinRecord record, KinSettings settings) {
        Territory territory = Territory.get();
        return switch (settings.faction()) {
            case KinSettings.NO_FACTION -> null;
            case KinSettings.LAND -> territory.owner(level, record.base);
            default -> territory.factionExists(level, settings.faction()) ? settings.faction() : null;
        };
    }

    /** Where it may gather or build: its own faction's land or nobody's, and not where it's fought over. */
    private static Predicate<BlockPos> mayGo(ServerLevel level, @Nullable String faction) {
        Territory territory = Territory.get();
        if (territory == Territory.NONE) return pos -> true;
        return pos -> {
            String owner = territory.owner(level, pos);
            return (owner == null || owner.equals(faction)) && !territory.contested(level, pos);
        };
    }

    private static void countUp(NpcEntity npc, KinRecord record, Counter counter, long amount) {
        Achievements.count(((ServerLevel) npc.level()).getServer(), record, npc.getDisplayName(), counter, amount);
    }

    /**
     * What it picked up since the last think, while gathering or helping, counts as gathered. Blocks a builder fetches
     * from a chest don't.
     */
    private static void countGathering(NpcEntity npc, KinRecord record, Brain brain) {
        boolean gathering = brain.phase == Phase.WORK || brain.phase == Phase.HELP;
        for (Supply supply : Supply.values()) {
            int now = Supplies.count(npc.worker().bags(), supply);
            int before = brain.carried.getOrDefault(supply, now);
            if (gathering && now > before) countUp(npc, record, Counter.of(supply), now - before);
            brain.carried.put(supply, now);
        }
    }

    /** Monsters it defeated. */
    @SubscribeEvent
    static void died(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof NpcEntity npc) || !(event.getEntity() instanceof Enemy)) return;
        if (!(npc.level() instanceof ServerLevel level)) return;
        KinRecord record = KinData.of(level.getServer()).get(npc.getUUID());
        if (record != null) countUp(npc, record, Counter.MONSTERS, 1);
    }

    // ------------------------------------------------------------------ building

    /** @param log the kind of tree its building needs, or null */
    private record BuildLook(Scoring.BuildView view, Map<Supply, Double> need, Map<Supply, Integer> toFetch, @Nullable Block log) {}

    /** The chests at home, and its bags. */
    private static List<Container> stores(ServerLevel level, KinRecord record, NpcEntity npc, Rules rules) {
        List<Container> stores = new ArrayList<>(Supplies.chests(level, record.base, rules.chestRange()));
        stores.add(npc.worker().bags());
        return stores;
    }

    /** Whether it can get on with its next building, and how much wood and stone that still takes. */
    private static BuildLook lookAt(ServerLevel level, KinRecord record, Brain brain, Builds.Next next, Map<Supply, Integer> have,
                                    List<Container> stores, long now) {
        String name = next.plan().building();
        BlockPos center = next.built() != null ? next.built().center() : null;
        if (center == null) {
            BuildSites.Site site = brain.buildSite(next.key(), now,
                    () -> BuildSites.find(level, name, next.plan().turn(), record.base, Builds.RANGE, Builds.taken(level), mayGo(level, brain.faction)));
            if (site.pos() == null) return new BuildLook(new Scoring.BuildView(next.key(), name, false, "but " + site.whyNot()), Map.of(), Map.of(), null);
            center = site.pos();
        }
        Builds.Needs needs = Builds.needs(level, next, center, stores);
        if (brain.buildWaitUntil.getOrDefault(next.key(), Long.MIN_VALUE) > now) {
            return new BuildLook(new Scoring.BuildView(next.key(), name, false, "but it's waiting: " + brain.buildWaitWhy), needs.need(), needs.toFetch(), needs.log());
        }
        // Only things it can't make are left: it goes and asks for them (and then waits a while). And once it's at it, it
        // finds out by itself when it's stuck.
        boolean asking = needs.toFetch().isEmpty() && !needs.cantMake().isEmpty();
        boolean atIt = brain.phase == Phase.BUILD && next.key().equals(brain.goal.build());
        boolean ready = needs.ready() || asking || atIt;
        String why = asking ? "and to ask for " + needs.cantMakeText() + ", which it can't make" : "";
        if (!ready) {
            List<String> more = new ArrayList<>();
            needs.toFetch().forEach((supply, amount) -> more.add(amount + " " + supply.id()));
            why = !more.isEmpty() ? "once it has " + String.join(" and ", more) + " more"
                    : "but it needs " + needs.cantMakeText() + ", which it can't make";
        }
        return new BuildLook(new Scoring.BuildView(next.key(), name, ready, why), needs.need(), needs.toFetch(), needs.log());
    }

    private static Role.Worker builder() {
        return new Role.Worker(List.of(new Job.Builder()), 16, null, "", 1, "How is the building going?");
    }

    private static void startBuilding(NpcEntity npc, KinRecord record, Brain brain, Option pick, Rules rules, long now) {
        ServerLevel level = (ServerLevel) npc.level();
        KinSettings settings = KinFile.of(record.npcId);
        Builds.Next next = settings == null ? null : Builds.next(record, settings);
        if (next == null || !next.key().equals(pick.build())) {
            brain.goal = Option.idle(Scoring.IDLE, "that building is done");
            return;
        }
        String name = next.plan().building();
        KinRecord.Built built = next.built();
        if (built == null) {
            BuildSites.Site site = brain.buildSite(next.key(), now, () -> new BuildSites.Site(null, "not looked yet"));
            if (site.pos() == null) {
                brain.goal = Option.idle(Scoring.IDLE, "no place to build");
                return;
            }
            built = Builds.begin(level, record, next, site.pos());
            Lines.say(npc, "I'm going to build a " + name + " by my home.");
        } else if (Builds.task(level, built) == null) {
            // Taken off the task board before it was done, or done while it wasn't looking: Mobwright finds out which.
            built = Builds.begin(level, record, next, built.center());
        }
        BuildTask task = Builds.task(level, built);
        if (task != null) countUp(npc, record, Counter.CRAFTED, Builds.craftParts(level, task, stores(level, record, npc, rules)));
        npc.setHome(record.base);
        npc.setRoleOverride(builder());
        brain.setPhase(Phase.BUILD, now);
        brain.idleThinks = 0;
        say(npc, brain, "I'm building the " + name + ".");
    }

    /** Called at every think while it builds. */
    private static void keepBuilding(NpcEntity npc, KinRecord record, Brain brain, Rules rules, long now) {
        ServerLevel level = (ServerLevel) npc.level();
        String key = brain.goal.build();
        KinRecord.Built built = key == null ? null : record.builds.get(key);
        if (built == null) {
            finish(npc, brain, now, "Never mind.");
            return;
        }
        BuildTask task = Builds.task(level, built);
        if (task == null) {
            record.builds.put(key, built.done());
            KinData.of(level.getServer()).setDirty();
            Lines.say(npc, "The " + built.building() + " is finished!");
            countUp(npc, record, Counter.BUILT, 1);
            // Settling makes land theirs.
            if (brain.faction != null) Territory.get().addInfluence(level, built.center(), brain.faction, BUILT_INFLUENCE);
            finish(npc, brain, now, "I just finished the " + built.building() + ".");
            return;
        }
        List<Container> stores = stores(level, record, npc, rules);
        countUp(npc, record, Counter.CRAFTED, Builds.craftParts(level, task, stores));
        brain.idleThinks = npc.worker().isBusy() ? 0 : brain.idleThinks + 1;
        if (brain.idleThinks >= 3 && task.problem() != null) {
            Map<net.minecraft.world.item.Item, Integer> cantMake = Builds.needs(level, task.missing(), stores).cantMake();
            String why = cantMake.isEmpty() ? task.problem()
                    : "I need " + Builds.listOf(cantMake) + " to finish the " + built.building() + ". Could someone put some in my chest?";
            // Out loud only now and then: it looks again every few minutes.
            if (!why.equals(brain.buildAsked) || now - brain.buildAskedAt > ASK_FOR_BLOCKS_AGAIN_TICKS) {
                Lines.say(npc, why);
                brain.buildAsked = why;
                brain.buildAskedAt = now;
            }
            brain.buildWaitUntil.put(key, now + Builds.WAIT_TICKS);
            brain.buildWaitWhy = why;
            finish(npc, brain, now, why);
        } else if (brain.idleThinks >= 12) {
            // Nothing to do and nothing wrong: the rest is out of reach, where nobody is.
            brain.buildWaitUntil.put(key, now + Builds.WAIT_TICKS);
            brain.buildWaitWhy = "part of it is where it can't get right now";
            finish(npc, brain, now, "I'll get back to the " + built.building() + " later.");
        }
    }

    private static void goHome(NpcEntity npc, KinRecord record, Brain brain, long now, String say) {
        brain.target = record.base;
        brain.setPhase(Phase.RETURN, now);
        npc.setRoleOverride(homeWorker(Rules.current()));
        npc.setHome(record.base);
        say(npc, brain, say);
    }

    /** Also what it answers while {@link DirectorGoal} walks it, when Mobwright's own work goal would say something else. */
    private static void say(NpcEntity npc, Brain brain, String text) {
        brain.saying = text;
        npc.worker().say(text);
    }

    /** Drops what it was doing: it stays where it is and does what its file says. */
    private static void stop(NpcEntity npc, KinRecord record, Brain brain, long now) {
        brain.goal = Option.idle(Scoring.IDLE, "stopped");
        if (brain.phase != Phase.NONE) npc.setHome(record.base);
        brain.setPhase(Phase.NONE, now);
        rest(npc);
    }

    /** Checks whether the part it's on is done. Called at every think. */
    private static void progress(NpcEntity npc, KinRecord record, Brain brain, Rules rules, long now) {
        SimpleContainer bags = npc.worker().bags();
        switch (brain.phase) {
            case WORK -> {
                Supply supply = brain.goal.supply();
                int carrying = supply == null ? 0 : Supplies.count(bags, supply);
                brain.idleThinks = npc.worker().isBusy() ? 0 : brain.idleThinks + 1;
                if (supply == null || carrying >= brain.amount || Supplies.freeSlots(bags) <= 2) {
                    goHome(npc, record, brain, now, "That's plenty. I'm bringing it home.");
                } else if (now - brain.phaseSince > rules.gatherTicks() || brain.idleThinks >= 3) {
                    if (carrying == 0) {
                        brain.forgetSites();
                        brain.emptyUntil.put(supply, now + EMPTY_TRIP_TICKS);
                    }
                    goHome(npc, record, brain, now, carrying == 0 ? "There was nothing to get there." : "That's all I could find. I'm bringing it home.");
                }
            }
            case DELIVER -> {
                if (bags.isEmpty()) {
                    finish(npc, brain, now, "All put away.");
                } else if (now - brain.phaseSince > DELIVER_TICKS) {
                    finish(npc, brain, now, "There's no room in a chest at home, so I'm keeping it.");
                }
            }
            case VISIT, CHAT, JOIN, FOLLOW -> {
                if (playerOf(npc, brain) == null) goHome(npc, record, brain, now, "I couldn't find them. I'm going home.");
            }
            case BUILD -> keepBuilding(npc, record, brain, rules, now);
            case DEFEND -> {
                if (!brain.attacked) {
                    Lines.say(npc, "It's over. Our home is safe.");
                    finish(npc, brain, now, "Home is safe again.");
                } else if (npc.getHealth() / npc.getMaxHealth() < Scoring.TOO_HURT) {
                    Lines.say(npc, "I'm hurt. I can't fight any more!");
                    finish(npc, brain, now, "I'm too hurt to fight.");
                }
            }
            case HELP -> {
                ServerPlayer player = playerOf(npc, brain);
                if (player == null) {
                    goHome(npc, record, brain, now, "They're gone. I'm heading home.");
                } else if (brain.goal.activity() == Activity.FIGHTING && npc.getHealth() / npc.getMaxHealth() < Scoring.TOO_HURT) {
                    Lines.say(npc, "I'm hurt, " + player.getGameProfile().getName() + ". I have to get out of here!");
                    brain.goal = Option.idle(Scoring.IDLE, "too hurt to fight");
                    goHome(npc, record, brain, now, "I'm hurt. I'm going home.");
                } else if (Supplies.freeSlots(bags) <= 2) {
                    goHome(npc, record, brain, now, "My bags are full. I'm taking this home.");
                } else if (npc.distanceTo(player) > HELP_LEASH) {
                    brain.setPhase(Phase.JOIN, now); // they moved on: catch up
                    npc.setRoleOverride(homeWorker(rules));
                } else if (npc.home() == null || player.blockPosition().distManhattan(npc.home()) > 6) {
                    npc.setHome(player.blockPosition());
                }
            }
            default -> {}
        }
    }

    private static void finish(NpcEntity npc, Brain brain, long now, String say) {
        brain.goal = Option.idle(Scoring.IDLE, "just finished");
        brain.setPhase(Phase.NONE, now);
        say(npc, brain, say);
        rest(npc);
    }

    /** The player it visits, if they're still in the same world and alive. */
    @Nullable
    static ServerPlayer playerOf(NpcEntity npc, Brain brain) {
        if (brain.player == null) return null;
        Player found = npc.level().getPlayerByUUID(brain.player);
        return found instanceof ServerPlayer player && player.isAlive() && !player.isSpectator() ? player : null;
    }

    /** {@link DirectorGoal} got there. */
    static void arrived(NpcEntity npc, Brain brain) {
        MinecraftServer server = ((ServerLevel) npc.level()).getServer();
        KinRecord record = record(server, npc);
        long now = server.overworld().getGameTime();
        if (record == null) return;
        switch (brain.phase) {
            case GO -> {
                Supply supply = brain.goal.supply();
                npc.setHome(brain.target);
                npc.setRoleOverride(new Role.Worker(List.of(supply.job()), Sites.workRange(supply), null, "", 1, "How is the work going?"));
                brain.setPhase(Phase.WORK, now);
                brain.idleThinks = 0;
            }
            case RETURN -> {
                npc.setHome(record.base);
                if (npc.worker().bags().isEmpty()) {
                    finish(npc, brain, now, brain.goal.kind() == Option.Kind.CHECK_ON ? "Back home." : "Home again.");
                } else {
                    npc.setRoleOverride(homeWorker(Rules.current()));
                    brain.setPhase(Phase.DELIVER, now);
                    say(npc, brain, "I'm putting things away.");
                }
            }
            case VISIT -> {
                ServerPlayer player = playerOf(npc, brain);
                if (player == null) return;
                greet(npc, record, brain, player, brain.goal.reason());
                countUp(npc, record, Counter.VISITS, 1);
                record.lastSeen.put(player.getUUID(), now);
                record.lastVisit.put(player.getUUID(), now);
                brain.setPhase(Phase.CHAT, now);
            }
            case JOIN -> {
                ServerPlayer player = playerOf(npc, brain);
                if (player != null) joinIn(npc, brain, player, now);
            }
            default -> {}
        }
    }

    /** It's next to the player it came to help: it starts. */
    private static void joinIn(NpcEntity npc, Brain brain, ServerPlayer player, long now) {
        Activity activity = Objects.requireNonNullElse(brain.goal.activity(), Activity.FOLLOWING);
        KinRecord record = record(player.getServer(), npc);
        // Once for each time it comes over to help, not each time it catches up again.
        if (activity != Activity.FOLLOWING && record != null && !brain.goal.key().equals(brain.countedHelp)) {
            brain.countedHelp = brain.goal.key();
            countUp(npc, record, Counter.HELPED, 1);
        }
        String name = player.getGameProfile().getName();
        if (activity != brain.saidFor && now - brain.spokeAt > SPEAK_TICKS || now - brain.spokeAt > SPEAK_AGAIN_TICKS) {
            Lines.say(npc, Lines.helping(activity, name, npc.getRandom()));
            brain.spokeAt = now;
            brain.saidFor = activity;
        }
        switch (activity) {
            case FOLLOWING -> {
                brain.setPhase(Phase.FOLLOW, now);
                say(npc, brain, "I'm coming along with " + name + ".");
            }
            case FIGHTING -> {
                npc.setHome(player.blockPosition());
                npc.setRoleOverride(new Role.Guard(4, HELP_RANGE, true, Set.of()));
                brain.setPhase(Phase.HELP, now);
                say(npc, brain, "I'm fighting beside " + name + ".");
            }
            default -> {
                npc.setHome(player.blockPosition());
                npc.setRoleOverride(new Role.Worker(List.of(activity.supply.job()), HELP_RANGE, null, "", 1, "How is the work going?"));
                brain.setPhase(Phase.HELP, now);
                brain.idleThinks = 0;
                say(npc, brain, "I'm helping " + name + " " + activity.helping() + ".");
            }
        }
    }

    // ------------------------------------------------------------------ being asked along

    /** Sneaking and right-clicking kin asks it along, or lets it go again. In creative, that opens Mobwright's editor instead. */
    @SubscribeEvent
    static void clicked(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.isSecondaryUseActive() || player.isCreative() || !(event.getTarget() instanceof NpcEntity npc)) return;
        if (askAlong(npc, player)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /**
     * The player asks it for a hand, or, if it's already with them, lets it go. False if it isn't kin, or is hired.
     * It comes along for a while, helps with what they do, and follows them in between.
     */
    public static boolean askAlong(NpcEntity npc, ServerPlayer player) {
        Brain brain = brainOf(npc);
        if (brain == null || !KinFile.isKin(npc.npcId()) || npc.isHired()) return false;
        MinecraftServer server = player.getServer();
        long now = server.overworld().getGameTime();
        String name = player.getGameProfile().getName();
        // Holding the button down clicks again and again: only the first one counts.
        if (now - brain.askedAt < ASK_AGAIN_TICKS) return true;
        brain.askedAt = now;
        if (player.getUUID().equals(brain.invitedBy(now))) {
            brain.invitedBy = null;
            Lines.say(npc, "Alright, " + name + ". I'll get back to my own work.");
        } else {
            brain.invitedBy = player.getUUID();
            brain.invitedUntil = now + Rules.current().inviteTicks();
            Lines.say(npc, Lines.askedAlong(name, npc.getRandom()));
            brain.spokeAt = now;
            brain.saidFor = Activity.FOLLOWING;
        }
        think(server, Rules.current());
        return true;
    }

    private static void greet(NpcEntity npc, KinRecord record, Brain brain, ServerPlayer player, Option.Reason reason) {
        ItemStack gift = ItemStack.EMPTY;
        if (reason == Option.Reason.HURT || reason == Option.Reason.DIED) {
            SimpleContainer bags = npc.worker().bags();
            for (int i = 0; i < bags.getContainerSize() && gift.isEmpty(); i++) {
                if (bags.getItem(i).has(DataComponents.FOOD)) gift = bags.removeItem(i, 3);
            }
        }
        Lines.say(npc, Lines.greeting(reason, !gift.isEmpty(), player.getGameProfile().getName(), npc.getRandom()));
        if (!gift.isEmpty()) countUp(npc, record, Counter.GIFTS, gift.getCount());
        if (!gift.isEmpty() && !player.getInventory().add(gift)) player.drop(gift, false);
        say(npc, brain, "I just saw " + player.getGameProfile().getName() + ".");
    }

    static void chatOver(NpcEntity npc, Brain brain) {
        MinecraftServer server = ((ServerLevel) npc.level()).getServer();
        KinRecord record = record(server, npc);
        if (record != null) goHome(npc, record, brain, server.overworld().getGameTime(), "I'm heading home.");
    }

    /** The player it was walking to is gone. */
    static void lost(NpcEntity npc, Brain brain) {
        MinecraftServer server = ((ServerLevel) npc.level()).getServer();
        KinRecord record = record(server, npc);
        if (record == null) return;
        if (brain.phase == Phase.RETURN) npc.appearAt(Vec3.atBottomCenterOf(record.base)); // no target at all: just go
        else goHome(npc, record, brain, server.overworld().getGameTime(), "I couldn't find them. I'm going home.");
    }

    /**
     * It can't find the way, or the player is very far: it appears closer, out of the way. Near a player, a few blocks
     * behind them; anywhere else, at the place itself.
     */
    static void skipAhead(NpcEntity npc, Brain brain, Vec3 goal) {
        ServerLevel level = (ServerLevel) npc.level();
        KinRecord record = record(level.getServer(), npc);
        if (record == null) return;
        Vec3 spot = goal;
        if (brain.phase == Phase.VISIT || brain.phase == Phase.JOIN || brain.phase == Phase.FOLLOW) {
            Vec3 away = npc.position().subtract(goal);
            away = away.horizontalDistance() < 1 ? new Vec3(1, 0, 0) : new Vec3(away.x, 0, away.z).normalize();
            Vec3 near = goal.add(away.scale(brain.phase == Phase.VISIT ? 12 : 5));
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(near.x), (int) Math.floor(near.z));
            spot = new Vec3(near.x, y, near.z);
        }
        if (!level.isLoaded(BlockPos.containing(spot)) && !KinChunks.moveTo(level.getServer(), level, record, spot, Rules.current())) return;
        Vec3 room = Mobs.findRoom(level, spot, 3, npc.getDimensions(npc.getPose()));
        npc.appearAt(room);
        record.pos = npc.blockPosition();
    }
}
