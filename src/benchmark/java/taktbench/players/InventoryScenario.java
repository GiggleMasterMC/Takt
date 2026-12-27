package taktbench.players;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerAdvancements.TriggerInstanceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import taktbench.Probe;
import taktbench.Scenario;

/** Rebuild the listener index between sword wear, tag matches and direct item matches */
@Probe(value = "inventory", replay = true)
public final class InventoryScenario implements Scenario {
    private static InventoryScenario active;
    private final List<String> events = new ArrayList<>();
    private final List<String> expected = new ArrayList<>();
    private ServerPlayer player;
    private TriggerInstanceKey powder;
    private long awards;

    @Override
    public boolean tick(MinecraftServer server, int tick) {
        player = server.getPlayerList().getPlayerByName("SavePlain");
        var repeatable =
                server.getAdvancements()
                        .get(Identifier.parse("cauldron_concrete_powder:inventory_changed"));
        if (repeatable != null) {
            powder = new TriggerInstanceKey(repeatable, "requirement");
        }
        // Unlock unrelated recipes before recording the two repeatable advancement criteria
        change(new ItemStack(Items.IRON_SWORD));
        change(new ItemStack(Items.DIAMOND));
        change(new ItemStack(Items.COBBLESTONE));
        active = this;
        try {
            for (int pass = 0; pass < 2; pass++) {
                var stone = revoke(server, "story/mine_stone", "get_stone");
                var diamond = revoke(server, "story/mine_diamond", "diamond");
                for (int wear = 1; wear <= 2; wear++) {
                    var sword = new ItemStack(Items.IRON_SWORD);
                    sword.setDamageValue(pass * 2 + wear);
                    checkChange(sword);
                }
                if (pass == 0) {
                    checkChange(new ItemStack(Items.COBBLESTONE, 2), stone);
                    checkChange(new ItemStack(Items.DIAMOND, 3), diamond);
                } else {
                    checkChange(new ItemStack(Items.DIAMOND, 2), diamond);
                    checkChange(new ItemStack(Items.COBBLESTONE, 3), stone);
                }
            }
        } finally {
            active = null;
        }
        if (!events.equals(expected)) {
            throw new IllegalStateException("Expected " + expected + ", got " + events);
        }
        return true;
    }

    private void change(ItemStack stack) {
        player.getInventory().setItem(0, stack);
        player.inventoryMenu.broadcastChanges();
    }

    private void checkChange(ItemStack stack, TriggerInstanceKey... awards) {
        expected.add(describe(stack));
        var pending = new HashSet<>(List.of(awards));
        // The pack's powder reward revokes itself. Vanilla queues all matches in map order first
        if (powder != null) {
            pending.add(powder);
        }
        var listeners =
                player.getAdvancements().getTriggerMapForType(CriteriaTriggers.INVENTORY_CHANGED);
        for (var key : listeners.keySet()) {
            if (pending.remove(key)) {
                expected.add(key.advancement().id() + " " + key.criterion());
            }
        }
        if (!pending.isEmpty()) {
            throw new IllegalStateException("Missing inventory listeners " + pending);
        }
        change(stack);
    }

    private TriggerInstanceKey revoke(MinecraftServer server, String id, String criterion) {
        var holder = server.getAdvancements().get(Identifier.withDefaultNamespace(id));
        if (!player.getAdvancements().revoke(holder, criterion)) {
            throw new IllegalStateException("Missing advancement " + id);
        }
        return new TriggerInstanceKey(holder, criterion);
    }

    private static String describe(ItemStack stack) {
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return item + " " + stack.getCount() + " " + stack.getDamageValue();
    }

    public static void changed(ServerPlayer player, ItemStack stack) {
        if (active != null && active.player == player) {
            active.events.add(describe(stack));
        }
    }

    public static void awarded(ServerPlayer player, AdvancementHolder holder, String criterion) {
        if (active != null && active.player == player) {
            active.events.add(holder.id() + " " + criterion);
            active.awards++;
        }
    }

    @Override
    public Map<String, Long> result() {
        return Map.of(
                "changes",
                events.size() - awards,
                "awards",
                awards,
                "order",
                Integer.toUnsignedLong(events.hashCode()));
    }
}
