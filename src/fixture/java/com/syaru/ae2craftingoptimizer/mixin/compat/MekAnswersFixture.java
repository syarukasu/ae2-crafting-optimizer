package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.google.gson.internal.UnsafeAllocator;
import com.syaru.ae2craftingoptimizer.compat.mekanism.RecipeAnswers;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import java.util.Arrays;
import java.util.Objects;
import java.util.Random;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The answers kept for Mekanism's recipe caches, through the hooks themselves:
 * <ul>
 *   <li>without a level nothing is learned and nothing is answered: a cache asked then may have no recipes yet, and its no
 *       would stand until the next reload;</li>
 *   <li>an answer goes by the table of every input. A cache of three inputs asks the first beside the second and the first
 *       beside the third with the same first table: of items both, only the other table tells the two questions apart;</li>
 *   <li>of 400,000 random questions every kept answer is the one learned for the same inputs in the same tables.</li>
 * </ul>
 */
public final class MekAnswersFixture {
    private static final int QUESTIONS = 400_000;
    private static final ItemStack[] STACKS = new ItemStack[5];
    /** More tables than answers are kept at once: two of them share a place for sure. */
    private static final IInputCache<?, ?, ?>[] TABLES = new IInputCache<?, ?, ?>[4_096];
    private static final int FEW = 3;
    private static Level level;

