package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import java.util.HashSet;
import java.util.Iterator;

/** The native provider's blocking set, with a summary for exact native key classes. */
public final class NativeProviderInputSet extends HashSet<AEKey> {
    static final int ITEMS = 1;
    static final int FLUIDS = 2;
    private static final int CUSTOM = -1;
    private transient boolean classified;
    private transient int nativeKinds;
    private transient AEKeyType chemicalType;

    int nativeKinds() {
        if (classified) return nativeKinds;
        int kinds = 0;
        chemicalType = null;
        for (var keys = super.iterator(); keys.hasNext();) {
            var key = keys.next();
            if (key != null && key.getClass() == AEItemKey.class) kinds |= ITEMS;
            else if (key != null && key.getClass() == AEFluidKey.class) kinds |= FLUIDS;
            else if (VerifiedChemicalKey.matches(key)) {
                var type = key.getType();
                if (type == null || chemicalType != null && chemicalType != type) {
                    kinds = CUSTOM;
                    break;
                }
                chemicalType = type;
            }
            else {
                kinds = CUSTOM;
                break;
            }
        }
        nativeKinds = kinds;
        classified = true;
        return kinds;
    }

    AEKeyType chemicalType() { return chemicalType; }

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
