package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.inventory.InventoryListeners;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.PlayerAdvancements.TriggerInstanceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class InventoryListenerGameTests {
    @GameTest
    public void preserveAwardOrderAcrossResizesAndReplacements(GameTestHelper helper) {
        var listeners = new ListenerFixture(helper);
        var direct = TriggerInstance.hasItems(Items.IRON_INGOT).triggerInstance();
        var multi = TriggerInstance.hasItems(Items.IRON_INGOT, Items.DIAMOND).triggerInstance();
        for (int i = 0; i < 128; i++) {
            listeners.put("criterion_" + i, i % 4 == 0 ? multi : direct);
            listeners.checkSwordOrder("After adding criterion_" + i, trigger -> trigger == multi);
        }

        listeners.remove("criterion_4");
        listeners.checkSwordOrder("After removing criterion_4", trigger -> trigger == multi);
        listeners.put("criterion_5", multi);
        listeners.checkSwordOrder("After replacing criterion_5", trigger -> trigger == multi);
        listeners.put("criterion_5", direct);
        listeners.checkIndexedOrder("After restoring criterion_5", trigger -> trigger == multi);
        helper.succeed();
    }

    @GameTest
    public void retainIndexWhenReregisteringInventoryCriteria(GameTestHelper helper) {
        var listeners = new ListenerFixture(helper);
        var iron = TriggerInstance.hasItems(Items.IRON_INGOT).triggerInstance();
        var multi = TriggerInstance.hasItems(Items.IRON_INGOT, Items.DIAMOND).triggerInstance();
        listeners.put("iron", iron);
        listeners.put("first", multi);
        listeners.put("second", multi);
        listeners.checkSwordOrder("Warm index", trigger -> trigger == multi);
        var candidates = listeners.indexed.candidates(listeners.sword);
        for (int i = 0; i < 3; i++) {
            listeners.put("first", multi);
            listeners.put("second", multi);
            listeners.put("iron", iron);
            helper.assertTrue(
                    candidates == listeners.indexed.candidates(listeners.sword),
                    "Repeated registrations reuse the same index");
        }
        var replacement =
                TriggerInstance.hasItems(Items.GOLD_INGOT, Items.DIAMOND).triggerInstance();
        listeners.put("first", replacement);
        listeners.checkIndexedOrder("Updated general predicate", trigger -> trigger != iron);
        listeners.put("second", iron);
        listeners.checkIndexedOrder(
                "Only the first predicate remains", trigger -> trigger == replacement);
        listeners.put("first", iron);
        listeners.checkIndexedOrder("All listeners are direct", trigger -> false);
        listeners.put("second", multi);
        listeners.checkSwordOrder(
                "Restore order for a new general predicate", trigger -> trigger == multi);
        helper.succeed();
    }

    @GameTest
    public void trackSharedItemsAcrossDirectReplacements(GameTestHelper helper) {
        var listeners = new ListenerFixture(helper);
        var iron = TriggerInstance.hasItems(Items.IRON_INGOT).triggerInstance();
        var sword = TriggerInstance.hasItems(Items.IRON_SWORD).triggerInstance();
        listeners.put("one", sword);
        listeners.put("two", sword);
        listeners.put("three", iron);
        listeners.checkSwordOrder("Warm shared item", trigger -> true);
        listeners.put("one", iron);
        listeners.checkIndexedOrder("Second sword remains", trigger -> true);
        listeners.put("two", iron);
        listeners.checkIndexedOrder("Last sword replaced", trigger -> false);
        listeners.put("three", sword);
        listeners.checkIndexedOrder("First sword returns", trigger -> true);
        helper.succeed();
    }

    @GameTest
    public void awardAndRevokeAfterUnrelatedInventoryChanges(GameTestHelper helper)
            throws IOException {
        var server = helper.getLevel().getServer();
        var stone =
                server.getAdvancements().get(Identifier.withDefaultNamespace("story/mine_stone"));
        try (var roster = new TestRoster(helper)) {
            var player = roster.connect(0);
            var inventory = player.getInventory();
            var advancements = player.getAdvancements();
            var progress = advancements.getOrStartProgress(stone);
            var sword = new ItemStack(Items.IRON_SWORD);
            inventory.setItem(0, sword);
            int selections = GameTestPaths.inventorySelections;
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, inventory, sword);
            helper.assertValueEqual(
                    GameTestPaths.inventorySelections - selections,
                    GameTestPaths.enabled("mixin.inventory") ? 1 : 0,
                    "Player inventory candidate selection");
            helper.assertFalse(progress.isDone(), "A sword cannot unlock Stone Age");
            var cobblestone = new ItemStack(Items.COBBLESTONE);
            inventory.setItem(1, cobblestone);
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, inventory, cobblestone);
            helper.assertTrue(progress.isDone(), "Cobblestone unlocks Stone Age");
            helper.assertTrue(advancements.revoke(stone, "get_stone"), "Revoke Stone Age");
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, inventory, sword);
            helper.assertFalse(progress.isDone(), "Only the changed stack counts for one item");
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, inventory, cobblestone);
            helper.assertTrue(progress.isDone(), "The restored listener can award Stone Age again");

            helper.assertTrue(advancements.revoke(stone, "get_stone"), "Revoke before reload");
            advancements.save();
            var trigger = CriteriaTriggers.INVENTORY_CHANGED;
            var previous = advancements.getTriggerMapForType(trigger);
            advancements.reload(server.getAdvancements());
            helper.assertTrue(
                    previous != advancements.getTriggerMapForType(trigger),
                    "Discard the previous index");
            var restored = advancements.getOrStartProgress(stone);
            trigger.trigger(player, inventory, sword);
            trigger.trigger(player, inventory, sword);
            helper.assertFalse(restored.isDone(), "Reload preserves the revoked criterion");
            trigger.trigger(player, inventory, cobblestone);
            helper.assertTrue(restored.isDone(), "The rebuilt index awards Stone Age");
        }
        helper.succeed();
    }

    @GameTest
    public void retainGeneralChecksUntilTheLastDirectListenerIsRemoved(GameTestHelper helper) {
        var listeners = new ListenerFixture(helper);
        var iron = TriggerInstance.hasItems(Items.IRON_INGOT).triggerInstance();
        var direct = TriggerInstance.hasItems(Items.IRON_SWORD).triggerInstance();
        var multi = TriggerInstance.hasItems(Items.IRON_INGOT, Items.DIAMOND).triggerInstance();

        listeners.put("first", iron);
        listeners.put("both", multi);
        listeners.checkSwordOrder("No sword listener", trigger -> trigger == multi);

        listeners.put("first", direct);
        listeners.put("second", direct);
        listeners.put("unrelated", iron);
        listeners.checkSwordOrder("Two sword listeners", trigger -> true);
        listeners.remove("first");
        listeners.checkSwordOrder("One sword listener left", trigger -> true);
        listeners.put("second", iron);
        listeners.checkIndexedOrder("Last sword listener replaced", trigger -> trigger == multi);
        listeners.clear();
        listeners.checkSwordOrder("Reload", trigger -> true);
        helper.succeed();
    }

    private static final class ListenerFixture {
        private final GameTestHelper test;
        private final AdvancementHolder holder;
        private final Holder<Item> sword = new ItemStack(Items.IRON_SWORD).typeHolder();
        private final Map<TriggerInstanceKey, TriggerInstance> vanilla = new HashMap<>();
        private final InventoryListeners indexed = new InventoryListeners();

        ListenerFixture(GameTestHelper test) {
            this.test = test;
            var advancements = test.getLevel().getServer().getAdvancements();
            holder = advancements.getAllAdvancements().iterator().next();
        }

        void put(String criterion, TriggerInstance trigger) {
            var key = new TriggerInstanceKey(holder, criterion);
            vanilla.put(key, trigger);
            indexed.put(key, trigger);
        }

        void remove(String criterion) {
            var key = new TriggerInstanceKey(holder, criterion);
            vanilla.remove(key);
            indexed.remove(key);
        }

        void clear() {
            vanilla.clear();
            indexed.clear();
        }

        void checkSwordOrder(String change, Predicate<TriggerInstance> keep) {
            var all = List.copyOf(vanilla.entrySet());
            checkPass(change + " (first call)", all);
            checkIndexedOrder(change + " (second call)", keep);
        }

        void checkIndexedOrder(String change, Predicate<TriggerInstance> keep) {
            var expected =
                    vanilla.entrySet().stream()
                            .filter(entry -> keep.test(entry.getValue()))
                            .toList();
            checkPass(change, expected);
        }

        private void checkPass(
                String stage, List<Map.Entry<TriggerInstanceKey, TriggerInstance>> expected) {
            var actual = List.copyOf(indexed.candidates(sword));
            test.assertValueEqual(actual.size(), expected.size(), stage + " listener count");
            for (int i = 0; i < expected.size(); i++) {
                var entry = actual.get(i);
                var reference = expected.get(i);
                test.assertValueEqual(entry.getKey(), reference.getKey(), stage + " listener " + i);
                if (!reference.getValue().equals(entry.getValue())) {
                    test.fail(stage + " wrong trigger for " + reference.getKey().criterion());
                }
            }
        }
    }
}
