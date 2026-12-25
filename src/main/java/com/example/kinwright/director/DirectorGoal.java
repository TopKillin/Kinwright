package com.example.kinwright.director;

import com.example.kinwright.Rules;
import com.example.mobwright.npc.Conversations;
import com.example.mobwright.npc.NpcEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Walks a kin where the director sends it: out to gather, home again, or to a player. It's added to every kin's
 * Mobwright goals, ahead of its work and walking home, and stands aside while a player talks to it.
 */
public final class DirectorGoal extends Goal {
    public static final int PRIORITY = 2;
    /** A path only goes about as far as the NPC can see, so long walks are cut into steps this long. */
    private static final int STEP = 14;
    /** Ticks without getting closer before it gives up walking and appears there. */
    private static final int STUCK = 400;
    private static final int CHAT_TICKS = 80;
    /** A kin that comes along keeps about this far behind. */
    private static final double FOLLOW_CLOSE = 4;

    private final NpcEntity npc;
    private double closest;
    private int stuck;
    private int ticks;

    public DirectorGoal(NpcEntity npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Nullable
    private Brain brain() { return PlayerDirector.brainOf(npc); }

    private boolean wanted() {
        Brain brain = brain();
        return brain != null && brain.phase.directed && Conversations.listenerOf(npc) == null;
    }

    @Override
    public boolean canUse() { return wanted(); }

    @Override
    public boolean canContinueToUse() { return wanted(); }

    @Override
    public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public void start() {
        closest = Double.MAX_VALUE;
        stuck = 0;
        ticks = 0;
    }

    @Override
    public void tick() {
        Brain brain = brain();
        if (brain == null) return;
        // Mobwright's work goal still looks for work now and then, and would answer with what it found.
        if (ticks++ % 20 == 0 && !brain.saying.isEmpty()) npc.worker().say(brain.saying);
        if (brain.phase == Phase.CHAT) {
            npc.getNavigation().stop();
            ServerPlayer player = PlayerDirector.playerOf(npc, brain);
            if (player != null) npc.getLookControl().setLookAt(player, 30, 30);
            if (npc.level().getGameTime() - brain.phaseSince >= CHAT_TICKS) PlayerDirector.chatOver(npc, brain);
            return;
        }
        Vec3 goal = goal(brain);
        if (goal == null) {
            PlayerDirector.lost(npc, brain);
            return;
        }
        double x = goal.x - npc.getX();
        double z = goal.z - npc.getZ();
        double distance = Math.sqrt(x * x + z * z);
        boolean visiting = brain.phase == Phase.VISIT || brain.phase == Phase.JOIN || brain.phase == Phase.FOLLOW;
        if (brain.phase == Phase.FOLLOW && distance <= FOLLOW_CLOSE) {
            // Close enough: it waits, watching where they go.
            npc.getNavigation().stop();
            closest = Double.MAX_VALUE;
            stuck = 0;
            ServerPlayer player = PlayerDirector.playerOf(npc, brain);
            if (player != null) npc.getLookControl().setLookAt(player, 30, 30);
            return;
        }
        if (brain.phase != Phase.FOLLOW && distance <= (visiting ? 3 : 2.5) && Math.abs(goal.y - npc.getY()) <= 3) {
            npc.getNavigation().stop();
            closest = Double.MAX_VALUE;
            PlayerDirector.arrived(npc, brain);
            return;
        }
        npc.getLookControl().setLookAt(goal.x, goal.y + 1, goal.z);
        if (distance < closest - 1) {
            closest = distance;
            stuck = 0;
        } else if (++stuck > STUCK || visiting && distance > Rules.current().farBlocks()) {
            stuck = 0;
            closest = Double.MAX_VALUE;
            PlayerDirector.skipAhead(npc, brain, goal);
            return;
        }
        if (ticks % 20 != 1 && !npc.getNavigation().isDone()) return;
        double speed = brain.phase == Phase.FOLLOW && distance > 10 ? 1.3 : visiting ? 1.15 : 1;
        Vec3 step = distance > STEP + 4 ? LandRandomPos.getPosTowards(npc, STEP, 7, goal) : null;
        if (step != null) npc.getNavigation().moveTo(step.x, step.y, step.z, speed);
        else npc.getNavigation().moveTo(goal.x, goal.y, goal.z, speed);
    }

    @Nullable
    private Vec3 goal(Brain brain) {
        if (brain.phase == Phase.VISIT || brain.phase == Phase.JOIN || brain.phase == Phase.FOLLOW) {
            ServerPlayer player = PlayerDirector.playerOf(npc, brain);
            return player == null ? null : player.position();
        }
        BlockPos target = brain.target;
        return target == null ? null : Vec3.atBottomCenterOf(target);
    }

    @Override
    public void stop() { npc.getNavigation().stop(); }
}
