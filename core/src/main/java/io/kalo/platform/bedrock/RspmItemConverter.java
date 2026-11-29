package io.kalo.platform.bedrock;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.kalo.pack.ResourcePack;
import io.kalo.pack.Writable;
import io.kalo.rspm.DecodedTextureCache;
import io.kalo.rspm.FmmAnimationGenerator;
import io.kalo.rspm.FmmAttachableGenerator;
import io.kalo.rspm.FmmGeometryConverter;
import io.kalo.rspm.IconRenderer;
import io.kalo.rspm.TextureStitcher;
import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Converts one Java item model to a Bedrock held-item attachable with the converter in
 * {@code rspm-bedrock} (derived from ResourcePackManager, LGPL-3.0-only), instead of Kalo's own
 * geometry, UV and atlas code.
 *
 * <p>That converter works on files, so the model's textures are written to a scratch directory laid
 * out like a Java pack, the converter runs against it, and everything it produced is read back into
 * memory. Nothing outlives the call. This class itself is Kalo's own (MIT); it only calls the module.</p>
 */
final class RspmItemConverter {

    private static final Logger LOGGER = Logger.getLogger(RspmItemConverter.class.getName());

    /** Everything one model produced, as pack-relative path to bytes, plus the icon key it wrote. */
    record Output(@NotNull Map<String, byte[]> files, @NotNull String iconPath) {
    }

    private RspmItemConverter() {
    }

    /**
     * @param stem    a path-safe, unique name for this item; every generated file is named after it
     * @param model   the resolved Java model (parents already merged)
     * @return the generated files, or {@code null} if a step failed (the reason is logged)
     */
    static @Nullable Output convert(@NotNull Key item, @NotNull String stem, @NotNull JsonObject model,
                                    @NotNull ResourcePack javaSource) {
        Path scratch = null;
        try {
            scratch = Files.createTempDirectory("kalo-rspm-");
            File javaDir = scratch.resolve("java").toFile();
            File bedrockDir = scratch.resolve("bedrock").toFile();
            if (!javaDir.mkdirs() || !bedrockDir.mkdirs()) {
                LOGGER.warning("RSPM converter: cannot create a scratch directory for " + item);
                return null;
            }
            writeTextures(model, item, javaSource, javaDir);

            DecodedTextureCache decoded = new DecodedTextureCache();
            TextureStitcher.StitchResult stitch =
                    TextureStitcher.stitchSingleModel(stem, stem, model, javaDir, bedrockDir, decoded);
            if (stitch == null) {
                LOGGER.warning("RSPM converter: no atlas for " + item);
                return null;
            }
            String geometryId = "geometry.kalo." + stem;
            String geometry = FmmGeometryConverter.convertWithIdentifier(geometryId, stem, model,
                    stitch.spriteMap(), stitch.atlasWidth(), stitch.atlasHeight(), bedrockDir);
            if (geometry == null) {
                LOGGER.warning("RSPM converter: no geometry for " + item);
                return null;
            }
            FmmAnimationGenerator.AnimationIds animations =
                    FmmAttachableGenerator.prepareAnimations("kalo." + stem, stem, model, bedrockDir);
            if (animations == null) {
                LOGGER.warning("RSPM converter: no animations for " + item);
                return null;
            }

            String iconPath = "textures/items/" + stem;
            File iconFile = new File(bedrockDir, iconPath + ".png");
            if (!IconRenderer.renderIcon(model, javaDir, iconFile, decoded)) {
                LOGGER.warning("RSPM converter: icon rendering failed for " + item + "; using a placeholder");
                IconRenderer.writeMissingPlaceholder(iconFile);
            }

            // The attachable's identifier has to be the item's Bedrock identifier, which is its Kalo key.
            String attachable = FmmAttachableGenerator.writeAttachable(item.asString(), stem, geometryId,
                    stitch.bedrockTexturePath(), animations, bedrockDir);
            if (attachable == null) {
                LOGGER.warning("RSPM converter: no attachable for " + item);
                return null;
            }
            return new Output(readAll(bedrockDir.toPath()), iconPath);
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "RSPM converter failed for " + item + ": " + e, e);
            return null;
        } finally {
            if (scratch != null) {
                deleteQuietly(scratch);
            }
        }
    }

    /** Copies each texture the model names, and its animation sidecar, into a Java-pack-shaped tree. */
    private static void writeTextures(JsonObject model, Key item, ResourcePack javaSource, File javaDir)
            throws IOException {
        JsonObject textures = model.getAsJsonObject("textures");
        if (textures == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : textures.entrySet()) {
            if (!entry.getValue().isJsonPrimitive()) {
                continue;
            }
            String reference = entry.getValue().getAsString();
            if (reference.startsWith("#")) {
                continue;
            }
            int colon = reference.indexOf(':');
            String namespace = colon < 0 ? Key.MINECRAFT_NAMESPACE : reference.substring(0, colon);
            String path = colon < 0 ? reference : reference.substring(colon + 1);
            copy(javaSource, "assets/" + namespace + "/textures/" + path + ".png", javaDir);
            copy(javaSource, "assets/" + namespace + "/textures/" + path + ".png.mcmeta", javaDir);
        }
    }

    private static void copy(ResourcePack source, String relative, File javaDir) throws IOException {
        Writable file = source.file(relative);
        if (file == null) {
            return;
        }
        Path target = javaDir.toPath().resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, file.toByteArray());
    }

    private static Map<String, byte[]> readAll(Path root) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : (Iterable<Path>) walk.filter(Files::isRegularFile).sorted()::iterator) {
                files.put(root.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
            }
        }
        return files;
    }

    private static void deleteQuietly(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException ignored) {
            // A leftover temp directory is harmless.
        }
    }
}
