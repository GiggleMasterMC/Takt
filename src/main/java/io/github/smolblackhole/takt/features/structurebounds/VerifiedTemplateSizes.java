package io.github.smolblackhole.takt.features.structurebounds;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jetbrains.annotations.Nullable;

/** Dimensions checked against the full vanilla loader for exact template resources */
public final class VerifiedTemplateSizes {
    private static final Map<Identifier, Entry> ENTRIES = load();

    private VerifiedTemplateSizes() {}

    @Nullable
    public static Entry find(Identifier id) {
        return ENTRIES.get(id);
    }

    public record Entry(Set<String> hashes, Vec3i size) {
        public Entry {
            hashes = Set.copyOf(hashes);
        }

        public boolean matches(ResourceManager resources, Identifier resource) {
            try (var input =
                    new DigestInputStream(
                            resources.open(resource), MessageDigest.getInstance("SHA-256"))) {
                input.transferTo(OutputStream.nullOutputStream());
                return hashes.contains(HexFormat.of().formatHex(input.getMessageDigest().digest()));
            } catch (IOException failure) {
                return false;
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
        }
    }

    private static Map<Identifier, Entry> load() {
        var entries = new HashMap<Identifier, Entry>();
        try (var input =
                        VerifiedTemplateSizes.class.getResourceAsStream(
                                "/takt-structure-template-sizes.tsv");
                var reader =
                        new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                var fields = line.split("\t");
                var size =
                        new Vec3i(
                                Integer.parseInt(fields[2]),
                                Integer.parseInt(fields[3]),
                                Integer.parseInt(fields[4]));
                var id = Identifier.parse(fields[0]);
                var entry = new Entry(Set.of(fields[1].split(",")), size);
                if (entries.putIfAbsent(id, entry) != null) {
                    throw new IllegalStateException("Duplicate template dimensions for " + id);
                }
            }
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Could not read Takt's verified structure dimensions", failure);
        }
        return Map.copyOf(entries);
    }
}
