package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/** The stock step of a node request ({@code getValidItemTemplates} and {@code extractTemplates}). */
final class Templates {
    private Templates() {
    }

    /** Takes whole templates from {@code inv}; returns how many request units are still open. */
    static BigInteger takeStock(BigSimState inv, BigNode node, BigInteger requested, BigCounter containers) {
        BigInteger remaining = requested;
        for (Template template : valid(inv, node)) {
            BigInteger extracted = extract(inv, template, remaining, node.calc().guard());
            if (extracted.signum() > 0) {
                remaining = remaining.subtract(extracted);
                node.addContainers(template.what(), extracted, containers);
                if (remaining.signum() == 0) {
                    return remaining;
                }
            }
        }
        return remaining;
    }

    private static ObjectArrayList<Template> valid(BigSimState inv, BigNode node) {
        ObjectArrayList<Template> templates = new ObjectArrayList<>();
        IPatternDetails.IInput input = node.parentInput();
        if (input == null) {
            templates.add(new Template(node.what(), BigInteger.ONE, false));
            return templates;
        }
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey fuzzy : inv.findFuzzyTemplates(stack.what())) {
                addValid(templates, input, node, template(fuzzy, stack));
            }
        }
        return templates;
    }

    private static Template template(AEKey key, GenericStack stack) {
        return new Template(key, BigInteger.valueOf(stack.amount()), false);
    }

    private static void addValid(ObjectArrayList<Template> templates, IPatternDetails.IInput input, BigNode node,
            Template template) {
        if (input.isValid(template.what(), node.calc().level())) {
            templates.add(template);
        }
    }

    /** {@code extractTemplates}: a whole number of templates, as many as the stock allows. */
    private static BigInteger extract(BigSimState inv, Template template, BigInteger multiplier, Guard guard) {
        BigInteger extracted = inv.extract(template.what(), guard.mul(template.amount(), multiplier), false);
        if (extracted.signum() == 0) {
            return BigInteger.ZERO;
        }
        BigInteger whole = extracted.divide(template.amount());
        BigInteger total = template.amount().multiply(whole);
        if (total.signum() == 0) {
            return BigInteger.ZERO;
        }
        if (!inv.extract(template.what(), total, true).equals(total)) {
            throw new IllegalStateException("Failed to correctly extract whole number. Invalid simulation!");
        }
        return whole;
    }
}
