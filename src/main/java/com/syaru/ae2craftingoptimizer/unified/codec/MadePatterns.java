package com.syaru.ae2craftingoptimizer.unified.codec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Patterns another mod made of an encoded one while planning (so many crafts of it as a single craft), which keep the
 * encoded pattern's definition: decoded again, the definition gives the encoded pattern, not the made one. A v3 job is
 * saved with how many crafts of the encoded pattern one craft of the made pattern is, so that a reloaded job makes what
 * is left of it whichever of the two it goes on with ({@code UnifiedHost.Codecs}). No mod is asked by name: the two patterns'
 * outputs say it.
 */
public final class MadePatterns {
    /** The pattern is what its definition decodes to, or nothing is known of it. */
    static final long ENCODED = 0L;

    private MadePatterns() {
    }

    /** How many crafts of the pattern its definition decodes to are one craft of {@code details}, or {@link #ENCODED}. */
    static long crafts(IPatternDetails details) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        AEItemKey definition = server == null ? null : details.getDefinition();
        return definition == null ? ENCODED : crafts(details, decode(definition, server.overworld()));
    }

    private static IPatternDetails decode(AEItemKey definition, Level level) {
        return PatternDetailsHelper.decodePattern(definition, level);
    }

    /** How many crafts of {@code encoded} make what one of {@code details} does, or {@link #ENCODED}. */
    static long crafts(IPatternDetails details, IPatternDetails encoded) {
        if (encoded == null || encoded.getClass() == details.getClass()) {
            return ENCODED;
        }
        GenericStack[] made = details.getOutputs();
        GenericStack[] once = encoded.getOutputs();
        if (made.length != once.length || made.length == 0) {
            return ENCODED;
        }
        long times = made[0].amount() / once[0].amount();
        for (int i = 0; i < made.length; i++) {
            if (!times(made[i], once[i], times)) {
                return ENCODED;
            }
        }
        return times;
    }

    private static boolean times(GenericStack made, GenericStack once, long times) {
        return made.what().equals(once.what()) && made.amount() / once.amount() == times
                && made.amount() % once.amount() == 0L;
    }

    /** The one of {@code patterns} with {@code encoded}'s definition, {@code crafts} crafts of it in one, or null. */
    public static IPatternDetails find(Iterable<IPatternDetails> patterns, IPatternDetails encoded, long crafts) {
        for (IPatternDetails details : patterns) {
            if (encoded.getDefinition().equals(details.getDefinition()) && crafts(details, encoded) == crafts) {
                return details;
            }
        }
        return null;
    }
}
