package io.github.smolblackhole.takt.features.inventory;

import java.util.function.Predicate;
import net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;

public record InventoryCheck(Holder<Item> item, Predicate<TriggerInstance> delegate)
        implements Predicate<TriggerInstance> {
    @Override
    public boolean test(TriggerInstance instance) {
        return delegate.test(instance);
    }
}
