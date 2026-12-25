package com.example.kinwright;

/**
 * The numbers the director uses, from {@link KinwrightConfig}. Tests set {@link #testing} instead.
 * Times are in ticks.
 */
public record Rules(boolean enabled, int thinkTicks,
                    int chestRange, int siteRange, int gatherTicks,
                    long lonelyTicks, double hurtBelow, long diedTicks, int farBlocks,
                    boolean chunkLoading, int chunkRadius, int maxLoaders, boolean withoutPlayers,
                    boolean helping, int helpRange, long helpStaleTicks, long inviteTicks) {
    private static final int MINUTE = 20 * 60;

    /** For tests: used instead of the config file when set. */
    public static Rules testing;

    public static final Rules DEFAULT = new Rules(true, 100, 12, 64, 5 * MINUTE, 20 * MINUTE, 0.5, 5 * MINUTE, 96, true, 1, 5, false,
            true, 48, 30 * 20, 5 * MINUTE);

    public static Rules current() {
        if (testing != null) return testing;
        if (!KinwrightConfig.SPEC.isLoaded()) return DEFAULT;
        return new Rules(KinwrightConfig.DIRECTOR.get(), KinwrightConfig.THINK_SECONDS.get() * 20,
                KinwrightConfig.CHEST_RANGE.get(), KinwrightConfig.SITE_RANGE.get(), KinwrightConfig.GATHER_MINUTES.get() * MINUTE,
                (long) (KinwrightConfig.LONELY_MINUTES.get() * MINUTE), KinwrightConfig.HURT_BELOW.get(),
                (long) (KinwrightConfig.DIED_MINUTES.get() * MINUTE), KinwrightConfig.FAR_BLOCKS.get(),
                KinwrightConfig.CHUNK_LOADING.get(), KinwrightConfig.CHUNK_RADIUS.get(), KinwrightConfig.MAX_LOADERS.get(),
                KinwrightConfig.WITHOUT_PLAYERS.get(), KinwrightConfig.HELPING.get(), KinwrightConfig.HELP_RANGE.get(),
                KinwrightConfig.HELP_STALE_SECONDS.get() * 20L, (long) (KinwrightConfig.INVITE_MINUTES.get() * MINUTE));
    }

    public Rules withChunks(boolean loading, int radius, int max, boolean withoutPlayers) {
        return new Rules(enabled, thinkTicks, chestRange, siteRange, gatherTicks, lonelyTicks, hurtBelow, diedTicks, farBlocks,
                loading, radius, max, withoutPlayers, helping, helpRange, helpStaleTicks, inviteTicks);
    }

    public Rules withLonely(long ticks) {
        return new Rules(enabled, thinkTicks, chestRange, siteRange, gatherTicks, ticks, hurtBelow, diedTicks, farBlocks,
                chunkLoading, chunkRadius, maxLoaders, withoutPlayers, helping, helpRange, helpStaleTicks, inviteTicks);
    }

    public Rules withHelp(boolean helping, int range, long staleTicks, long inviteTicks) {
        return new Rules(enabled, thinkTicks, chestRange, siteRange, gatherTicks, lonelyTicks, hurtBelow, diedTicks, farBlocks,
                chunkLoading, chunkRadius, maxLoaders, withoutPlayers, helping, range, staleTicks, inviteTicks);
    }
}
