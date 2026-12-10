package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Map;

/** {@code CraftingTreeNode} with exact amounts; the order of every lookup and request is AE2's. */
final class BigNode {
    private final BigCalculation calc;
    private final BigProcess parent;
    private final IPatternDetails.IInput parentInput;
    private final Template template;
    private ObjectArrayList<BigProcess> children;

    BigNode(BigCalculation calc, GenericStack stack, BigProcess parent, IPatternDetails.IInput parentInput) {
        this.calc = calc;
        this.parent = parent;
        this.parentInput = parentInput;
        ICraftingService service = calc.service();
        this.template = new Template(crafted(service, stack.what()), BigInteger.valueOf(stack.amount()),
                service.canEmitFor(stack.what()));
    }

    /** {@code findCraftedStack}: a fuzzy craftable substitute when nothing makes the encoded input. */
    private AEKey crafted(ICraftingService service, AEKey what) {
        if (service.canEmitFor(what) || parentInput == null || !service.getCraftingFor(what).isEmpty()) {
            return what;
        }
        GenericStack[] possible = parentInput.getPossibleInputs();
        for (GenericStack input : possible) {
            AEKey fuzzy = substitute(service, input, possible[0].amount());
            if (fuzzy != null) {
                return fuzzy;
            }
        }
        return what;
    }

    private AEKey substitute(ICraftingService service, GenericStack input, long amount) {
        if (input.amount() != amount) {
            return null;
        }
        return service.getFuzzyCraftable(input.what(), key -> parentInput.isValid(key, calc.level()));
    }

    AEKey what() {
        return template.what();
    }

    /** {@code request}: stock first, then emission, then patterns; the remainder is missing or fails. */
    void request(BigSimState inv, BigInteger requested, BigCounter containers) throws BranchFailure, TooComplex {
        Guard guard = calc.guard();
        guard.step();
        inv.bytes().addStack(template.what(), template.amount(), requested);
        BigInteger remaining = Templates.takeStock(inv, this, requested, containers);
        if (remaining.signum() == 0) {
            return;
        }
        addContainers(template.what(), remaining, containers);
        if (template.emit()) {
            inv.emitItems(template.what(), guard.mul(template.amount(), remaining));
            return;
        }
        BigInteger left = craft(inv, guard.mul(remaining, template.amount()));
        if (left.signum() > 0) {
            calc.unsatisfied(template.what(), left);
        }
    }

    private BigInteger craft(BigSimState inv, BigInteger total) throws BranchFailure, TooComplex {
        buildChildren();
        BigInteger distributed = calc.hasPolicies() ? Distributions.craft(inv, this, children, total) : null;
        if (distributed != null) {
            return distributed;
        }
        if (children.size() == 1) {
            return Branches.single(inv, children.get(0), template.what(), total);
        }
        return children.isEmpty() ? total : Branches.multi(inv, children, template.what(), total);
    }

    void addContainers(AEKey key, BigInteger multiplier, BigCounter containers) {
        if (containers != null) {
            AEKey container = parentInput.getRemainingKey(key);
            if (container != null) {
                containers.add(container, multiplier);
            }
        }
    }

    IPatternDetails.IInput parentInput() {
        return parentInput;
    }

    BigCalculation calc() {
        return calc;
    }

    private void buildChildren() {
        if (template.emit()) {
            throw new IllegalStateException("Internal AE2 error: this node is emitable, it shouldn't use patterns!");
        }
        if (children == null) {
            children = new ObjectArrayList<>();
            for (IPatternDetails details : calc.service().getCraftingFor(template.what())) {
                addChild(details);
            }
        }
    }

    private void addChild(IPatternDetails details) {
        if (parent == null || parent.notRecursive(details)) {
            children.add(new BigProcess(this, details));
        }
    }

    /** Whether {@code details} neither makes nor consumes this node's key, here or above. */
    boolean notRecursive(IPatternDetails details) {
        for (GenericStack output : details.getOutputs()) {
            if (template.what().matches(output)) {
                return false;
            }
        }
        for (IPatternDetails.IInput input : details.getInputs()) {
            if (template.what().matches(input.getPossibleInputs()[0])) {
                return false;
            }
        }
        return parent == null || parent.notRecursive(details);
    }

    /** What the crafts of this node's patterns in {@code crafts} take from the nodes below. */
    BigCounter needs(Map<IPatternDetails, BigInteger> crafts) {
        BigCounter needs = new BigCounter();
        if (children != null) {
            for (BigProcess process : children) {
                BigInteger times = crafts.get(process.details);
                if (times != null) {
                    process.addNeeds(times, needs);
                }
            }
        }
        return needs;
    }

    long nodeCount() {
        long total = 1;
        if (children != null) {
            for (BigProcess process : children) {
                total += process.nodeCount();
            }
        }
        return total;
    }

    boolean hasMultiplePaths() {
        if (children == null) {
            return false;
        }
        boolean multiple = children.size() > 1;
        for (int i = 0; i < children.size() && !multiple; i++) {
            multiple = children.get(i).hasMultiplePaths();
        }
        return multiple;
    }
}
