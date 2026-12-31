package io.github.smolblackhole.takt.features.inventory;

import com.google.common.collect.HashMultiset;
import com.google.common.collect.Multiset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.PlayerAdvancements.TriggerInstanceKey;
import net.minecraft.world.item.Item;

// PlayerAdvancements registers with put, unregisters with remove and drops the map on reload
public final class InventoryListeners extends HashMap<TriggerInstanceKey, TriggerInstance> {
    private Multiset<Holder<Item>> directItems;
    private Map<TriggerInstanceKey, TriggerInstance> general;
    private boolean checked;

    @Override
    public TriggerInstance put(TriggerInstanceKey key, TriggerInstance value) {
        var previous = super.put(key, value);
        // Revoking one criterion can register an unchanged sibling again
        if (previous == value) {
            return previous;
        }
        if (previous == null || directItems == null) {
            invalidate();
        } else {
            replaceIndexed(key, previous, value);
        }
        return previous;
    }

    private void replaceIndexed(
            TriggerInstanceKey key, TriggerInstance previous, TriggerInstance value) {
        var before = singleItem(previous);
        var after = singleItem(value);
        if (after == null) {
            if (before == null) {
                general.put(key, value);
            } else {
                // Only the original map knows where a new general check belongs
                invalidate();
            }
            return;
        }
        if (before == null) {
            general.remove(key);
        } else {
            directItems.remove(before);
        }
        directItems.add(after);
    }

    @Override
    public TriggerInstance remove(Object key) {
        var previous = super.remove(key);
        if (previous != null) {
            invalidate();
        }
        return previous;
    }

    @Override
    public void clear() {
        super.clear();
        invalidate();
    }

    public Set<Map.Entry<TriggerInstanceKey, TriggerInstance>> candidates(Holder<Item> item) {
        // A reward can revoke its own advancement on every change. Wait for a stable listener set
        if (!checked) {
            checked = true;
            return entrySet();
        }
        if (directItems == null) {
            indexListeners();
        }
        return directItems.contains(item) ? entrySet() : general.entrySet();
    }

    private void invalidate() {
        checked = false;
        directItems = null;
        general = null;
    }

    private void indexListeners() {
        directItems = HashMultiset.create();
        general = new LinkedHashMap<>();
        for (var entry : entrySet()) {
            var item = singleItem(entry.getValue());
            if (item == null) {
                general.put(entry.getKey(), entry.getValue());
            } else {
                directItems.add(item);
            }
        }
    }

    private static Holder<Item> singleItem(TriggerInstance value) {
        if (value.items().size() != 1) {
            return null;
        }
        var items = value.items().getFirst().items().orElse(null);
        return items instanceof HolderSet.Direct<Item> direct && direct.size() == 1
                ? direct.get(0)
                : null;
    }
}
