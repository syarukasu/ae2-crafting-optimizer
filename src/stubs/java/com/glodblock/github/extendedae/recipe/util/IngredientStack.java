package com.glodblock.github.extendedae.recipe.util;

import java.util.function.Predicate;

/** Erased ExtendedAE 1.20.1 signatures only. Nothing in this source set ships in ACO. */
public abstract class IngredientStack {
    public abstract int getAmount();
    public abstract Predicate<Object> getIngredient();

    public abstract static class Item extends IngredientStack {
    }

    public abstract static class Fluid extends IngredientStack {
    }
}
