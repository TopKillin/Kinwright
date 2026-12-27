package com.example.kinwright.command;

import com.example.kinwright.KinwrightMod;
import com.example.kinwright.Rules;
import com.example.kinwright.chunk.KinChunks;
import com.example.kinwright.director.Brain;
import com.example.kinwright.director.Option;
import com.example.kinwright.director.PlayerDirector;
import com.example.kinwright.kin.KinData;
import com.example.kinwright.kin.KinFile;
import com.example.kinwright.kin.KinRecord;
import com.example.mobwright.npc.NpcEntity;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import com.example.kinwright.achieve.Achievement;
import com.example.kinwright.achieve.Achievements;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Comparator;
import java.util.Locale;

/**
 * /kin list, /kin why [npc], /kin think, /kin chunks and /kin reload, for server operators, and /kin help on|off and
 * /kin achievements [npc], for every player.
 */
@EventBusSubscriber(modid = KinwrightMod.MODID)
public final class KinCommand {
    private KinCommand() {}

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) { register(event.getDispatcher()); }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("kin")
                .then(Commands.literal("help").executes(context -> help(context, null))
                        .then(Commands.literal("on").executes(context -> help(context, true)))
                        .then(Commands.literal("off").executes(context -> help(context, false))))
                .then(Commands.literal("achievements").executes(context -> achievements(context, null))
                        .then(Commands.argument("npc", EntityArgument.entity()).executes(context -> achievements(context, EntityArgument.getEntity(context, "npc")))))
                .then(Commands.literal("list").requires(KinCommand::isOperator).executes(KinCommand::list))
                .then(Commands.literal("why").requires(KinCommand::isOperator).executes(context -> why(context, null))
                        .then(Commands.argument("npc", EntityArgument.entity()).executes(context -> why(context, EntityArgument.getEntity(context, "npc")))))
                .then(Commands.literal("think").requires(KinCommand::isOperator).executes(KinCommand::think))
                .then(Commands.literal("chunks").requires(KinCommand::isOperator).executes(KinCommand::chunks))
                .then(Commands.literal("reload").requires(KinCommand::isOperator).executes(KinCommand::reload)));
    }

    private static boolean isOperator(CommandSourceStack source) { return source.hasPermission(2); }

    /** Whether kin come and help this player unasked. Null only shows it. */
    private static int help(CommandContext<CommandSourceStack> context, @Nullable Boolean wants) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        KinData data = KinData.of(context.getSource().getServer());
        if (wants != null) data.setWantsHelp(player.getUUID(), wants);
        boolean now = data.wantsHelp(player.getUUID());
        context.getSource().sendSuccess(() -> Component.literal(now
                ? "Kin come and help when you chop, mine, farm or fight near them. /kin help off to stop that."
                : "Kin leave you to it unless you ask: sneak and right-click one to ask it along. /kin help on to change that."), false);
        return now ? 1 : 0;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        MinecraftServer server = context.getSource().getServer();
        KinData data = KinData.of(server);
        if (data.all().isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal("There are no kin yet. Name Mobwright NPC ids in " + KinFile.path().getFileName()
                    + " (config/kinwright), then /kin reload."), false);
            return 0;
        }
        for (KinRecord record : data.all()) {
            NpcEntity npc = PlayerDirector.entityOf(server, record);
            Brain brain = PlayerDirector.brainOf(record.id);
            MutableComponent line = Component.empty()
                    .append(npc != null ? npc.getDisplayName().copy() : Component.literal(record.npcId).withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(" " + record.pos.toShortString()).withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(npc == null ? " asleep" : "").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(record.chunks.isEmpty() ? "" : " [" + record.chunks.size() + " chunks loaded]").withStyle(ChatFormatting.AQUA))
                    .append(Component.literal(brain == null ? "" : " - " + brain.goal().label() + phase(brain)).withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal(": " + record.doing).withStyle(ChatFormatting.WHITE));
            context.getSource().sendSuccess(() -> line, false);
        }
        return data.all().size();
    }

    private static String phase(Brain brain) {
        return switch (brain.phase()) {
            case NONE -> "";
            default -> " (" + brain.phase().name().toLowerCase(Locale.ROOT) + ")";
        };
    }

    private static int why(CommandContext<CommandSourceStack> context, @Nullable Entity entity) throws CommandSyntaxException {
        MinecraftServer server = context.getSource().getServer();
        KinRecord record = entity != null ? KinData.of(server).get(entity.getUUID()) : nearest(context.getSource());
        if (record == null) {
            context.getSource().sendFailure(Component.literal(entity != null ? "That isn't kin." : "There are no kin in this world."));
            return 0;
        }
        Brain brain = PlayerDirector.brainOf(record.id);
        NpcEntity npc = PlayerDirector.entityOf(server, record);
        Component name = npc != null ? npc.getDisplayName() : Component.literal(record.npcId);
        String side = brain == null || brain.faction() == null ? "" : " (sides with " + brain.faction() + ")";
        context.getSource().sendSuccess(() -> Component.empty().append(name).append(side + ": ")
                .append(brain == null ? "hasn't thought yet" : brain.goal().label() + phase(brain)).withStyle(ChatFormatting.YELLOW), false);
        if (brain == null) return 0;
        for (Option option : brain.lastOptions()) {
            boolean picked = option.key().equals(brain.goal().key());
            context.getSource().sendSuccess(() -> Component.literal((picked ? " > " : "   ") + String.format(Locale.ROOT, "%.2f ", option.score())
                    + option.label() + ": " + option.why()).withStyle(picked ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        }
        return brain.lastOptions().size();
    }

    /** What a kin has earned, and how far it is with the rest. The nearest one, without a name. */
    private static int achievements(CommandContext<CommandSourceStack> context, @Nullable Entity entity) {
        MinecraftServer server = context.getSource().getServer();
        KinRecord record = entity != null ? KinData.of(server).get(entity.getUUID()) : nearest(context.getSource());
        if (record == null) {
            context.getSource().sendFailure(Component.literal(entity != null ? "That isn't kin." : "There are no kin in this world."));
            return 0;
        }
        NpcEntity npc = PlayerDirector.entityOf(server, record);
        Component name = npc != null ? npc.getDisplayName() : Component.literal(record.npcId);
        List<Achievement> all = Achievements.all();
        long earned = all.stream().filter(each -> record.earned.containsKey(each.id())).count();
        context.getSource().sendSuccess(() -> Component.empty().append(name)
                .append(Component.literal(" has earned " + earned + " of " + all.size() + " achievements").withStyle(ChatFormatting.YELLOW)), false);
        for (Achievement each : all) {
            boolean has = record.earned.containsKey(each.id());
            long count = Math.min(each.amount(), record.counts.getOrDefault(each.counter(), 0L));
            MutableComponent line = Component.literal(has ? " \u2714 " : "   ").withStyle(ChatFormatting.GREEN)
                    .append(Component.literal(each.title()).withStyle(has ? ChatFormatting.GREEN : ChatFormatting.GRAY))
                    .append(Component.literal(" - " + each.description() + (has ? "" : " (" + count + "/" + each.amount() + ")"))
                            .withStyle(has ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY));
            context.getSource().sendSuccess(() -> line, false);
        }
        return (int) earned;
    }

    @Nullable
    private static KinRecord nearest(CommandSourceStack source) {
        Vec3 at = source.getPosition();
        return KinData.of(source.getServer()).all().stream()
                .filter(record -> record.dimension.equals(source.getLevel().dimension()))
                .min(Comparator.comparingDouble(record -> record.pos.distToCenterSqr(at))).orElse(null);
    }

    private static int think(CommandContext<CommandSourceStack> context) {
        MinecraftServer server = context.getSource().getServer();
        PlayerDirector.think(server, Rules.current());
        KinChunks.update(server, Rules.current());
        context.getSource().sendSuccess(() -> Component.literal("Every kin thought about what to do next. See /kin list."), true);
        return 1;
    }

    private static int chunks(CommandContext<CommandSourceStack> context) {
        MinecraftServer server = context.getSource().getServer();
        Rules rules = Rules.current();
        int total = KinChunks.total(server);
        String state = !rules.chunkLoading() ? "off" : "on, " + (2 * rules.chunkRadius() + 1) + "x" + (2 * rules.chunkRadius() + 1)
                + " each, at most " + rules.maxLoaders() + " kin" + (rules.withoutPlayers() ? ", also with nobody online" : "");
        context.getSource().sendSuccess(() -> Component.literal("Chunk loading is " + state + ". Kin keep " + total + " chunks loaded."), false);
        for (KinRecord record : KinData.of(server).all()) {
            if (record.chunks.isEmpty()) continue;
            context.getSource().sendSuccess(() -> Component.literal(" " + record.npcId + " at " + record.pos.toShortString() + ": " + record.chunks.size() + " chunks")
                    .withStyle(ChatFormatting.AQUA), false);
        }
        return total;
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        KinFile.load();
        com.example.kinwright.achieve.Achievements.load();
        for (String problem : com.example.kinwright.achieve.Achievements.problems()) context.getSource().sendFailure(Component.literal(problem));
        PlayerDirector.adoptAll(context.getSource().getServer());
        int problems = KinFile.problems().size();
        for (String problem : KinFile.problems()) context.getSource().sendFailure(Component.literal(problem));
        context.getSource().sendSuccess(() -> Component.literal("Loaded " + KinFile.all().size() + " kin from kin.json"
                + (problems == 0 ? "." : ", with " + problems + " problems.")), true);
        return KinFile.all().size();
    }
}
