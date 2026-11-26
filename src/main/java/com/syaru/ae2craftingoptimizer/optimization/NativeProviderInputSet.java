package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import java.util.HashSet;
import java.util.Iterator;

/** The native provider's blocking set, with a summary for exact native key classes. */
public final class NativeProviderInputSet extends HashSet<AEKey> {
    static final int ITEMS = 1;
    static final int FLUIDS = 2;
    private static final int CUSTOM = -1;
    private transient boolean classified;
    private transient int nativeKinds;

    int nativeKinds() {
        if (classified) return nativeKinds;
        int kinds = 0;
        for (var keys = super.iterator(); keys.hasNext();) {
            var key = keys.next();
            if (key != null && key.getClass() == AEItemKey.class) kinds |= ITEMS;
            else if (key != null && key.getClass() == AEFluidKey.class) kinds |= FLUIDS;
            else {
                kinds = CUSTOM;
                break;
            }
        }
        nativeKinds = kinds;
        classified = true;
        return kinds;
    }

    @Override public boolean add(AEKey key) {
        if (!super.add(key)) return false;
        changed();
        return true;
    }

    @Override public boolean remove(Object key) {
        if (!super.remove(key)) return false;
        changed();
        return true;
    }

    @Override public void clear() {
        super.clear();
        changed();
    }

    @Override public Iterator<AEKey> iterator() {
        var keys = super.iterator();
        return new Iterator<>() {
            @Override public boolean hasNext() { return keys.hasNext(); }
            @Override public AEKey next() { return keys.next(); }
            @Override public void remove() {
                keys.remove();
                changed();
            }
        };
    }

    private void changed() {
        classified = false;
        GTCountedInputPush.invalidateSharedTypes();
    }
}
