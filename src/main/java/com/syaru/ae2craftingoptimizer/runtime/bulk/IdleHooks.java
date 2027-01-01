package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.runtime.audit.PushHooks;
import java.util.Set;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Whether the hooks other mods have on a provider's push ({@link PushHooks#EDGED}) do nothing at its next pushes, so that a
 * batch stands for the first and the last copy, too. Read once for each class of providers from the hooks' own code
 * ({@link PushHooks#idle}), those of the classes it extends included, and asked before each batch.
 */
public final class IdleHooks {
    private final PushHooks.Idle[] hooks;

    /** The hooks on the methods {@code guarded} of {@code type} and of every class of a mod it extends. */
    public IdleHooks(Class<?> type, Set<String> guarded) {
        int depth = 0;
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            depth++;
        }
        PushHooks.Idle[] found = new PushHooks.Idle[depth];
        Class<?> at = type;
        for (int i = 0; i < depth && found != null; i++, at = at.getSuperclass()) {
            found[i] = PushHooks.idle(at.getName(), guarded);
            found = found[i] == null ? null : found;
        }
        this.hooks = found;
    }

    /** Whether no hook acts on a push of {@code provider}, whose block entity is {@code host}, out of blocking mode. */
    public boolean now(Object provider, BlockEntity host) {
        Level level = hooks == null || host == null ? null : host.getLevel();
        if (level == null) {
            return false;
        }
        String namespace = level.dimension().location().getNamespace();
        for (PushHooks.Idle idle : hooks) {
            if (!idle.now(provider, namespace)) {
                return false;
            }
        }
        return true;
    }
}
