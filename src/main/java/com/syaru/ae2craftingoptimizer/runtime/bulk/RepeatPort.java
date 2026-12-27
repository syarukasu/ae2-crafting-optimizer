package com.syaru.ae2craftingoptimizer.runtime.bulk;

/**
 * A crafting provider that takes every copy of a pattern it is pushed, without a limit and without being busy: it only adds
 * a copy's inputs to what it holds, and works on them later. One push then stands for any number of copies ({@link
 * Repeats}).
 */
public interface RepeatPort {
    /** Whether one push of this provider may stand for many: nothing in its class or another mod's hooks counts copies. */
    boolean aco$repeats();
}
