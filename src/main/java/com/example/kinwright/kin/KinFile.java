package com.example.kinwright.kin;

import com.example.kinwright.KinwrightMod;
import com.example.kinwright.director.Supply;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * config/kinwright/kin.json: which Mobwright NPCs are kin, by their id in Mobwright's npcs folder. Every NPC of that id in
 * the world is one. Keys starting with "_" are notes and are skipped.
 * <pre>
 * { "kin": { "settler": { "diligent": 0.8, "caring": 0.5, "wants": { "wood": 64, "stone": 32, "food": 16 } } } }
 * </pre>
 */
public final class KinFile {
    private static final String EXAMPLE = """
            {
              "_help": "Each key under 'kin' is the id of a Mobwright NPC (from config/mobwright/npcs). Every NPC of that id becomes kin: the director tells it what to do next. diligent and caring go from 0 to 1; leave them out and each NPC gets its own. wants is how much of each supply (wood, stone, food) it likes to keep in the chests near its home. builds are Mobwright buildings (config/mobwright/buildings) it puts up near its home, one after the other. With Worldwright, faction is the faction it sides with: \"land\" (the default) for whoever owns its home, a faction id, or \"none\". After a change: /kin reload",
              "kin": {
                "_example_settler": { "diligent": 0.7, "caring": 0.5, "wants": { "wood": 64, "stone": 64, "food": 16 }, "builds": ["cottage"] }
              }
            }
            """;

    private static Map<String, KinSettings> kin = Map.of();
    private static List<String> problems = List.of();

    private KinFile() {}

    public static Path path() { return FMLPaths.CONFIGDIR.get().resolve("kinwright").resolve("kin.json"); }

    /** Every kin by Mobwright NPC id. */
    public static Map<String, KinSettings> all() { return kin; }

    @Nullable
    public static KinSettings of(String npcId) { return kin.get(npcId); }

    public static boolean isKin(String npcId) { return kin.containsKey(npcId); }

    /** What was wrong with the file the last time it was read. */
    public static List<String> problems() { return problems; }

    /** For tests, and for other mods: these instead of the file. */
    public static void use(Map<String, KinSettings> settings) {
        kin = Map.copyOf(settings);
        problems = List.of();
    }

