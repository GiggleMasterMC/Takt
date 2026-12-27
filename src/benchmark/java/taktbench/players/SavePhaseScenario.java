package taktbench.players;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.storage.LevelResource;
import taktbench.Probe;
import taktbench.Scenario;

/**
 * Observe both writers at the same boundaries, including compression and sync in the write phase
 */
@Probe(value = "save-phase", replay = true)
public final class SavePhaseScenario implements Scenario {
    public enum Phase {
        CAPTURE,
        TEMP,
        WRITE,
        REPLACE,
        COMPLETE
    }

    private static SavePhaseScenario active;
    private final List<String> rows = new ArrayList<>();
    private final long[] starts = new long[Phase.values().length];
    private int phases;
    private Player player;
    private List<ItemStack> previous;
    private long checkedSlots;

    @Override
    public boolean tick(MinecraftServer server, int tick) throws IOException {
        var players = server.getPlayerList();
        player = players.getPlayerByName("SavePlain");
        var expected = inventory(tick);
        var inventory = player.getInventory();
        inventory.clearContent();
        for (int slot = 0; slot < expected.size(); slot++) {
            inventory.setItem(slot, expected.get(slot).copy());
        }
        phases = 0;
        active = this;
        try {
            players.saveAll();
        } finally {
            active = null;
        }
        if (phases != starts.length) {
            throw new IllegalStateException("Incomplete player save after " + phases + " phases");
        }
        var folder = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        var file = folder.resolve(player.getStringUUID() + ".dat");
        check(file, expected);
        if (previous != null) {
            check(folder.resolve(player.getStringUUID() + ".dat_old"), previous);
        }
        previous = expected;
        rows.add(
                expected.size()
                        + ","
                        + elapsed(Phase.CAPTURE)
                        + ","
                        + elapsed(Phase.TEMP)
                        + ","
                        + elapsed(Phase.WRITE)
                        + ","
                        + elapsed(Phase.REPLACE)
                        + ","
                        + Files.size(file));
        if (tick < 4) {
            return false;
        }
        rows.addFirst("slots,capture_ns,temp_ns,write_ns,replace_ns,bytes");
        Files.write(Path.of("taktbench-save-phases.csv"), rows);
        return true;
    }

    public static void mark(Player player, Phase phase) {
        if (active == null || active.player != player) {
            return;
        }
        if (active.phases != phase.ordinal()) {
            throw new IllegalStateException("Unexpected save phase " + phase);
        }
        active.starts[active.phases++] = System.nanoTime();
    }

    private long elapsed(Phase phase) {
        return starts[phase.ordinal() + 1] - starts[phase.ordinal()];
    }

    private static List<ItemStack> inventory(int generation) {
        var items = new ArrayList<ItemStack>();
        var pickaxe = new ItemStack(Items.DIAMOND_PICKAXE);
        pickaxe.setDamageValue(generation);
        items.add(pickaxe);
        for (int slot = 1; slot <= 27; slot++) {
            items.add(new ItemStack(Items.COBBLESTONE, slot));
        }
        if (generation > 2) {
            for (int bag = 0; bag < 3; bag++) {
                var contents = new ArrayList<ItemStack>();
                for (int slot = 1; slot <= 27; slot++) {
                    contents.add(new ItemStack(Items.IRON_INGOT, slot + bag + generation));
                }
                items.add(container(ItemContainerContents.fromItems(contents)));
            }
        }
        return items;
    }

    private static ItemStack container(ItemContainerContents contents) {
        var backpack = Identifier.parse("travelersbackpack:bookshelf");
        if (BuiltInRegistries.ITEM.containsKey(backpack)) {
            var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(backpack));
            var type =
                    BuiltInRegistries.DATA_COMPONENT_TYPE
                            .getOptional(Identifier.parse("travelersbackpack:backpack_container"))
                            .orElseThrow();
            stack.set(TypedDataComponent.createUnchecked(type, contents));
            return stack;
        }
        var stack = new ItemStack(Items.SHULKER_BOX);
        stack.set(DataComponents.CONTAINER, contents);
        return stack;
    }

    private void check(Path file, List<ItemStack> expected) throws IOException {
        var root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var saved =
                ItemStackWithSlot.CODEC
                        .listOf()
                        .parse(ops, root.getListOrEmpty("Inventory"))
                        .getOrThrow();
        if (saved.size() != expected.size()) {
            throw new IllegalStateException(
                    "Unexpected inventory size " + saved.size() + " in " + file);
        }
        for (int slot = 0; slot < saved.size(); slot++) {
            var entry = saved.get(slot);
            if (entry.slot() != slot || !ItemStack.matches(entry.stack(), expected.get(slot))) {
                throw new IllegalStateException("Changed inventory slot " + slot + " in " + file);
            }
            checkedSlots++;
        }
    }

    @Override
    public Map<String, Long> result() {
        return Map.of("saves", rows.size() - 1L, "checkedSlots", checkedSlots);
    }
}
