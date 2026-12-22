package com.example.kinwright;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Runs test code on the game's own thread, with the worlds loaded. The test world is flat: the grass is at y -61. */
public record TestWorld(MinecraftServer server) {
    public TestWorld {
        MinecraftServer game = server;
        game.submit(() -> {
            if (game.overworld() != null) return;
            try {
                Method loadLevel = MinecraftServer.class.getDeclaredMethod("loadLevel");
                loadLevel.setAccessible(true);
                loadLevel.invoke(game);
                game.markWorldsDirty(); // otherwise the server keeps ticking its old, empty list of worlds
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }

    public <T> T call(Function<ServerLevel, T> work) {
        return server.submit(() -> work.apply(server.overworld())).orTimeout(60, TimeUnit.SECONDS).join();
    }

    public void run(java.util.function.Consumer<ServerLevel> work) {
        call(level -> {
            work.accept(level);
            return null;
        });
    }

    /** Waits until the game has run this many more full ticks. */
    public void ticks(int amount) {
        int until = server.getTickCount() + amount + 1;
        long giveUp = System.currentTimeMillis() + 60_000;
        while (server.getTickCount() < until) {
            if (System.currentTimeMillis() > giveUp) throw new AssertionError("the test server stopped ticking");
            Thread.onSpinWait();
        }
    }

    /** Lets the game run until this is true, checked on the game's thread. False if it took longer than {@code ticks}. */
    public boolean waitFor(int ticks, BooleanSupplier done) {
        for (int waited = 0; waited < ticks; waited += 20) {
            if (call(level -> done.getAsBoolean())) return true;
            ticks(20);
        }
        return call(level -> done.getAsBoolean());
    }
}
