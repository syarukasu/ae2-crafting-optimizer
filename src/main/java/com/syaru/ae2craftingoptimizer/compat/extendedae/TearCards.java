package com.syaru.ae2craftingoptimizer.compat.extendedae;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import com.lhy.ae2utility.card.NbtTearCardThreadLocal;
import com.lhy.ae2utility.card.NbtTearFilter;
import com.lhy.ae2utility.card.NbtTearPatternContext;
import com.lhy.ae2utility.card.NbtTearScope;
import com.lhy.ae2utility.card.NbtTearSimulationEnv;
import com.lhy.ae2utility.integration.ae2.NbtTearLogicAccess;
import com.syaru.ae2craftingoptimizer.api.KeyVariants;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;

/**
 * AE2 Utility's NBT tear card (1.20.1.3): a provider that holds one takes inputs and gives back outputs that differ in
 * NBT from its patterns. AE2 Utility says so where AE2 asks a pattern's slot whether it takes a key, if it is told which
 * pattern and network the question is about ({@link #asking}); ACO tells it wherever it asks one, plans count a pattern's
 * output as the variant asked of it ({@link #variant}), and an arrival out of such a provider stands for the key awaited
 * ({@link #stands}). No class of the mod is loaded without its hooks.
 */
public final class TearCards {
    /** Whether AE2 Utility's tear card is there at all. */
    public static final boolean ACTIVE = ForeignMixins.tearCards();

    private TearCards() {
    }

    /** The questions asked until it is closed are about one pattern in one network. */
    public static final class Scope implements KeyVariants.Scope {
        private final NbtTearScope network;
        private final NbtTearScope pattern;

        private Scope(NbtTearScope network, NbtTearScope pattern) {
            this.network = network;
            this.pattern = pattern;
        }

        @Override
        public void close() {
            pattern.close();
            network.close();
        }
    }

    /** From now on this thread asks the slots of {@code details} in {@code service}'s network; null where no card can be. */
    public static Scope asking(ICraftingService service, IPatternDetails details) {
        return ACTIVE && details != null && service instanceof CraftingService network ? Cards.scope(network, details) : null;
    }

    /** Whether {@code provider} holds a tear card. */
    public static boolean holds(ICraftingProvider provider) {
        return ACTIVE && Cards.in(provider);
    }

    /** What the cards in the providers of {@code nodes} say together: another number once a card comes, goes or changes. */
    public static long stamp(Iterable<IGridNode> nodes) {
        long stamp = 0L;
        for (IGridNode node : nodes) {
            ICraftingProvider provider = node.getService(ICraftingProvider.class);
            stamp += holds(provider) ? 31L * System.identityHashCode(provider) + Cards.filter(provider) : 0L;
        }
        return stamp;
    }

    /** Whether this thread is in a provider with a card, so that what it inserts stands for what differs in NBT. */
    public static boolean arriving() {
        return ACTIVE && NbtTearCardThreadLocal.get() != null;
    }

    /** Whether {@code arrived}, out of the provider this thread is in, stands for the awaited {@code expected}. */
    public static boolean stands(AEKey expected, AEKey arrived) {
        return NbtTearFilter.matchesUnlockExpected(expected, arrived, NbtTearCardThreadLocal.get());
    }

    /** Whether {@code made} is {@code key} but for its NBT, where a card may be. */
    public static boolean variant(AEKey key, AEKey made) {
        return ACTIVE && !key.equals(made) && key.dropSecondary().equals(made.dropSecondary());
    }

    /** The planner's questions ({@link KeyVariants}); making it reads nothing, so it may be installed before AE2 loads. */
    public static final class Rules implements KeyVariants.Rules {
        @Override
        public boolean active() {
            return ACTIVE;
        }

        @Override
        public boolean variant(AEKey key, AEKey made) {
            return TearCards.variant(key, made);
        }

        @Override
        public KeyVariants.Scope asking(ICraftingService service, IPatternDetails details) {
            return TearCards.asking(service, details);
        }
    }

    /** Linked only where AE2 Utility is there. */
    private static final class Cards {
        private Cards() {
        }

        static boolean in(ICraftingProvider provider) {
            return provider instanceof NbtTearLogicAccess access && !access.ae2utility$getEffectiveTearCardStack().isEmpty();
        }

        /** The card's items, as it keeps them. */
        static int filter(ICraftingProvider provider) {
            var tag = provider instanceof NbtTearLogicAccess access ? access.ae2utility$getEffectiveTearCardStack().getTag()
                    : null;
            return tag == null ? 1 : 1 + tag.hashCode();
        }

        static Scope scope(CraftingService service, IPatternDetails details) {
            return new Scope(NbtTearSimulationEnv.enter(service), NbtTearPatternContext.enter(details));
        }
    }

    /**
     * Counts how often the tear cards in a grid's providers changed ({@link TearCards#stamp}): one put in, taken out or
     * changed changes what the provider's patterns take, as a change of the provider would. The cards are read twice a second
     * at most; AE2 Utility itself reads a provider's cards once a second.
     */
    public static final class Watch {
        private static final long TICKS = 10L;
        private long read;
        private long cards;
        private long changes;

        /** The changes so far, the cards in the providers of {@code nodes} read again if it is time. */
        public long changes(Iterable<IGridNode> nodes, long tick) {
            if (tick < read || tick - read >= TICKS) {
                read = tick;
                long now = TearCards.stamp(nodes);
                changes += now == cards ? 0L : 1L;
                cards = now;
            }
            return changes;
        }
    }
}
