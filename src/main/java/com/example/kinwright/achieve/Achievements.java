package com.example.kinwright.achieve;

import com.example.kinwright.KinwrightMod;
import com.example.kinwright.kin.KinData;
import com.example.kinwright.kin.KinRecord;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The achievements kin can earn, from config/kinwright/achievements.json, and keeping count. Each kin has its own list:
 * what it earned is saved with it. When one earns something, everyone online hears about it, like a player's advancement.
 */
public final class Achievements {
    static final String EXAMPLE = """
            {
              "_help": "Achievements kin earn by doing things often enough. counter is one of: wood, stone, food (gathered), built (buildings finished), crafted, monsters (defeated), helped (times it helped a player), visits (to players), gifts (food given to hurt players), defended (times it defended its home, with Worldwright). Kin go after the next one they're close to. announce: false keeps it out of chat. After a change: /kin reload",
              "announce": true,
              "achievements": {
                "timber": { "title": "Timber!", "description": "Gather 16 logs", "counter": "wood", "amount": 16 },
                "lumberjack": { "title": "Lumberjack", "description": "Gather 256 logs", "counter": "wood", "amount": 256 },
                "stone_age": { "title": "Stone Age", "description": "Gather 32 stone", "counter": "stone", "amount": 32 },
                "quarry": { "title": "Quarry Worker", "description": "Gather 512 stone", "counter": "stone", "amount": 512 },
                "harvest": { "title": "Harvest Time", "description": "Gather 32 food", "counter": "food", "amount": 32 },
                "home_sweet_home": { "title": "Home Sweet Home", "description": "Finish a building", "counter": "built", "amount": 1 },
                "architect": { "title": "Architect", "description": "Finish 5 buildings", "counter": "built", "amount": 5 },
                "handy": { "title": "Handy", "description": "Craft 64 things", "counter": "crafted", "amount": 64 },
                "monster_hunter": { "title": "Monster Hunter", "description": "Defeat a monster", "counter": "monsters", "amount": 1 },
                "defender": { "title": "Defender", "description": "Defeat 25 monsters", "counter": "monsters", "amount": 25 },
                "helping_hand": { "title": "Helping Hand", "description": "Help a player 5 times", "counter": "helped", "amount": 5 },
                "good_neighbour": { "title": "Good Neighbour", "description": "Visit players 10 times", "counter": "visits", "amount": 10 },
                "caretaker": { "title": "Caretaker", "description": "Give food to a hurt player", "counter": "gifts", "amount": 1 },
                "home_guard": { "title": "Home Guard", "description": "Defend its home when it's fought over (with Worldwright)", "counter": "defended", "amount": 1 }
              }
            }
            """;

    private static List<Achievement> all = List.of();
    private static boolean announce = true;
    private static List<String> problems = List.of();

    private Achievements() {}

    public static Path path() { return FMLPaths.CONFIGDIR.get().resolve("kinwright").resolve("achievements.json"); }

    /** In the order of the file. */
    public static List<Achievement> all() { return all; }

    public static List<String> problems() { return problems; }

    /** For tests, and for other mods: these instead of the file. */
    public static void use(List<Achievement> achievements, boolean announceThem) {
        all = List.copyOf(achievements);
        announce = announceThem;
        problems = List.of();
    }

