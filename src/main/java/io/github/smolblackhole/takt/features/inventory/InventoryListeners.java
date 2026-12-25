package io.github.smolblackhole.takt.features.inventory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.PlayerAdvancements.TriggerInstanceKey;
import net.minecraft.world.item.Item;

// PlayerAdvancements registers with put, unregisters with remove and drops the map on reload
public final class InventoryListeners extends HashMap<TriggerInstanceKey, TriggerInstance> {
    private Set<Holder<Item>> directItems;
    private Set<Map.Entry<TriggerInstanceKey, TriggerInstance>> general;
    private boolean checked;

    @Override
    public TriggerInstance put(TriggerInstanceKey key, TriggerInstance value) {
        invalidate();
        return super.put(key, value);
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
        return directItems.contains(item) ? entrySet() : general;
    }

    private void invalidate() {
        checked = false;
        directItems = null;
        general = null;
    }

    private void indexListeners() {
        directItems = new HashSet<>();
        general = new LinkedHashSet<>();
        for (var entry : entrySet()) {
            var item = singleItem(entry.getValue());
            if (item == null) {
                general.add(entry);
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
