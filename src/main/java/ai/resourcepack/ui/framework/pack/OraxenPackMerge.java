package ai.resourcepack.ui.framework.pack;

import ai.resourcepack.common.shader.PackSource;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Produces the files to add to Oraxen's output after its import overlay order has been decided. */
final class OraxenPackMerge {
    private OraxenPackMerge() {}

    static boolean inspect(String path) {
        return path.equals("pack.mcmeta") || path.matches(
                "(?:[^/]+/)?assets/minecraft/shaders/core/(?:rendertype_text|text)\\.(?:vsh|fsh)");
    }

    record Prepared(Map<String, byte[]> files, byte[] shaderReference) {}

    static Prepared prepare(byte[] freshMcGui, PackSource source, Map<String, byte[]> oraxen) throws IOException {
        // BetterHud has its own overlay directories. Never use MC GUI or a previously merged overlay from this input.
        Map<String, String> betterHud = new LinkedHashMap<>();
        ForeignShaders.withoutOurs(source).files().forEach((path, shader) -> {
            if (path.equals("pack.mcmeta") || path.startsWith("assets/") || path.startsWith("betterhud_")) {
                betterHud.put(path, shader);
            }
        });
        PackSource hud = PackSource.of("BetterHud", betterHud);
        JsonObject meta = MergeCheck.meta(oraxen);
        if (meta == null || !meta.has("pack") || !meta.get("pack").isJsonObject()) {
            throw new IOException("Oraxen output has no readable root pack.mcmeta");
        }
        JsonArray existing = MergeCheck.overlays(meta);
        for (Shaders.Dialect dialect : Shaders.Dialect.values()) {
            int[] format = MergeCheck.FORMATS[dialect.ordinal()];
            for (String extension : new String[]{".vsh", ".fsh"}) {
                String path = "assets/minecraft/shaders/core/" + dialect.textShader() + extension;
                String original = hud.resolve(path, dialect.minFormat).orElse(null);
                if (original == null) throw new IOException("BetterHud source lacks " + dialect + " " + path);
                var active = MergeCheck.resolve(oraxen, existing, format, path);
                String current = MergeCheck.text(active.bytes());
                if (current != null && !current.strip().equals(original.strip()) && !isMcGui(current)) {
                    throw new IOException("Additional text shader at " + active.where() + "/" + path
                            + " for " + dialect + "; the two-way merge would replace it");
                }
            }
        }

        var result = ForeignShaders.merge(freshMcGui, new ForeignShaders.Found("BetterHud", source.name(), hud),
                Shaders.Dialect.V1_21_11.minFormat);
        if (result.merged().isEmpty() || !result.refused().isEmpty()) {
            throw new IOException("Cannot merge BetterHud for all supported formats: " + result.refused());
        }
        Map<String, byte[]> additions = ForeignShaders.unzip(result.zip());
        JsonArray generated = MergeCheck.overlays(MergeCheck.meta(additions));
        for (Shaders.Dialect dialect : Shaders.Dialect.values()) {
            int[] format = MergeCheck.FORMATS[dialect.ordinal()];
            String path = "assets/minecraft/shaders/core/" + dialect.textShader();
            requireMerged(additions, generated, format, path + ".vsh", Shaders.VERTEX_BASE);
            requireMerged(additions, generated, format, path + ".fsh", Shaders.FRAGMENT_BASE);
        }

        JsonArray entries = new JsonArray();
        var declared = new HashSet<String>();
        for (JsonElement e : existing) {
            JsonObject entry = e.getAsJsonObject().deepCopy();
            String directory = entry.get("directory").getAsString();
            if (managed(directory)) continue;
            declared.add(directory);
            if (!entry.has("formats") && entry.has("min_format") && entry.has("max_format")) {
                JsonArray formats = new JsonArray();
                formats.add(major(entry.get("min_format")));
                formats.add(major(entry.get("max_format")));
                entry.add("formats", formats);
            }
            entries.add(entry);
        }
        String hudMetadata = betterHud.get("pack.mcmeta");
        if (hudMetadata != null) {
            for (JsonElement e : MergeCheck.overlays(JsonParser.parseString(hudMetadata).getAsJsonObject())) {
                String directory = e.getAsJsonObject().get("directory").getAsString();
                // Restore a BetterHud declaration lost by an older importer only when its files survived the import.
                if (directory.startsWith("betterhud_") && !declared.contains(directory)
                        && oraxen.keySet().stream().anyMatch(path -> path.startsWith(directory + "/"))) {
                    entries.add(e.deepCopy());
                }
            }
        }
        generated.forEach(entries::add);
        String invalid = MergeCheck.invalidOverlays(entries);
        if (invalid != null) throw new IOException("Invalid final overlay metadata: " + invalid);
        JsonObject overlays = meta.has("overlays") && meta.get("overlays").isJsonObject()
                ? meta.getAsJsonObject("overlays") : new JsonObject();
        overlays.add("entries", entries);
        meta.add("overlays", overlays);
        // Update only declared MC GUI files and the root metadata. Leave every other Oraxen file as-is.
        additions.remove("pack.png");
        additions.put("pack.mcmeta", (meta + "\n").getBytes(StandardCharsets.UTF_8));
        return new Prepared(additions, result.zip());
    }

    private static boolean isMcGui(String shader) {
        return shader.contains("mcb_") || shader.contains("mcgui_text_") || shader.contains("uiengine:");
    }

    private static boolean managed(String directory) {
        return directory.matches("uiengine_(?:none|1_21_11|26_[0-9]+|merged_[0-9]+)");
    }

    private static int major(JsonElement format) {
        return (format.isJsonArray() ? format.getAsJsonArray().get(0) : format).getAsInt();
    }

    private static void requireMerged(Map<String, byte[]> files, JsonArray overlays, int[] format,
                                      String path, String base) throws IOException {
        var shader = MergeCheck.resolve(files, overlays, format, path);
        if (!shader.where().startsWith(ForeignShaders.DIRECTORY)
                || !MergeCheck.text(shader.bytes()).contains("void " + base + "()")) {
            throw new IOException("Missing merged shader for format " + format[0] + ": " + path);
        }
    }
}
