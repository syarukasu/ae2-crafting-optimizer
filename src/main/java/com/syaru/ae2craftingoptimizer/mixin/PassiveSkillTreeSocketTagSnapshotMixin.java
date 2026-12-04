package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.PassiveSkillTreeSocketClassification;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Holder.Reference.class)
public abstract class PassiveSkillTreeSocketTagSnapshotMixin<T>
        implements PassiveSkillTreeSocketClassification.TagView {
    @Shadow(remap = false, aliases = "f_205749_") private Set<TagKey<T>> tags;
    @Unique private volatile PassiveSkillTreeSocketClassification.Snapshot aco$passiveSocketTags;

    @Override
    public PassiveSkillTreeSocketClassification.Category aco$passiveSocketCategory(boolean sword) {
        // Holder.Reference.bindTags publishes a new immutable set on tag rebinding.
        var previous = aco$passiveSocketTags;
        var current = PassiveSkillTreeSocketClassification.Snapshot.resolve(previous, tags, sword);
        if (current != previous) aco$passiveSocketTags = current;
        return current.category();
    }
}
