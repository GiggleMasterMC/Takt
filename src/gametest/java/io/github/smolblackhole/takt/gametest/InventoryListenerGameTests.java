package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.inventory.InventoryListeners;
import java.io.IOException;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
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
        var server = helper.getLevel().getServer();
        var holder = server.getAdvancements().getAllAdvancements().iterator().next();
        var listeners = new InventoryListeners();
        var sword = new ItemStack(Items.IRON_SWORD).typeHolder();
        var direct = TriggerInstance.hasItems(Items.IRON_INGOT).triggerInstance();
        var multi = TriggerInstance.hasItems(Items.IRON_INGOT, Items.DIAMOND).triggerInstance();
        for (int i = 0; i < 128; i++) {
            var key = new TriggerInstanceKey(holder, "criterion_" + i);
            listeners.put(key, i % 4 == 0 ? multi : direct);
        }
        assertOrder(helper, listeners, sword, multi);
        listeners.remove(new TriggerInstanceKey(holder, "criterion_4"));
        listeners.put(new TriggerInstanceKey(holder, "criterion_5"), multi);
        assertOrder(helper, listeners, sword, multi);
        helper.succeed();
    }

    private static void assertOrder(
            GameTestHelper helper,
            InventoryListeners listeners,
            Holder<Item> item,
            TriggerInstance multi) {
        var expected =
                listeners.entrySet().stream().filter(entry -> entry.getValue() == multi).toList();
        helper.assertTrue(
                listeners.candidates(item).equals(listeners.entrySet()),
                "First check uses vanilla order");
        helper.assertTrue(
                List.copyOf(listeners.candidates(item)).equals(expected), "Preserve vanilla order");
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
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, inventory, sword);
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
        }
        helper.succeed();
    }

    @GameTest
    public void retainGeneralChecksUntilTheLastDirectListenerIsRemoved(GameTestHelper helper) {
        var advancements = helper.getLevel().getServer().getAdvancements();
        var holder = advancements.getAllAdvancements().iterator().next();
        var first = new TriggerInstanceKey(holder, "first");
        var second = new TriggerInstanceKey(holder, "second");
        var both = new TriggerInstanceKey(holder, "both");
        var listeners = new InventoryListeners();
        var sword = new ItemStack(Items.IRON_SWORD).typeHolder();
        var iron = TriggerInstance.hasItems(Items.IRON_INGOT).triggerInstance();
        var direct = TriggerInstance.hasItems(Items.IRON_SWORD).triggerInstance();
        var multi = TriggerInstance.hasItems(Items.IRON_INGOT, Items.DIAMOND).triggerInstance();
        listeners.put(first, iron);
        listeners.put(both, multi);
        listeners.candidates(sword);
        helper.assertTrue(listeners.candidates(sword).size() == 1, "Keep the multi-item check");
        listeners.put(first, direct);
        listeners.put(second, direct);
        listeners.remove(first);
        helper.assertTrue(listeners.candidates(sword).size() == 2, "Keep the second sword check");
        listeners.put(second, iron);
        listeners.candidates(sword);
        helper.assertTrue(listeners.candidates(sword).size() == 1, "Drop the replaced sword check");
        listeners.clear();
        helper.assertTrue(listeners.candidates(sword).isEmpty(), "Clear all checks on reload");
        helper.succeed();
    }
}
