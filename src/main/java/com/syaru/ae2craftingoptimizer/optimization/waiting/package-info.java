/**
 * O(1) admission gate for {@code CraftingService.insertIntoCpus}: a per-grid reference count of the
 * exact keys that crafting CPUs wait for, kept in step with every {@code waitingFor} change.
 */
package com.syaru.ae2craftingoptimizer.optimization.waiting;
