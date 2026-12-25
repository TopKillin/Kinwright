package com.example.kinwright;

import net.neoforged.neoforge.common.ModConfigSpec;

/** kinwright-server.toml, kept in each world's serverconfig folder. {@link Rules} reads it. */
public final class KinwrightConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue DIRECTOR;
    public static final ModConfigSpec.IntValue THINK_SECONDS;

    public static final ModConfigSpec.IntValue CHEST_RANGE;
    public static final ModConfigSpec.IntValue SITE_RANGE;
    public static final ModConfigSpec.IntValue GATHER_MINUTES;

    public static final ModConfigSpec.DoubleValue LONELY_MINUTES;
    public static final ModConfigSpec.DoubleValue HURT_BELOW;
    public static final ModConfigSpec.DoubleValue DIED_MINUTES;
    public static final ModConfigSpec.IntValue FAR_BLOCKS;

    public static final ModConfigSpec.BooleanValue CHUNK_LOADING;
    public static final ModConfigSpec.IntValue CHUNK_RADIUS;
    public static final ModConfigSpec.IntValue MAX_LOADERS;
    public static final ModConfigSpec.BooleanValue WITHOUT_PLAYERS;

    public static final ModConfigSpec.BooleanValue HELPING;
    public static final ModConfigSpec.IntValue HELP_RANGE;
    public static final ModConfigSpec.IntValue HELP_STALE_SECONDS;
    public static final ModConfigSpec.DoubleValue INVITE_MINUTES;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("director");
        DIRECTOR = builder.comment("Whether kin decide for themselves what to do next.").define("enabled", true);
        THINK_SECONDS = builder.comment("How often each kin thinks about what to do next.").defineInRange("think_seconds", 5, 1, 60);
        builder.pop();

        builder.push("supplies");
        CHEST_RANGE = builder.comment("How far from its home a kin looks for its chests, in blocks.").defineInRange("chest_range", 12, 2, 32);
        SITE_RANGE = builder.comment("How far from its home a kin goes to gather, in blocks. Only loaded land is searched.")
                .defineInRange("site_range", 64, 16, 160);
        GATHER_MINUTES = builder.comment("The longest one gathering trip lasts, in minutes.").defineInRange("gather_minutes", 5, 1, 60);
        builder.pop();

        builder.push("check_on");
        LONELY_MINUTES = builder.comment("A kin starts to miss a player it hasn't seen for this long, in minutes.")
                .defineInRange("lonely_minutes", 20.0, 1, 1440);
        HURT_BELOW = builder.comment("A player counts as hurt below this share of their health.").defineInRange("hurt_below", 0.5, 0.05, 1);
        DIED_MINUTES = builder.comment("For this long after a player died, kin want to see how they are, in minutes.")
                .defineInRange("died_minutes", 5.0, 0.5, 120);
        FAR_BLOCKS = builder.comment("A kin further than this from the player it visits appears closer, out of the way, instead of walking all of it.")
                .defineInRange("far_blocks", 96, 32, 1024);
        builder.pop();

        builder.push("help");
        HELPING = builder.comment("Whether kin come over and help players who are chopping, mining, farming or fighting nearby.",
                "Each player can turn it off for themselves with /kin help off.").define("enabled", true);
        HELP_RANGE = builder.comment("How far from a busy player kin notice and come to help, in blocks.").defineInRange("range", 48, 8, 128);
        HELP_STALE_SECONDS = builder.comment("A player stops counting as busy this long after the last block they broke, in seconds.")
                .defineInRange("stale_seconds", 30, 5, 600);
        INVITE_MINUTES = builder.comment("How long a kin comes along after a player sneaks and right-clicks it, in minutes.")
                .defineInRange("invite_minutes", 5.0, 0.5, 120);
        builder.pop();

        builder.push("chunks");
        CHUNK_LOADING = builder.comment("Busy kin keep the chunks around them loaded, so they work on while players are far away.")
                .define("enabled", true);
        CHUNK_RADIUS = builder.comment("How many chunks around a kin stay loaded: 1 is 3x3, 2 is 5x5. 0 is only its own chunk.")
                .defineInRange("radius", 1, 0, 3);
        MAX_LOADERS = builder.comment("The most kin keeping chunks loaded at once. The busiest, furthest from players, come first.")
                .defineInRange("max_npcs", 5, 0, 100);
        WITHOUT_PLAYERS = builder.comment("Whether kin keep working, and their chunks loaded, while nobody is online.")
                .define("without_players", false);
        builder.pop();

        SPEC = builder.build();
    }

    private KinwrightConfig() {}
}
