package com.syaru.ae2craftingoptimizer.intent;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

public final class PatternIntentExtractor {
    private static final boolean BIND_RECEIPTS = Boolean.getBoolean("aco.measure.ownerCraftingReceipt");
    private IPatternDetails lastPattern;
    private Description lastDescription;
    private List<StackIntent> lastConcreteInputs = List.of();
    private ProviderRoutes routes;

    public PatternIntentExtractor() {
    }

    ProviderRoutes routes(ResourceLocation dimension, BlockPos providerPos) {
        if ((!BIND_RECEIPTS && !OrderedExecutionFeatures.crafting()) || providerPos.getClass() != BlockPos.class
                || dimension.getClass() != ResourceLocation.class) return null;
        var current = routes;
        if (current == null || current.dimension != dimension
                || (current.pos != providerPos && !current.pos.equals(providerPos))) {
            routes = current = new ProviderRoutes(dimension, providerPos);
        }
        return current;
    }

    /** Each face captures the address for this position. Reentrant pushes may use a different position. */
    static final class ProviderRoutes {
        private final ResourceLocation dimension;
        private final BlockPos pos;
        private final RecipeIntentRegistry.Binding[] faces = new RecipeIntentRegistry.Binding[6];

        private ProviderRoutes(ResourceLocation dimension, BlockPos pos) {
            this.dimension = dimension;
            this.pos = pos;
        }

        RecipeIntentRegistry.Binding face(Direction side) {
            var face = faces[side.ordinal()];
            if (face == null) {
                var location = new IntentLocation(dimension, pos.relative(side), side.getOpposite());
                faces[side.ordinal()] = face = new RecipeIntentRegistry.Binding(location);
            }
            return face;
        }
    }

    public Description describe(IPatternDetails pattern) {
        if (pattern == lastPattern && lastDescription != null) {
            return lastDescription;
        }
        Description description = describeUncached(pattern);
        // #161: only native immutable metadata is reusable; custom patterns stay live.
        if (pattern != null && pattern.getClass() == AEProcessingPattern.class) {
            lastPattern = pattern;
            lastDescription = description;
        } else {
            lastPattern = null;
            lastDescription = null;
        }
        return description;
    }

    static Description describeUncached(IPatternDetails pattern) {
        return new Description(patternDefinitionId(pattern), inputs(pattern), outputs(pattern));
    }

    public record Description(String definitionId, List<InputIntent> inputs, List<StackIntent> outputs) {
        public Description {
            inputs = List.copyOf(inputs);
            outputs = List.copyOf(outputs);
        }
    }

    public static String patternDefinitionId(IPatternDetails pattern) {
        if (pattern == null || pattern.getDefinition() == null) {
            return "unknown";
        }
        return pattern.getDefinition().getId().toString();
    }

    public static List<InputIntent> inputs(IPatternDetails pattern) {
        if (pattern == null) {
            return List.of();
        }
        List<InputIntent> inputs = new ArrayList<>();
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            List<StackIntent> possible = new ArrayList<>();
            for (GenericStack stack : input.getPossibleInputs()) {
                possible.add(StackIntent.of(stack));
            }
            inputs.add(new InputIntent(possible, input.getMultiplier()));
        }
        return List.copyOf(inputs);
    }

    public static List<StackIntent> outputs(IPatternDetails pattern) {
        if (pattern == null) {
            return List.of();
        }
        List<StackIntent> outputs = new ArrayList<>();
        for (GenericStack stack : pattern.getOutputs()) {
            outputs.add(StackIntent.of(stack));
        }
        return List.copyOf(outputs);
    }

    public static List<StackIntent> concreteInputs(KeyCounter[] inputHolder) {
        if (inputHolder == null) {
            return List.of();
        }
        List<StackIntent> inputs = new ArrayList<>();
        for (KeyCounter counter : inputHolder) {
            if (counter == null || counter.isEmpty()) {
                continue;
            }
            for (var entries = receiptEntries(counter); entries.hasNext();) {
                var entry = entries.next();
                inputs.add(StackIntent.of(entry.getKey(), entry.getLongValue()));
            }
        }
        return List.copyOf(inputs);
    }

    List<StackIntent> describeConcreteInputs(KeyCounter[] inputHolder) {
        if (!matchesConcreteInputs(inputHolder, lastConcreteInputs)) {
            lastConcreteInputs = concreteInputs(inputHolder);
        }
        return lastConcreteInputs;
    }

    private static boolean matchesConcreteInputs(KeyCounter[] inputHolder, List<StackIntent> previous) {
        int index = 0;
        if (inputHolder != null) {
            for (KeyCounter counter : inputHolder) {
                if (counter == null || counter.isEmpty()) {
                    continue;
                }
                for (var entries = receiptEntries(counter); entries.hasNext();) {
                    var entry = entries.next();
                    if (index == previous.size()) {
                        return false;
                    }
                    StackIntent expected = previous.get(index++);
                    AEKey key = entry.getKey();
                    AEKey previousKey = expected.exactKey();
                    // Reuse only immutable native keys, checking the live amount and exact stack identity.
                    if (key == null || previousKey == null || key.getClass() != previousKey.getClass()
                            || entry.getLongValue() != expected.amount()) {
                        return false;
                    }
                    if (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class) {
                        if (key != previousKey && !key.equals(previousKey)) return false;
                    } else if (!BIND_RECEIPTS || key != previousKey || !VerifiedChemicalKey.matches(key)) {
                        return false;
                    }
                }
            }
        }
        return index == previous.size();
    }

    private static Iterator<Object2LongMap.Entry<AEKey>> receiptEntries(KeyCounter counter) {
        return BIND_RECEIPTS ? KeyCounterEntryIterator.forCrafting(counter) : counter.iterator();
    }
}