    private MekAnswersFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        level = UnsafeAllocator.INSTANCE.newInstance(ServerLevel.class);
        STACKS[0] = new ItemStack(Items.STONE);
        STACKS[1] = new ItemStack(Items.IRON_INGOT);
        STACKS[2] = new ItemStack(Items.GOLD_INGOT);
        STACKS[3] = new ItemStack(Items.ENDER_PEARL);
        STACKS[4] = ItemStack.EMPTY;
        Arrays.setAll(TABLES, table -> new ItemInputCache<>());
        withoutLevel();
        otherTables();
        sharedPlaces();
        cleared();
        int kept = random(new Random(Long.getLong("aco.bigSeed", 20_270_102L)));
        System.out.println("Mek answers fixture passed (nothing learned or answered without a level; questions told apart by the"
                + " table of every input; " + kept + " of " + QUESTIONS + " random questions answered as learned)");
    }

    private static void withoutLevel() {
        Cache cache = new Cache();
        Group group = new Group();
        int[] one = {0};
        int[] two = {0, 1};
        int[] three = {0, 1, 2};
        cache.learn(null, one, one, false);
        cache.learn(null, two, two, false);
        group.learn(null, three, three, false);
        FixtureSupport.check(cache.known(level, one, one) == null && cache.known(level, two, two) == null
                && group.known(level, three, three) == null, "a no given without a level is not kept");
        cache.learn(level, one, one, true);
        cache.learn(level, two, two, true);
        group.learn(level, three, three, true);
        FixtureSupport.check(Boolean.TRUE.equals(cache.known(level, one, one)) && Boolean.TRUE.equals(cache.known(level, two, two))
                && Boolean.TRUE.equals(group.known(level, three, three)), "an answer given in a level is kept");
        FixtureSupport.check(cache.known(null, one, one) == null && cache.known(null, two, two) == null
                && group.known(null, three, three) == null, "Mekanism answers itself without a level");
    }

    private static void otherTables() {
        int[] pair = {0, 1};
        int[] third = {0, 2};
        Cache cache = new Cache();
        cache.learn(level, pair, pair, false);
        FixtureSupport.check(cache.known(level, pair, third) == null, "the second item in another table: another question");
        cache.learn(level, pair, third, true);
        FixtureSupport.check(!Boolean.TRUE.equals(cache.known(level, pair, pair)),
                "the answer for one table is not given for the other");
        int[] three = {0, 1, 2};
        Group group = new Group();
        group.learn(level, three, three, false);
        FixtureSupport.check(group.known(level, three, new int[] {0, 2, 1}) == null,
                "the same three items with the second and third table turned round: another question");
        FixtureSupport.check(Boolean.FALSE.equals(group.known(level, three, three)), "the question learned is answered");
    }

    /** The same two items, the second in one table after the other: each answer replaces one of another table now and then. */
    private static void sharedPlaces() {
        int[] pair = {0, 1};
        Cache cache = new Cache();
        for (int table = 1; table < TABLES.length; table++) {
            int[] tables = {0, table};
            FixtureSupport.check(cache.known(level, pair, tables) == null, "table " + table + " was never asked about");
            cache.learn(level, pair, tables, table % 2 == 0);
            FixtureSupport.check(Boolean.valueOf(table % 2 == 0).equals(cache.known(level, pair, tables)), "table " + table);
        }
    }

    private static void cleared() {
        int[] one = {0};
        Cache cache = new Cache();
        cache.learn(level, one, one, true);
        cache.aco$answers().clear();
        FixtureSupport.check(cache.known(level, one, one) == null, "a reload forgets every answer");
    }

    private static int random(Random random) {
        Cache cache = new Cache();
        Group group = new Group();
        int kept = 0;
        for (int i = 0; i < QUESTIONS; i++) {
            int size = 1 + random.nextInt(3);
            int[] stacks = new int[size];
            int[] tables = new int[size];
            for (int at = 0; at < size; at++) {
                stacks[at] = random.nextInt(STACKS.length);
                tables[at] = random.nextInt(FEW);
            }
            boolean takes = takes(stacks, tables);
            Asked asked = size == 3 ? group : cache;
            Boolean known = asked.known(level, stacks, tables);
            FixtureSupport.check(known == null || known == takes, "question " + i + ": answered " + known + ", learned " + takes);
            kept += known == null ? 0 : 1;
            asked.learn(level, stacks, tables, takes);
        }
        FixtureSupport.check(kept > QUESTIONS / 4, "answers kept: " + kept);
        return kept;
    }

    /** What the recipes say: any answer, always the same for the same items in the same tables. */
    private static boolean takes(int[] stacks, int[] tables) {
        int hash = stacks.length;
        for (int at = 0; at < stacks.length; at++) {
            hash = Objects.hash(hash, stacks[at], tables[at]);
        }
        return hash * 0x9E3779B9 >>> 31 != 0;
    }

    /** Questions asked and answered through the hooks; an input by its index and that of its table. */
    private interface Asked {
        Boolean known(Level in, int[] stacks, int[] tables);

        void learn(Level in, int[] stacks, int[] tables, boolean takes);
    }

    private static CallbackInfoReturnable<Boolean> asked() {
        return new CallbackInfoReturnable<>("contains", true);
    }

    private static CallbackInfoReturnable<Boolean> answered(boolean takes) {
        return new CallbackInfoReturnable<>("contains", false, takes);
    }

    private static Boolean answer(CallbackInfoReturnable<Boolean> cir) {
        return cir.isCancelled() ? cir.getReturnValue() : null;
    }

    /** A cache asked about one input, or two. */
    private static final class Cache extends MekAnswersMixin implements Asked {
        @Override
        public Boolean known(Level in, int[] stacks, int[] tables) {
            CallbackInfoReturnable<Boolean> cir = asked();
            if (stacks.length == 1) {
                aco$knownInput(in, STACKS[stacks[0]], null, TABLES[tables[0]], null, cir);
            } else {
                aco$knownPair(in, STACKS[stacks[0]], null, TABLES[tables[0]], null, STACKS[stacks[1]], null, TABLES[tables[1]],
                        null, cir);
            }
            return answer(cir);
        }

        @Override
        public void learn(Level in, int[] stacks, int[] tables, boolean takes) {
            if (stacks.length == 1) {
                aco$learnInput(in, STACKS[stacks[0]], null, TABLES[tables[0]], null, answered(takes));
            } else {
                aco$learnPair(in, STACKS[stacks[0]], null, TABLES[tables[0]], null, STACKS[stacks[1]], null, TABLES[tables[1]],
                        null, answered(takes));
            }
        }
    }

    /** A cache asked about three inputs. */
    private static final class Group extends MekGroupAnswersMixin implements Asked, RecipeAnswers.Keeper {
        private final RecipeAnswers answers = new RecipeAnswers();

        @Override
        public RecipeAnswers aco$answers() {
            return answers;
        }

        @Override
        public Boolean known(Level in, int[] stacks, int[] tables) {
            CallbackInfoReturnable<Boolean> cir = asked();
            aco$knownGroup(in, STACKS[stacks[0]], null, TABLES[tables[0]], null, STACKS[stacks[1]], null, TABLES[tables[1]], null,
                    STACKS[stacks[2]], null, TABLES[tables[2]], null, cir);
            return answer(cir);
        }

        @Override
        public void learn(Level in, int[] stacks, int[] tables, boolean takes) {
            aco$learnGroup(in, STACKS[stacks[0]], null, TABLES[tables[0]], null, STACKS[stacks[1]], null, TABLES[tables[1]], null,
                    STACKS[stacks[2]], null, TABLES[tables[2]], null, answered(takes));
        }
    }
}
