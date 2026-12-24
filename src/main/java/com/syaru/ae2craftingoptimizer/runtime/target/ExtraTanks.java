package com.syaru.ae2craftingoptimizer.runtime.target;

import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Tanks of a kind the platform's fluid handler does not show, read through the handlers an optional integration knows
 * ({@link Sources}): one reusable view per provider side, bound to a target's face once per server tick by
 * {@link TargetSpaces}. The core never names the integration's types; the view only answers the {@link TargetCells}
 * questions of a {@link TargetCells#TANKS} target.
 */
public interface ExtraTanks extends TargetCells {
    /** Binds face {@code face} of {@code block}; whether it shows any tank of this kind there. */
    boolean bind(BlockEntity block, Direction face);

    @Override
    default int shape() {
        return TANKS;
    }

    /**
     * Where {@link TargetSpaces} gets its views of tanks other than fluids ({@link ExtraTanks}): none until an optional
     * integration installs a factory at mod construction (only when its mods are loaded, so the core loads none of their
     * classes). A factory may answer null (its structural checks failed): the target then shows its fluid tanks only.
     */
    final class Sources {
        private static volatile Supplier<ExtraTanks> factory;

        private Sources() {
        }

        /** Installs the factory of the extra views; the last one installed wins. */
        public static void install(Supplier<ExtraTanks> views) {
            factory = views;
        }

        /** A new view, or null when no integration is installed or it declines. */
        static ExtraTanks create() {
            Supplier<ExtraTanks> views = factory;
            return views == null ? null : views.get();
        }
    }
}
