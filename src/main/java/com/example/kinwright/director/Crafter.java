package com.example.kinwright.director;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Crafting with what's in the chests at home, like a player at a crafting table: logs into planks, planks into stairs.
 * Only the game's own crafting recipes, and none that leave something behind, like a bucket.
 */
public final class Crafter {
    /** It crafts what goes into something too, this many steps back: planks for stairs, but not logs for planks for stairs for... */
    private static final int DEPTH = 2;
    /** The most it crafts in one go. */
    private static final int MOST_CRAFTS = 64;

    private Crafter() {}

    /** Looking through every recipe is slow, so what's found is kept until the recipes change, like after /reload. */
    private static final Map<Item, List<CraftingRecipe>> FOUND = new HashMap<>();
    @Nullable private static Object foundIn;

    private static List<CraftingRecipe> recipesFor(ServerLevel level, Item item) {
        if (foundIn != level.getRecipeManager()) {
            FOUND.clear();
            foundIn = level.getRecipeManager();
        }
        return FOUND.computeIfAbsent(item, each -> lookUp(level, each));
    }

    private static List<CraftingRecipe> lookUp(ServerLevel level, Item item) {
        List<CraftingRecipe> found = new ArrayList<>();
        for (RecipeHolder<CraftingRecipe> holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            if (recipe instanceof CustomRecipe || recipe.getIngredients().stream().allMatch(Ingredient::isEmpty)) continue;
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (!result.is(item)) continue;
            boolean leavesSomething = recipe.getIngredients().stream()
                    .anyMatch(ingredient -> java.util.Arrays.stream(ingredient.getItems()).anyMatch(stack -> stack.getItem().hasCraftingRemainingItem(stack)));
            if (!leavesSomething) found.add(recipe);
        }
        // The plainest first: fewest kinds of things going in.
        found.sort(Comparator.comparingInt(recipe -> (int) recipe.getIngredients().stream().filter(each -> !each.isEmpty()).count()));
        return found;
    }

    /**
     * Makes up to this many from what's in the chests, and puts them there.
     *
     * @param keep of these items, it leaves at least this many alone: they're needed as they are
     * @return how many it made
     */
    public static int craft(ServerLevel level, List<Container> chests, Item item, int wanted, Map<Item, Integer> keep) {
        return craft(level, chests, item, wanted, keep, 0);
    }

    private static int craft(ServerLevel level, List<Container> chests, Item item, int wanted, Map<Item, Integer> keep, int depth) {
        int made = 0;
        for (CraftingRecipe recipe : recipesFor(level, item)) {
            ItemStack result = recipe.getResultItem(level.registryAccess());
            int crafts = Math.min(MOST_CRAFTS, (wanted - made + result.getCount() - 1) / result.getCount());
            if (crafts <= 0) break;
            if (depth + 1 < DEPTH) makeParts(level, chests, recipe, crafts, keep, depth);
            int done = 0;
            while (done < crafts && take(chests, recipe.getIngredients(), keep)) {
                put(chests, result.copy());
                done++;
            }
            made += done * result.getCount();
            if (made >= wanted) break;
        }
        return made;
    }

    /** Crafts what it's short of to follow this recipe so many times, if it can. */
    private static void makeParts(ServerLevel level, List<Container> chests, CraftingRecipe recipe, int crafts, Map<Item, Integer> keep, int depth) {
        Map<Ingredient, Integer> needed = new HashMap<>();
        for (Ingredient ingredient : recipe.getIngredients()) if (!ingredient.isEmpty()) needed.merge(ingredient, crafts, Integer::sum);
        needed.forEach((ingredient, amount) -> {
            int have = 0;
            for (ItemStack option : ingredient.getItems()) have += Math.max(0, Supplies.count(chests, option.getItem()) - keep.getOrDefault(option.getItem(), 0));
            if (have >= amount) return;
            for (ItemStack option : ingredient.getItems()) {
                have += craft(level, chests, option.getItem(), amount - have, keep, depth + 1);
                if (have >= amount) return;
            }
        });
    }

