package net.example.addon;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import java.util.List;

/** AE2's pattern provider with more slots, as an add-on makes one: it only looks after its list of patterns. */
public class WideProvider extends PatternProviderLogic {
    public WideProvider(IManagedGridNode node, PatternProviderLogicHost host) {
        super(node, host, 1_620);
    }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        return super.getAvailablePatterns();
    }

    /** One that takes its crafts by a way of its own as well, which only its mod's push loop knows. */
    public interface Bulk {
        long pushBulk(IPatternDetails details, long copies);
    }

    /** ... and says so by its own contract. */
    public static class Own extends WideProvider implements Bulk {
        public Own(IManagedGridNode node, PatternProviderLogicHost host) {
            super(node, host);
        }

        @Override
        public long pushBulk(IPatternDetails details, long copies) {
            return 0L;
        }
    }
}
