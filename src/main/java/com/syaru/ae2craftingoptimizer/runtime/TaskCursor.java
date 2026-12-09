package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.api.TaskState;

/**
 * The task of the running pass whose inputs are being extracted: its pattern, its state and whether
 * its next extraction is predicted to fail for lack of stock.
 */
final class TaskCursor {
    private Object details;
    private TaskState state;
    private boolean predicted;
    private boolean extracting;

    void clear() {
        details = null;
        state = null;
        predicted = false;
        extracting = false;
    }

    /** Whether an {@code extractPatternInputs} of the pass is running (its own reinjection is inside). */
    boolean extracting() {
        return extracting;
    }

    void extracting(boolean running) {
        extracting = running;
    }

    /** Whether {@code pattern} is the task the cursor is on (the same key object). */
    boolean on(Object pattern) {
        return details != null && details == pattern;
    }

    void moveTo(Object pattern, TaskState task, boolean failurePredicted) {
        details = pattern;
        state = task;
        predicted = failurePredicted;
    }

    Object details() {
        return details;
    }

    /** The cursor's task state when it is on {@code pattern}, else null. */
    TaskState state(Object pattern) {
        return on(pattern) ? state : null;
    }

    boolean predicted() {
        return predicted;
    }

    void unpredict() {
        predicted = false;
    }
}