    /** Reads the file. Writes the example the first time. */
    public static void load() {
        Path path = path();
        try {
            if (!Files.exists(path)) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, EXAMPLE);
            }
            List<String> found = new ArrayList<>();
            boolean[] say = {true};
            all = List.copyOf(parse(Files.readString(path), found, say));
            announce = say[0];
            problems = List.copyOf(found);
        } catch (IOException | RuntimeException e) {
            all = List.of();
            problems = List.of("achievements.json can't be read: " + e.getMessage());
        }
        problems.forEach(problem -> KinwrightMod.LOGGER.warn("{}", problem));
    }

    /** @param announce gets whether to tell everyone */
    public static List<Achievement> parse(String json, List<String> problems, boolean[] announce) {
        List<Achievement> result = new ArrayList<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("achievements") || !root.getAsJsonObject().get("achievements").isJsonObject()) {
            problems.add("achievements.json needs an \"achievements\": { ... } part");
            return result;
        }
        JsonObject top = root.getAsJsonObject();
        if (top.has("announce")) announce[0] = !top.get("announce").isJsonPrimitive() || top.get("announce").getAsBoolean();
        for (Map.Entry<String, JsonElement> entry : top.getAsJsonObject("achievements").entrySet()) {
            String id = entry.getKey();
            if (id.startsWith("_")) continue;
            if (!entry.getValue().isJsonObject()) {
                problems.add("achievement '" + id + "' needs { } after it");
                continue;
            }
            JsonObject options = entry.getValue().getAsJsonObject();
            String title = text(options, "title", id);
            String description = text(options, "description", "");
            Counter counter = options.has("counter") && options.get("counter").isJsonPrimitive() ? Counter.byId(options.get("counter").getAsString()) : null;
            if (counter == null) {
                List<String> names = new ArrayList<>();
                for (Counter each : Counter.values()) names.add(each.id());
                problems.add("achievement '" + id + "' needs a counter. Available: " + String.join(", ", names));
                continue;
            }
            JsonElement amount = options.get("amount");
            if (amount == null || !amount.isJsonPrimitive() || !amount.getAsJsonPrimitive().isNumber() || amount.getAsLong() < 1) {
                problems.add("achievement '" + id + "': amount must be a number from 1 up");
                continue;
            }
            for (String key : options.keySet()) {
                if (!List.of("title", "description", "counter", "amount").contains(key) && !key.startsWith("_"))
                    problems.add("achievement '" + id + "': '" + key + "' isn't an option. Available: title, description, counter, amount");
            }
            result.add(new Achievement(id, title, description, counter, amount.getAsLong()));
        }
        return result;
    }

    private static String text(JsonObject options, String key, String otherwise) {
        return options.has(key) && options.get(key).isJsonPrimitive() ? options.get(key).getAsString() : otherwise;
    }

    // ------------------------------------------------------------------ keeping count

    /**
     * The next one it could earn with each counter: of those it hasn't earned, the one that takes least.
     *
     * @param have how many it has so far
     */
    public record Next(Achievement achievement, long have) {
        /** From 0 to 1. */
        public double progress() { return Math.min(1, have / (double) achievement.amount()); }

        public long left() { return Math.max(0, achievement.amount() - have); }
    }

    public static Map<Counter, Next> next(KinRecord record) {
        Map<Counter, Next> next = new EnumMap<>(Counter.class);
        all.stream().filter(each -> !record.earned.containsKey(each.id())).sorted(Comparator.comparingLong(Achievement::amount)).forEach(each ->
                next.putIfAbsent(each.counter(), new Next(each, record.counts.getOrDefault(each.counter(), 0L))));
        return next;
    }

    /**
     * Counts something it did, and gives it what that earns.
     *
     * @param name what to call it when it earns something
     * @return what it earned just now
     */
    public static List<Achievement> count(MinecraftServer server, KinRecord record, Component name, Counter counter, long amount) {
        if (amount <= 0) return List.of();
        record.counts.merge(counter, amount, Long::sum);
        KinData.of(server).setDirty();
        return award(server, record, name);
    }

    /** Gives it everything it has done enough for and doesn't have yet. Also after a change to the file. */
    public static List<Achievement> award(@Nullable MinecraftServer server, KinRecord record, Component name) {
        List<Achievement> earned = new ArrayList<>();
        long now = server == null ? 0 : server.overworld().getGameTime();
        for (Achievement each : all) {
            if (record.earned.containsKey(each.id()) || record.counts.getOrDefault(each.counter(), 0L) < each.amount()) continue;
            record.earned.put(each.id(), now);
            earned.add(each);
            if (server == null) continue;
            KinData.of(server).setDirty();
            if (announce) server.getPlayerList().broadcastSystemMessage(announcement(name, each), false);
        }
        return earned;
    }

    /** "Sam has made the achievement [Timber!]", with the description when you point at it. */
    public static Component announcement(Component name, Achievement achievement) {
        Component title = Component.literal("[" + achievement.title() + "]").withStyle(style -> style.withColor(ChatFormatting.GREEN)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(achievement.title()).withStyle(ChatFormatting.GREEN)
                        .append(Component.literal("\n" + achievement.description()).withStyle(ChatFormatting.WHITE)))));
        return Component.empty().append(name.copy()).append(" has made the achievement ").append(title);
    }
}
