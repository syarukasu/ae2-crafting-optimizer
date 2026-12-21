package com.syaru.ae2craftingoptimizer.compat;

import mekanism.common.content.blocktype.FactoryType;
import mekanism.common.recipe.MekanismRecipeType;
import mekanism.common.tile.factory.TileEntityCombiningFactory;
import mekanism.common.tile.factory.TileEntityFactory;
import mekanism.common.tile.factory.TileEntityItemStackGasToItemStackFactory;
import mekanism.common.tile.factory.TileEntityItemStackToItemStackFactory;
import mekanism.common.tile.factory.TileEntityMetallurgicInfuserFactory;
import mekanism.common.tile.factory.TileEntitySawingFactory;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The answers of a Mekanism factory's {@code isValidInputItem} ({@code MekInputCacheMixin}), kept until Mekanism drops
 * its recipe caches ({@code MekanismRecipeType.clearCache}, hooked by {@code MekRecipeFlushMixin}). Each audited factory
 * answers with its recipe type's input cache alone ({@code containsRecipe}, {@code containsRecipeA}), whose answer is a
 * function of the stack while Mekanism's caches stand; the recipe type is a function of the factory's class and its
 * factory type. So an answer is kept under (class, factory type, item, count) only for a stack that is the item and its
 * count and nothing else: not empty, no tag, no serializable capability data. Anything else (another class, a client
 * level, a tagged stack) asks Mekanism every time. Only the server thread keeps answers; a clear from any thread (the
 * client's recipe sync clears the same caches) is seen as a new generation before the next answer is used or kept.
 */
public final class FactoryInputs {
    public static final byte UNKNOWN = AnswerTable.UNKNOWN;
    public static final byte VALID = 1;
    private static final byte INVALID = 0;
    private static final Class<?>[] AUDITED = {TileEntityItemStackToItemStackFactory.class,
        TileEntityItemStackGasToItemStackFactory.class, TileEntityCombiningFactory.class,
        TileEntityMetallurgicInfuserFactory.class, TileEntitySawingFactory.class};
    private static final AnswerTable ANSWERS = new AnswerTable();

    private FactoryInputs() {
    }

    /** What {@code tile} answered for {@code stack} in this generation: {@link #VALID}, 0, or {@link #UNKNOWN}. */
    public static byte known(Object tile, ItemStack stack) {
        long key = key(tile, stack);
        return key == AnswerTable.NONE ? UNKNOWN : ANSWERS.get(key);
    }

    /** Keeps {@code tile}'s answer for {@code stack}, unless a clear came between the question and the answer. */
    public static void learn(Object tile, ItemStack stack, boolean valid) {
        long key = key(tile, stack);
        if (key != AnswerTable.NONE) {
            ANSWERS.keep(key, valid ? VALID : INVALID);
        }
    }

    /** Mekanism dropped its recipe caches (any thread): every answer kept so far is void. */
    public static void flush() {
        ANSWERS.expire();
    }

    /** The answer's key, or {@link AnswerTable#NONE} when the answer is not kept. */
    private static long key(Object tile, ItemStack stack) {
        int table = Flushed.ON && tile instanceof TileEntityFactory<?> factory ? table(factory) : -1;
        if (table < 0 || !AnswerTable.plain(stack)) {
            return AnswerTable.NONE;
        }
        return AnswerTable.key(table, BuiltInRegistries.ITEM.getId(stack.getItem()), stack.getCount());
    }

    /** The table of an audited factory's exact class and its factory type on a server level, or -1. */
    private static int table(TileEntityFactory<?> factory) {
        Level level = factory.getLevel();
        return level == null || level.isClientSide() ? -1 : audited(factory);
    }

    private static int audited(TileEntityFactory<?> factory) {
        Class<?> type = factory.getClass();
        FactoryType kind = factory.getFactoryType();
        for (int i = 0; i < AUDITED.length; i++) {
            if (AUDITED[i] == type && kind != null) {
                return i * FactoryType.values().length + kind.ordinal();
            }
        }
        return -1;
    }

    /** Whether the flush hook applied (the sign on Mekanism's recipe type), read once. */
    private static final class Flushed {
        static final boolean ON = flushed();

        private Flushed() {
        }

        private static boolean flushed() {
            try {
                return RecipeFlushes.class.isAssignableFrom(MekanismRecipeType.class);
            } catch (NoClassDefFoundError | NoSuchFieldError incompatible) {
                return false;
            }
        }
    }
}
