package com.syaru.ae2craftingoptimizer.compat.biggerstacks;

import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.runtime.target.LongSlots;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.IItemHandler;
import org.slf4j.Logger;
import portb.biggerstacks.longstack.LongStacks;
import portb.biggerstacks.longstack.LongStorage;

/**
 * Bigger Stacks Long's slots of up to {@link Long#MAX_VALUE} items ({@code LongStorage.limit}), for the bulk pushes into them
 * ({@link LongSlots}). It has the mod id of Bigger Stacks, whose slots an int counts, so its class is what tells them apart.
 * Whatever cannot be asked is no such slot: the item handler's own answer stands.
 */
public final class LongStackSlots implements LongSlots {
    private static final String MOD = "biggerstacks";
    private static final String STORAGE = "portb.biggerstacks.longstack.LongStorage";
    private static final Logger LOG = LogUtils.getLogger();
    /** Another build of the mod, without what is asked here: not asked again. */
    private volatile boolean unlinked;

    /** At mod construction: installs the integration when Bigger Stacks Long is loaded. */
    public static void install() {
        ModList mods = ModList.get();
        if (mods != null && mods.isLoaded(MOD) && present()) {
            LongSlots.Source.install(new LongStackSlots());
        }
    }

    /** Whether the mod is the one with long stacks; its class is not initialized. */
    static boolean present() {
        try {
            Class.forName(STORAGE, false, LongStackSlots.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }

    @Override
    public long room(IItemHandler handler, int slot, ItemStack offer) {
        if (unlinked) {
            return UNKNOWN;
        }
        try {
            long limit = LongStorage.limit(handler, slot, offer);
            return limit < 0L ? UNKNOWN : Math.max(0L, limit - Math.max(0L, LongStacks.total(handler.getStackInSlot(slot))));
        } catch (LinkageError changed) {
            unlinked = true;
            LOG.warn("ACO cannot ask this build of Bigger Stacks Long how much its slots hold: an int's worth is counted", changed);
            return UNKNOWN;
        } catch (RuntimeException unreadable) {
            LOG.debug("Bigger Stacks Long does not say how much slot {} of {} holds", slot, handler, unreadable);
            return UNKNOWN;
        }
    }
}