    /** Takes one of each ingredient out of the chests, or nothing at all if something is missing. */
    private static boolean take(List<Container> chests, List<Ingredient> ingredients, Map<Item, Integer> keep) {
        Map<Container, Map<Integer, Integer>> taking = new HashMap<>();
        Map<Item, Integer> spare = new HashMap<>();
        for (Ingredient ingredient : ingredients) {
            if (ingredient.isEmpty()) continue;
            boolean found = false;
            search:
            for (Container chest : chests) {
                for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                    ItemStack stack = chest.getItem(slot);
                    if (stack.isEmpty() || !ingredient.test(stack)) continue;
                    int already = taking.getOrDefault(chest, Map.of()).getOrDefault(slot, 0);
                    if (stack.getCount() - already <= 0) continue;
                    Item each = stack.getItem();
                    int left = spare.computeIfAbsent(each, it -> Supplies.count(chests, it) - keep.getOrDefault(it, 0));
                    if (left <= 0) continue;
                    spare.put(each, left - 1);
                    taking.computeIfAbsent(chest, it -> new HashMap<>()).merge(slot, 1, Integer::sum);
                    found = true;
                    break search;
                }
            }
            if (!found) return false;
        }
        taking.forEach((chest, slots) -> slots.forEach((slot, amount) -> chest.removeItem(slot, amount)));
        return true;
    }

    /** Into the first chest with room. If there's none at all, it ends up on the floor by the first chest. */
    private static void put(List<Container> chests, ItemStack stack) {
        for (Container chest : chests) {
            for (int slot = 0; slot < chest.getContainerSize() && !stack.isEmpty(); slot++) {
                ItemStack there = chest.getItem(slot);
                if (!there.isEmpty() && ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < there.getMaxStackSize()) {
                    int moved = Math.min(stack.getCount(), there.getMaxStackSize() - there.getCount());
                    there.grow(moved);
                    stack.shrink(moved);
                    chest.setChanged();
                }
            }
        }
        for (Container chest : chests) {
            for (int slot = 0; slot < chest.getContainerSize() && !stack.isEmpty(); slot++) {
                if (!chest.getItem(slot).isEmpty()) continue;
                chest.setItem(slot, stack.split(stack.getMaxStackSize()));
            }
        }
        if (!stack.isEmpty() && !chests.isEmpty() && chests.get(0) instanceof BlockEntity chest && chest.getLevel() != null) {
            Containers.dropItemStack(chest.getLevel(), chest.getBlockPos().getX(), chest.getBlockPos().getY() + 1, chest.getBlockPos().getZ(), stack);
        }
    }

    /**
     * Which supply this is made of, and how much of it makes this many, so kin know what to gather. Null if it's not made of
     * wood or stone by crafting, like glass.
     */
    @Nullable
    public static Made madeOf(ServerLevel level, Item item, int amount) { return madeOf(level, item, amount, 0); }

    /** @param raw what it's made of in the end, like spruce logs for spruce stairs */
    public record Made(Supply supply, int amount, Item raw) {}

    @Nullable
    private static Made madeOf(ServerLevel level, Item item, int amount, int depth) {
        for (Supply supply : Supply.values()) if (supply.is(new ItemStack(item))) return new Made(supply, amount, item);
        if (depth >= DEPTH) return null;
        for (CraftingRecipe recipe : recipesFor(level, item)) {
            int crafts = (amount + recipe.getResultItem(level.registryAccess()).getCount() - 1) / recipe.getResultItem(level.registryAccess()).getCount();
            // The same thing in several places counts together: eight planks for a chest are two logs, not eight.
            Map<Item, Integer> parts = new LinkedHashMap<>();
            Map<Item, Ingredient> ingredients = new HashMap<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty() || ingredient.getItems().length == 0) continue;
                Item first = ingredient.getItems()[0].getItem();
                parts.merge(first, crafts, Integer::sum);
                ingredients.putIfAbsent(first, ingredient);
            }
            Made total = null;
            boolean all = !parts.isEmpty();
            for (Map.Entry<Item, Integer> part : parts.entrySet()) {
                Made made = null;
                for (ItemStack option : ingredients.get(part.getKey()).getItems()) {
                    made = madeOf(level, option.getItem(), part.getValue(), depth + 1);
                    if (made != null) break;
                }
                if (made == null || total != null && total.supply() != made.supply()) {
                    all = false;
                    break;
                }
                total = new Made(made.supply(), (total == null ? 0 : total.amount()) + made.amount(), total == null ? made.raw() : total.raw());
            }
            if (all && total != null) return total;
        }
        return null;
    }
}
