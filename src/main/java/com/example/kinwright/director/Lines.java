package com.example.kinwright.director;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;

/** What kin say out loud, in chat like a player, to everyone close by. */
public final class Lines {
    /** How far away players hear it. */
    private static final double HEARD = 32;

    private static final List<String> DIED = List.of(
            "{player}! I heard you went down. Glad you're back on your feet.",
            "There you are, {player}. You gave us a fright.",
            "Back already, {player}? Tough luck out there.");
    private static final List<String> HURT = List.of(
            "You look rough, {player}. Take it easy for a bit.",
            "{player}, you're hurt. Stay close to home for a while.");
    private static final List<String> HURT_GIFT = List.of(
            "You look rough, {player}. Here, eat something.",
            "{player}, you're hurt. Take this, I've got plenty.");
    private static final List<String> MISSED = List.of(
            "Haven't seen you in a while, {player}. How's it going?",
            "Hey {player}! Just checking in.",
            "There you are, {player}. All well out here?");

    private Lines() {}

    public static String greeting(Option.Reason reason, boolean gift, String player, RandomSource random) {
        List<String> lines = switch (reason) {
            case DIED -> DIED;
            case HURT -> gift ? HURT_GIFT : HURT;
            case MISSED, NONE -> MISSED;
        };
        return lines.get(random.nextInt(lines.size())).replace("{player}", player);
    }

    /** Shows "&lt;Name&gt; text" in the chat of players close by. */
    public static void say(LivingEntity speaker, String text) {
        Component line = Component.translatable("chat.type.text", speaker.getDisplayName(), Component.literal(text));
        for (ServerPlayer player : ((ServerLevel) speaker.level()).players()) {
            if (player.distanceToSqr(speaker) <= HEARD * HEARD) player.sendSystemMessage(line);
        }
    }
}
