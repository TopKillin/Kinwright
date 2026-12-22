package com.example.kinwright.director;

import com.example.mobwright.work.Job;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import javax.annotation.Nullable;
import java.util.Locale;

/** Something a kin keeps a stock of at home, and the Mobwright job that gets more of it. */
public enum Supply {
    WOOD(64) {
        @Override
        public boolean is(ItemStack stack) { return stack.is(ItemTags.LOGS); }

        @Override
        public Job job() { return new Job.Lumberjack(); }

        @Override
        public String going() { return "I'm off to cut some wood."; }
    },
    STONE(64) {
        @Override
        public boolean is(ItemStack stack) { return stack.is(ItemTags.STONE_TOOL_MATERIALS); }

        @Override
        public Job job() { return new Job.Miner(state -> state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.COBBLESTONE)); }

        @Override
        public String going() { return "I'm going to get some stone."; }
    },
    FOOD(16) {
        @Override
        public boolean is(ItemStack stack) { return stack.has(DataComponents.FOOD) || stack.is(Items.WHEAT); }

        @Override
        public Job job() { return new Job.Farmer(); }

        @Override
        public String going() { return "I'm going to see to the fields."; }
    };

    /** How many it wants at home when its kin file doesn't say. */
    public final int normally;

    Supply(int normally) { this.normally = normally; }

    public abstract boolean is(ItemStack stack);

    /** A new Mobwright job that gets it. */
    public abstract Job job();

    /** What it says when it sets off. */
    public abstract String going();

    public String id() { return name().toLowerCase(Locale.ROOT); }

    @Nullable
    public static Supply byId(String id) {
        for (Supply supply : values()) if (supply.id().equals(id.toLowerCase(Locale.ROOT))) return supply;
        return null;
    }
}
