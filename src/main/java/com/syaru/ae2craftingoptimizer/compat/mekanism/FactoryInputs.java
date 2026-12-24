package com.syaru.ae2craftingoptimizer.compat.mekanism;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.concurrent.atomic.AtomicInteger;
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
import net.minecraftforge.common.capabilities.CapabilityDispatcher;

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
    public static final byte UNKNOWN = Answers.UNKNOWN;
    public static final byte VALID = 1;
    private static final byte INVALID = 0;
    private static final Class<?>[] AUDITED = {TileEntityItemStackToItemStackFactory.class,
        TileEntityItemStackGasToItemStackFactory.class, TileEntityCombiningFactory.class,
        TileEntityMetallurgicInfuserFactory.class, TileEntitySawingFactory.class};
    private static final Answers ANSWERS = new Answers();

    private FactoryInputs() {
    }

    /** What {@code tile} answered for {@code stack} in this generation: {@link #VALID}, 0, or {@link #UNKNOWN}. */
    public static byte known(Object tile, ItemStack stack) {
        long key = key(tile, stack);
        return key == Answers.NONE ? UNKNOWN : ANSWERS.get(key);
    }

    /** Keeps {@code tile}'s answer for {@code stack}, unless a clear came between the question and the answer. */
    public static void learn(Object tile, ItemStack stack, boolean valid) {
        long key = key(tile, stack);
        if (key != Answers.NONE) {
            ANSWERS.keep(key, valid ? VALID : INVALID);
        }
    }

    /** Mekanism dropped its recipe caches (any thread): every answer kept so far is void. */
    public static void flush() {
        ANSWERS.expire();
    }

    /** The answer's key, or {@link Answers#NONE} when the answer is not kept. */
    private static long key(Object tile, ItemStack stack) {
        int table = Flushed.ON && tile instanceof TileEntityFactory<?> factory ? table(factory) : -1;
        if (table < 0 || !Answers.plain(stack)) {
            return Answers.NONE;
        }
        return Answers.key(table, BuiltInRegistries.ITEM.getId(stack.getItem()), stack.getCount());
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
                return Flushes.class.isAssignableFrom(MekanismRecipeType.class);
            } catch (NoClassDefFoundError | NoSuchFieldError incompatible) {
                return false;
            }
        }
    }

    /**
     * Added to Mekanism's recipe type by {@code MekRecipeFlushMixin}, whose hook on
     * {@code MekanismRecipeType.clearCache} drops {@link FactoryInputs}' answers whenever Mekanism drops its recipe
     * caches: the sign {@link FactoryInputs} reads before it keeps any answer.
     */
    public interface Flushes {
    }

    /**
     * Yes-or-no answers kept per key for one generation ({@link FactoryInputs}): a clear from any thread
     * ({@link #expire}) starts a new generation, seen before the next answer is used or kept; an answer is kept only
     * when no clear came between its question ({@link #get}) and its answer ({@link #keep}). Used on one thread (the
     * server's); at most {@link #LIMIT} answers, then they are dropped and asked again.
     */
    static final class Answers {
        static final byte UNKNOWN = -1;
        static final int LIMIT = 1 << 14;
        /** No key: the answer is not kept. */
        static final long NONE = Long.MIN_VALUE;
        private final Long2ByteOpenHashMap kept = new Long2ByteOpenHashMap();
        private final AtomicInteger generation = new AtomicInteger();
        private int seen;
        private int asked = -1;

        Answers() {
            kept.defaultReturnValue(UNKNOWN);
        }

        /**
         * The key of table {@code table} (0 to 63), item id {@code item} (0 to 2^26 - 1) and count; {@link #NONE}
         * outside.
         */
        static long key(int table, int item, int count) {
            if (table < 0 || table >= 1 << 6 || item < 0 || item >= 1 << 26 || count <= 0) {
                return NONE;
            }
            return (long) table << 58 | (long) item << 32 | (count & 0xFFFF_FFFFL);
        }

        /** A stack that is its item and count and nothing else: not empty, no tag, no serializable capability data. */
        static boolean plain(ItemStack stack) {
            return !stack.isEmpty() && !stack.hasTag() && stack.areCapsCompatible((CapabilityDispatcher) null);
        }

        /** The answer kept for {@code key} in this generation, or {@link #UNKNOWN}. */
        byte get(long key) {
            current();
            asked = seen;
            return kept.get(key);
        }

        /** Keeps {@code answer} for {@code key}, unless a clear came since the question. */
        void keep(long key, byte answer) {
            current();
            if (asked == seen) {
                if (kept.size() >= LIMIT) {
                    kept.clear();
                }
                kept.put(key, answer);
            }
            asked = -1;
        }

        /** Every answer kept so far is void (callable from any thread). */
        void expire() {
            generation.incrementAndGet();
        }

        int size() {
            return kept.size();
        }

        private void current() {
            int now = generation.get();
            if (now != seen) {
                kept.clear();
                seen = now;
            }
        }
    }
}