    /** Reads the file. Writes an example the first time. */
    public static void load() {
        Path path = path();
        try {
            if (!Files.exists(path)) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, EXAMPLE);
            }
            List<String> found = new ArrayList<>();
            kin = Map.copyOf(parse(Files.readString(path), found));
            problems = List.copyOf(found);
        } catch (IOException | RuntimeException e) {
            kin = Map.of();
            problems = List.of("kin.json can't be read: " + e.getMessage());
        }
        problems.forEach(problem -> KinwrightMod.LOGGER.warn("{}", problem));
        KinwrightMod.LOGGER.info("Loaded {} kin", kin.size());
    }

    /** Problems are added to the list. What can be used is kept. */
    public static Map<String, KinSettings> parse(String json, List<String> problems) {
        Map<String, KinSettings> result = new LinkedHashMap<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("kin") || !root.getAsJsonObject().get("kin").isJsonObject()) {
            problems.add("kin.json needs a \"kin\": { ... } part");
            return result;
        }
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject().getAsJsonObject("kin").entrySet()) {
            String id = entry.getKey();
            if (id.startsWith("_")) continue;
            if (!entry.getValue().isJsonObject()) {
                problems.add("kin '" + id + "' needs { } after it, even if it's empty");
                continue;
            }
            JsonObject options = entry.getValue().getAsJsonObject();
            Double diligent = share(options, "diligent", id, problems);
            Double caring = share(options, "caring", id, problems);
            Map<Supply, Integer> wants = new EnumMap<>(KinSettings.defaultWants());
            if (options.has("wants") && options.get("wants").isJsonObject()) {
                for (Map.Entry<String, JsonElement> want : options.getAsJsonObject("wants").entrySet()) {
                    Supply supply = Supply.byId(want.getKey());
                    if (supply == null) {
                        problems.add("kin '" + id + "': there is no supply called '" + want.getKey() + "'. Available: wood, stone, food");
                    } else if (!want.getValue().isJsonPrimitive() || !want.getValue().getAsJsonPrimitive().isNumber()
                            || want.getValue().getAsInt() < 0 || want.getValue().getAsInt() > 10000) {
                        problems.add("kin '" + id + "': wants " + want.getKey() + " must be a number from 0 to 10000");
                    } else {
                        wants.put(supply, want.getValue().getAsInt());
                    }
                }
            } else if (options.has("wants")) {
                problems.add("kin '" + id + "': wants is written like { \"wood\": 64 }");
            }
            List<KinSettings.BuildPlan> builds = builds(options, id, problems);
            String faction = KinSettings.LAND;
            if (options.has("faction")) {
                JsonElement value = options.get("faction");
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().matches("[a-z0-9_-]+")) {
                    faction = value.getAsString();
                } else {
                    problems.add("kin '" + id + "': faction is a Worldwright faction id, \"land\" (whoever owns its home) or \"none\"");
                }
            }
            for (String key : options.keySet()) {
                if (!List.of("diligent", "caring", "wants", "builds", "faction").contains(key) && !key.startsWith("_"))
                    problems.add("kin '" + id + "': '" + key + "' isn't an option. Available: diligent, caring, wants, builds, faction");
            }
            result.put(id, new KinSettings(diligent, caring, wants, builds, faction));
        }
        return result;
    }

    /** "builds": ["cottage", { "building": "shed", "turn": 90, "materials": false }] */
    private static List<KinSettings.BuildPlan> builds(JsonObject options, String id, List<String> problems) {
        if (!options.has("builds")) return List.of();
        if (!options.get("builds").isJsonArray()) {
            problems.add("kin '" + id + "': builds is a list, like [\"cottage\"]");
            return List.of();
        }
        List<KinSettings.BuildPlan> builds = new ArrayList<>();
        for (JsonElement each : options.getAsJsonArray("builds")) {
            String building = null;
            int turn = 0;
            boolean materials = true;
            if (each.isJsonPrimitive() && each.getAsJsonPrimitive().isString()) {
                building = each.getAsString();
            } else if (each.isJsonObject()) {
                JsonObject plan = each.getAsJsonObject();
                building = plan.has("building") && plan.get("building").isJsonPrimitive() ? plan.get("building").getAsString() : null;
                if (plan.has("turn")) {
                    turn = plan.get("turn").isJsonPrimitive() && plan.get("turn").getAsJsonPrimitive().isNumber() ? plan.get("turn").getAsInt() : -1;
                    if (turn != 0 && turn != 90 && turn != 180 && turn != 270) {
                        problems.add("kin '" + id + "': turn must be 0, 90, 180 or 270");
                        turn = 0;
                    }
                }
                if (plan.has("materials")) materials = !plan.get("materials").isJsonPrimitive() || plan.get("materials").getAsBoolean();
                if (building == null) problems.add("kin '" + id + "': a build written with { } needs \"building\": \"name\"");
            } else {
                problems.add("kin '" + id + "': each build is a building's name, or { \"building\": \"name\", \"turn\": 90 }");
            }
            if (building == null) continue;
            if (!building.matches("[a-z0-9_-]+")) {
                problems.add("kin '" + id + "': '" + building + "' isn't a building name. They're like cottage or my_house");
                continue;
            }
            builds.add(new KinSettings.BuildPlan(building, turn, materials));
        }
        return List.copyOf(builds);
    }

    @Nullable
    private static Double share(JsonObject options, String key, String id, List<String> problems) {
        if (!options.has(key)) return null;
        JsonElement value = options.get(key);
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() && value.getAsDouble() >= 0 && value.getAsDouble() <= 1)
            return value.getAsDouble();
        problems.add("kin '" + id + "': " + key + " must be a number from 0 to 1");
        return null;
    }
}
