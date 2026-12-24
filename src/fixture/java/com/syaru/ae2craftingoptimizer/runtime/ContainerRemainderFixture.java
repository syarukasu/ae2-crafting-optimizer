package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.ResolverProbe;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.snapshot;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.util.Map;
import net.minecraft.world.level.Level;

/**
 * 3.0.1: a slow-lane choice asks AE2 for its container items ({@code getRemainingKey}, which runs the
 * recipe's {@code getRemainingItems}) only once it is pushed, once per choice, in the order and with the
 * templates the choice took them; a choice made by a task visit whose providers take nothing asks nothing.
 * The container items found are AE2's (compared with {@code extractPatternInputs} in
 * {@link InputResolverFixture}).
 */
public final class ContainerRemainderFixture {
    private ContainerRemainderFixture() {
    }

    public static void main(String[] args) {
        AEKey wood = key("wood");
        AEKey axe = key("axe");
        Counted saw = new Counted(wood, axe);
        Counted nail = new Counted(key("nail"), null);
        IPatternDetails details = pattern(saw, nail);
        BigCountTable table = new BigCountTable();
        table.addLong(KeyIndex.GLOBAL.idOf(wood), 10);
        table.addLong(KeyIndex.GLOBAL.idOf(nail.key), 10);
        ResolverProbe probe = new ResolverProbe(table);
        check(probe.resolve(details, 64) == 10 && probe.resolve(details, 64) == 10, "two visits choose 10 copies");
        check(saw.asked + nail.asked == 0, "a choice nobody took asked AE2 for no container item");
        Map<AEKey, Long> containers = snapshot(probe.containers());
        check(containers.equals(Map.of(axe, 1L)), "one copy leaves the axe: " + containers);
        check(saw.asked == 1 && nail.asked == 1, "a pushed choice asks once per template it took");
        probe.containers();
        check(saw.asked == 1 && nail.asked == 1, "a choice pushed to several providers asks once");
        probe.take(4);
        check(probe.resolve(details, 64) == 6 && snapshot(probe.containers()).equals(Map.of(axe, 1L)),
                "the next choice asks again: " + saw.asked);
        check(saw.asked == 2 && nail.asked == 2, "every choice that is pushed asks once");
        System.out.println("3.0.1 container remainder fixture passed (asked only for pushed choices, once each)");
    }

    private static AEKey key(String name) {
        AEKey key = new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
        KeyIndex.GLOBAL.idOf(key);
        return key;
    }

    private static IPatternDetails pattern(IPatternDetails.IInput... inputs) {
        return new IPatternDetails() {
            @Override
            public AEItemKey getDefinition() {
                return null;
            }

            @Override
            public IInput[] getInputs() {
                return inputs;
            }

            @Override
            public GenericStack[] getOutputs() {
                return new GenericStack[0];
            }
        };
    }

    /** One exact input that counts AE2's remainder questions. */
    private static final class Counted implements IPatternDetails.IInput {
        final AEKey key;
        private final AEKey remaining;
        int asked;

        Counted(AEKey key, AEKey remaining) {
            this.key = key;
            this.remaining = remaining;
        }

        @Override
        public GenericStack[] getPossibleInputs() {
            return new GenericStack[] {new GenericStack(key, 1)};
        }

        @Override
        public long getMultiplier() {
            return 1;
        }

        @Override
        public boolean isValid(AEKey input, Level level) {
            return input == key;
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            asked++;
            return remaining;
        }
    }
}
