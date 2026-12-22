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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.Locale;

/**
 * /kin list, /kin why [npc], /kin think, /kin chunks and /kin reload. For server operators.
 */
@EventBusSubscriber(modid = KinwrightMod.MODID)
public final class KinCommand {
    private KinCommand() {}

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) { register(event.getDispatcher()); }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("kin").requires(source -> source.hasPermission(2))
                .then(Commands.literal("list").executes(KinCommand::list))
                .then(Commands.literal("why").executes(context -> why(context, null))
                        .then(Commands.argument("npc", EntityArgument.entity()).executes(context -> why(context, EntityArgument.getEntity(context, "npc")))))
                .then(Commands.literal("think").executes(KinCommand::think))
                .then(Commands.literal("chunks").executes(KinCommand::chunks))
                .then(Commands.literal("reload").executes(KinCommand::reload)));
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
        context.getSource().sendSuccess(() -> Component.empty().append(name).append(": ")
                .append(brain == null ? "hasn't thought yet" : brain.goal().label() + phase(brain)).withStyle(ChatFormatting.YELLOW), false);
        if (brain == null) return 0;
        for (Option option : brain.lastOptions()) {
            boolean picked = option.key().equals(brain.goal().key());
            context.getSource().sendSuccess(() -> Component.literal((picked ? " > " : "   ") + String.format(Locale.ROOT, "%.2f ", option.score())
                    + option.label() + ": " + option.why()).withStyle(picked ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        }
        return brain.lastOptions().size();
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
        PlayerDirector.adoptAll(context.getSource().getServer());
        int problems = KinFile.problems().size();
        for (String problem : KinFile.problems()) context.getSource().sendFailure(Component.literal(problem));
        context.getSource().sendSuccess(() -> Component.literal("Loaded " + KinFile.all().size() + " kin from kin.json"
                + (problems == 0 ? "." : ", with " + problems + " problems.")), true);
        return KinFile.all().size();
    }
}
