package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEItemKey;
import appeng.crafting.pattern.AECraftingPattern;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraftforge.common.extensions.IForgeItem;
import org.apache.commons.lang3.Validate;

/** Pure native remainder metadata only; never stores stock or mutable stacks. */
public final class CraftingExecutionRemainders {
    private CraftingExecutionRemainders() {}

    private static final boolean DIRECT_PROJECTION = Boolean.getBoolean("aco.measure.directRemainderProjection");
    private static final String NATIVE_REMAINDER_PREDICATE = remainderPredicateName();
    private static final String NATIVE_REMAINDER_GETTER = remainderGetterName();

    private static final ClassValue<Boolean> NATIVE_ITEM = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                if (type.getMethod("hasCraftingRemainingItem", ItemStack.class).getDeclaringClass() != IForgeItem.class
                        || type.getMethod("getCraftingRemainingItem", ItemStack.class).getDeclaringClass() != IForgeItem.class
                        || type.getMethod("initCapabilities", ItemStack.class, net.minecraft.nbt.CompoundTag.class)
                                .getDeclaringClass() != IForgeItem.class) {
                    return false;
                }
                return NATIVE_REMAINDER_PREDICATE != null
                        && NATIVE_REMAINDER_GETTER != null
                        && type.getMethod(NATIVE_REMAINDER_PREDICATE).getDeclaringClass() == Item.class
                        && type.getMethod(NATIVE_REMAINDER_GETTER).getDeclaringClass() == Item.class;
            } catch (NoSuchMethodException absent) {
                return false;
            }
        }
    };

    private static String remainderPredicateName() {
        // Issue #249: official name and audited Forge 1.20.1 SRG name, not item IDs.
        for (String name : new String[]{"hasCraftingRemainingItem", "m_41470_"}) {
            try {
                if (Item.class.getMethod(name).getReturnType() == boolean.class) return name;
            } catch (NoSuchMethodException absent) { }
        }
        return null;
    }

    private static String remainderGetterName() {
        for (String name : new String[]{"getCraftingRemainingItem", "m_41469_"}) {
            try {
                if (Item.class.getMethod(name).getReturnType() == Item.class) return name;
            } catch (NoSuchMethodException absent) { }
        }
        return null;
    }

    public static boolean nativeRecipe(CraftingRecipe recipe) {
        return recipe != null && (recipe.getClass() == ShapedRecipe.class || recipe.getClass() == ShapelessRecipe.class);
    }

    public static boolean nativeFrame(CraftingRecipe recipe, CraftingContainer frame, int selectedSlot, Item selectedItem) {
        Class<?> nativeClass = selectedItem.getClass();
        if (!NATIVE_ITEM.get(nativeClass) || !nativeRecipe(recipe)
                || frame == null || frame.getClass() != TransientCraftingContainer.class
                || selectedSlot < 0 || selectedSlot >= frame.getContainerSize()) {
            return false;
        }
        // Issue #249: native exceptions can leave a substitute in this mutable frame.
        for (int slot = 0; slot < frame.getContainerSize(); slot++) {
            if (slot == selectedSlot) continue;
            ItemStack stack = frame.getItem(slot);
            if (stack.isEmpty()) continue;
            Class<?> itemClass = stack.getItem().getClass();
            if (itemClass == nativeClass) continue;
            if (!NATIVE_ITEM.get(itemClass)) return false;
            nativeClass = itemClass;
        }
        return true;
    }

    public static ItemStack remainder(AEItemKey selected) {
        Item item = selected.getItem();
        if (!item.hasCraftingRemainingItem()) return ItemStack.EMPTY;
        Item remainder = item.getCraftingRemainingItem();
        return remainder == null ? ItemStack.EMPTY : new ItemStack(remainder);
    }

    /** Only the audited Forge default returns a vector that AE2 immediately projects to one slot. */
    public static boolean canProjectRemainder(CraftingRecipe recipe, CraftingContainer frame, int slot) {
        return nativeRecipe(recipe) && frame != null && frame.getClass() == TransientCraftingContainer.class
                && slot >= 0 && slot < frame.getContainerSize() && PinnedRemainders.HOOKS_MATCH
                && PinnedRemainders.defaultImplementations.get(recipe.getClass());
    }

    public static ItemStack projectRemainder(CraftingContainer frame, int slot, AEItemKey selected) {
        ItemStack previous = frame.getItem(slot);
        frame.setItem(slot, selected.toStack());
        ItemStack result = DIRECT_PROJECTION ? projectItemRemainder(frame, slot)
                : project(frame.getContainerSize(), slot, frame::getItem, ItemStack.EMPTY,
                        ItemStack::hasCraftingRemainingItem, ItemStack::getCraftingRemainingItem);
        // Match AE2's successful restoration and its exception behavior.
        frame.setItem(slot, previous);
        return result;
    }

    private static ItemStack projectItemRemainder(CraftingContainer frame, int selectedSlot) {
        ItemStack result = ItemStack.EMPTY;
        for (int slot = 0, size = frame.getContainerSize(); slot < size; slot++) {
            ItemStack stack = frame.getItem(slot);
            if (stack.hasCraftingRemainingItem()) {
                ItemStack remaining = Validate.notNull(stack.getCraftingRemainingItem());
                if (slot == selectedSlot) result = remaining;
            }
        }
        return result;
    }

    static <T> T project(int size, int selected, IntFunction<T> read, T empty,
            Predicate<T> hasRemainder, UnaryOperator<T> remainder) {
        T result = empty;
        for (int slot = 0; slot < size; slot++) {
            T stack = read.apply(slot);
            if (hasRemainder.test(stack)) {
                // NonNullList.set checks this even for rows AE2 will discard.
                T remaining = Validate.notNull(remainder.apply(stack));
                if (slot == selected) result = remaining;
            }
        }
        return result;
    }

    private static final class PinnedRemainders {
        private static final boolean HOOKS_MATCH = matches(Recipe.class,
                "43c3681742a6221336a0ae583faef27a2aa8b8160e89bf9b638fd7ce708abaab",
                "1e72016d76559830e361f1b5305031ce0b572004ddba782b49b58b4dd46c005e")
                && matches(NonNullList.class,
                        "24d6d24840ca348d0097a4b15d019ffda1143ec4a321bce2fef873a157f337a8",
                        "a28b87d0adc6cd3322ec503cde40f5d867816abf1cce74527c541339fb66f3b8")
                && matches(AECraftingPattern.class,
                        "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93",
                        "9c87c763e140d2eac4e14cd37adc7792fcfb68e4a733009fc8021d80244b10bd");

        private static final ClassValue<Boolean> defaultImplementations = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                for (String name : new String[]{"getRemainingItems", "m_7457_"}) {
                    try {
                        var method = type.getMethod(name, Container.class);
                        return method.getDeclaringClass() == Recipe.class && method.isDefault();
                    } catch (NoSuchMethodException absent) {
                        // Try the other audited naming environment.
                    } catch (LinkageError | RuntimeException unavailable) {
                        return false;
                    }
                }
                return false;
            }
        };

        private static boolean matches(Class<?> owner, String production, String development) {
            try (var resource = owner.getResourceAsStream(owner.getSimpleName() + ".class")) {
                if (resource == null) return false;
                String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(resource.readAllBytes()));
                return production.equals(digest) || development.equals(digest);
            } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}

