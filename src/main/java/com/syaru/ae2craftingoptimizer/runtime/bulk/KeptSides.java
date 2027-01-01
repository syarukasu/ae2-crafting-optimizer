package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.api.NodeLinks;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;

/**
 * The sides a pattern provider pushes into, as its {@code getActiveSides} gave them last: it leaves out of the sides its
 * host names those with a connection to another provider or to an interface, so its answer stands while the host names the
 * same sides and the connections are the same ones.
 */
final class KeptSides {
    private Set<Direction> named;
    private Object[] links = new Object[0];
    private Set<Direction> active;

    Set<Direction> of(ProviderAccess access) {
        if (!Hooks.NONE || !(access.aco$mainNode().getNode() instanceof NodeLinks node)) {
            return access.aco$activeSides();
        }
        Set<Direction> now = access.aco$host().getTargets();
        List<?> connections = node.aco$links();
        if (active == null || !now.equals(named) || !same(connections)) {
            named = now;
            links = connections.toArray();
            active = access.aco$activeSides();
        }
        return active;
    }

    /** Whether the sides given last are still the ones {@code access} pushes into. */
    boolean stand(ProviderAccess access) {
        return active != null && Hooks.NONE && access.aco$mainNode().getNode() instanceof NodeLinks node
                && access.aco$host().getTargets().equals(named) && same(node.aco$links());
    }

    private boolean same(List<?> connections) {
        if (connections.size() != links.length) {
            return false;
        }
        for (int i = 0; i < links.length; i++) {
            if (connections.get(i) != links[i]) {
                return false;
            }
        }
        return true;
    }

    /** Read at the first push, after every mod's mixins were applied. */
    private static final class Hooks {
        static final boolean NONE = !ForeignMixins.sidesVetoed(PatternProviderLogic.class.getName());

        private Hooks() {
        }
    }
}
