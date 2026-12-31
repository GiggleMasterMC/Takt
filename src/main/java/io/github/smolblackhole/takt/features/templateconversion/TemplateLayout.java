package io.github.smolblackhole.takt.features.templateconversion;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.BitSet;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;

/** Only the pool element's size, bounds and connector queries can use this subset */
final class TemplateLayout {
    private TemplateLayout() {}

    static String key(String hash) {
        return "layout/" + hash;
    }

    static byte[] encode(CompoundTag source) throws IOException {
        var size = source.getListOrEmpty("size");
        if (NbtUtils.getDataVersion(source, 500)
                        != SharedConstants.getCurrentVersion().dataVersion().version()
                || size.size() != 3
                || !(source.get("blocks") instanceof ListTag blocks)) {
            return new byte[0];
        }
        var layout = new CompoundTag();
        var jigsaws = new BitSet();
        int states;
        if (source.contains("palettes")) {
            var palettes = source.getListOrEmpty("palettes");
            if (palettes.isEmpty()) {
                return new byte[0];
            }
            states = palettes.getListOrEmpty(0).size();
            // Keep connectors in source order for whichever palette Minecraft picks
            for (var entry : palettes) {
                if (!(entry instanceof ListTag palette)
                        || palette.size() != states
                        || !collect(palette, jigsaws)) {
                    return new byte[0];
                }
            }
            layout.put("palettes", palettes);
        } else {
            var palette = source.getListOrEmpty("palette");
            if (!collect(palette, jigsaws)) {
                return new byte[0];
            }
            states = palette.size();
            layout.put("palette", palette);
        }
        var connectors = new ListTag();
        for (var entry : blocks) {
            if (!(entry instanceof CompoundTag block)) {
                return new byte[0];
            }
            int state = block.getIntOr("state", -1);
            if (state < 0 || state >= states) {
                return new byte[0];
            }
            if (jigsaws.get(state)) {
                connectors.add(block);
            }
        }
        layout.put("size", size);
        layout.put("blocks", connectors);
        var out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(NbtUtils.addCurrentDataVersion(layout), out);
        return out.toByteArray();
    }

    private static boolean collect(ListTag palette, BitSet jigsaws) {
        for (int i = 0; i < palette.size(); i++) {
            String id = palette.getCompoundOrEmpty(i).getStringOr("id", "");
            if (id.isEmpty()) {
                return false;
            }
            if (id.equals("minecraft:jigsaw") || id.equals("jigsaw") || id.equals(":jigsaw")) {
                jigsaws.set(i);
            }
        }
        return !palette.isEmpty();
    }
}
