package com.example.kinwright.director;

import net.minecraft.core.BlockPos;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What a kin is doing right now. Kept only while the game runs: after a restart, it decides again. */
public final class Brain {
    private static final long SITES_FOR = 60 * 20;

    Option goal = Option.idle(Scoring.IDLE, "just arrived");
    Phase phase = Phase.NONE;
    long phaseSince;
    /** Where it walks to in {@link Phase#GO} and {@link Phase#RETURN}. */
    @Nullable BlockPos target;
    /** Whom it visits. */
    @Nullable UUID player;
    /** How many of the supply to bring home this trip. */
    int amount;
    /** Thinks in a row that its Mobwright job found nothing to do. */
    int idleThinks;
    /** Its NPC was in the world since the game started. */
    boolean seen;
    /** It was woken up by its chunk being loaded. */
    boolean woke;
    /** It isn't woken up again to gather before this. */
    long noWakeUntil;
    /** What it answers when asked what it's doing, while the director walks it around. */
    String saying = "";
    /** A trip that found nothing: it doesn't go for this supply again before then. */
    final Map<Supply, Long> emptyUntil = new EnumMap<>(Supply.class);
    /** The player who asked it for a hand, until {@link #invitedUntil}. */
    @Nullable UUID invitedBy;
    long invitedUntil;
    /** When a player last asked it along or let it go. */
    long askedAt = Long.MIN_VALUE / 2;
    /** When it last said out loud that it's helping, and with what. */
    long spokeAt = Long.MIN_VALUE / 2;
    @Nullable Activity saidFor;
    /** It ran out of something for this building that it can't make: it waits until then, and says what for. */
    final Map<String, Long> buildWaitUntil = new java.util.HashMap<>();
    String buildWaitWhy = "";
    /** How much of each supply its building still takes, from the last think. */
    Map<Supply, Integer> forBuild = Map.of();
    /** What it last asked players to bring, and when. */
    String buildAsked = "";
    long buildAskedAt = Long.MIN_VALUE / 2;
    /** Where its next building would go, looked for again every minute like {@link #site}. */
    @Nullable private BuildSites.Site buildSite;
    @Nullable private String buildSiteFor;
    private long buildSiteAt;
    /** How much of each supply it carried at the last think, to count what it gathers. */
    final Map<Supply, Integer> carried = new EnumMap<>(Supply.class);
    /** The next achievement it could earn with each counter, from the last think. */
    Map<com.example.kinwright.achieve.Counter, com.example.kinwright.achieve.Achievements.Next> goals = Map.of();
    /** The help goal it last counted for its achievements. */
    @Nullable String countedHelp;
    /** With Worldwright: the faction it sides with, and whether its home is fought over, from the last think. */
    @Nullable String faction;
    boolean attacked;
    /** What it thought of last time, best first, for /kin why. */
    List<Option> lastOptions = List.of();
    private final Map<Supply, Sites.Site> sites = new EnumMap<>(Supply.class);
    /** When it last looked, or -1 if it should look again. */
    private long sitesAt = -1;

    public Option goal() { return goal; }

    public Phase phase() { return phase; }

    @Nullable
    public String faction() { return faction; }

    public List<Option> lastOptions() { return lastOptions; }

    @Nullable
    public BlockPos target() { return target; }

    @Nullable
    public UUID player() { return player; }

    /** The player who asked it along, if that's still on. */
    @Nullable
    public UUID invitedBy(long now) { return invitedBy != null && now < invitedUntil ? invitedBy : null; }

    void setPhase(Phase phase, long now) {
        this.phase = phase;
        this.phaseSince = now;
    }

    /** Places to gather, looked for again every minute. */
    Sites.Site site(Supply supply, long now, java.util.function.Supplier<Sites.Site> find) {
        if (sitesAt < 0 || now - sitesAt > SITES_FOR) {
            sites.clear();
            sitesAt = now;
        }
        return sites.computeIfAbsent(supply, each -> find.get());
    }

    BuildSites.Site buildSite(String key, long now, java.util.function.Supplier<BuildSites.Site> find) {
        if (buildSite == null || !key.equals(buildSiteFor) || now - buildSiteAt > SITES_FOR) {
            buildSite = find.get();
            buildSiteFor = key;
            buildSiteAt = now;
        }
        return buildSite;
    }

    /** That place had nothing: it looks again next time. */
    void forgetSites() { sitesAt = -1; }
}
