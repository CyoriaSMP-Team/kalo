package io.kalo.platform.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.kalo.content.block.Block;
import io.kalo.content.block.definition.BlockDefinition;
import io.kalo.content.block.definition.BlockModelDefinition;
import io.kalo.content.block.definition.JavaBlockMode;
import io.kalo.content.item.Item;
import io.kalo.content.item.definition.ItemDefinition;
import io.kalo.content.item.definition.ModelDefinition;
import io.kalo.pack.Json;
import io.kalo.platform.java.BlockStateAllocator;
import io.kalo.pack.ResourcePack;
import io.kalo.pack.Writable;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.logging.Logger;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Compiles the shared IR into a Bedrock resource pack and a Geyser v2 item mapping.
 *
 * <p>A Bedrock pack is <em>not</em> a Java pack with extra files. It has its own layout —
 * {@code manifest.json} at the root, textures under {@code textures/}, no
 * {@code assets/} tree at all — so this builds its own container and pulls only the
 * source images it needs out of the Java pack. Copying the Java pack wholesale shipped
 * tens of kilobytes of {@code assets/minecraft/...} that Bedrock silently ignores.</p>
 *
 * <p>Accumulate with {@link #add} for each content type, then call {@link #finish} once.
 * The manifest, texture atlas and mapping file are written by {@code finish} rather than
 * by each {@code add}, because writing them per call meant the last content type to
 * compile erased every earlier type's mappings.</p>
 */
public final class BedrockPackCompiler {
    /** Width and height, in blocks, of a held item's culling box. */
    private static final int HELD_VISIBLE_BOUNDS = 4;

    private static final Logger LOGGER = Logger.getLogger(BedrockPackCompiler.class.getName());

    private final ResourcePack javaSource;
    private final ResourcePack pack;
    private final BedrockRegistrationSnapshot.Generation generation;

    private final JsonObject textureData = new JsonObject();
    private final JsonObject mappedItems = new JsonObject();

    private final JsonObject blockDefinitions = new JsonObject();
    private final JsonObject terrainTextureData = new JsonObject();
    private final JsonArray mappedBlocks = new JsonArray();
    /** java content key -> Bedrock geometry identifier, for the extension to apply. */
    private final JsonObject geometries = new JsonObject();
    private final List<BedrockBlockRegistration> blockRegistrations = new ArrayList<>();
    private final List<BedrockItemRegistration> itemRegistrations = new ArrayList<>();
    private int attachables;

    private int skipped;

    public BedrockPackCompiler(@NotNull ResourcePack javaSource, @NotNull ResourcePack pack) {
        this.javaSource = javaSource;
        this.pack = pack;
        this.generation = BedrockRegistrationSnapshot.beginGeneration();
    }

    /** Adds one content type's items to the mapping. Safe to call repeatedly. */
    public void add(@NotNull Iterable<? extends Item> items) {
        for (Item item : items) {
            ItemDefinition definition = item.definition();

            if (!definition.bedrock().enabled()) {
                continue;
            }
            if (definition.model() instanceof ModelDefinition.Vanilla) {
                // Looks like a vanilla item on Java, so Bedrock already renders it
                // correctly with no custom item at all.
                continue;
            }
            switch (definition.model()) {
                case ModelDefinition.Sprite sprite -> addSpriteItem(definition, sprite);
                case ModelDefinition.Custom custom -> {
                    if (!addCustomItem(definition, custom)) {
                        skipped++;
                        LOGGER.warning("Skipped Bedrock 3D item " + definition.key()
                                + ": missing geometry/texture or unsupported texture layout");
                    }
                }
                case ModelDefinition.Vanilla ignored -> { /* already handled above */ }
            }
        }
    }

    /**
     * Compile a model observed on an existing server ItemStack, without creating
     * or giving a Kalo gameplay item. Geyser uses the observed Java material and
     * item_model component for matching. Native Kalo item identifiers win collisions.
     */
    public boolean addExternalItem(@NotNull ItemDefinition definition) {
        if (!definition.bedrock().enabled()
                || itemRegistrations.stream().anyMatch(item ->
                        item.model().equals(definition.key().asString())
                        || item.bedrockIdentifier().equals(definition.key().asString()))) {
            return false;
        }
        return switch (definition.model()) {
            case ModelDefinition.Sprite sprite -> {
                String path = "assets/" + sprite.texture().namespace()
                        + "/textures/" + sprite.texture().value() + ".png";
                if (javaSource.file(path) == null) yield false;
                addSpriteItem(definition, sprite);
                yield true;
            }
            case ModelDefinition.Custom custom -> addCustomItem(definition, custom);
            case ModelDefinition.Vanilla ignored -> false;
        };
    }

    /**
     * Compile a selector branch with its own synthetic Bedrock identifier while
     * preserving the original Java item_model and Geyser predicates.
     */
    public boolean addExternalVariant(@NotNull io.kalo.converter.ExternalModelVariants.Variant variant) {
        ItemDefinition definition = variant.definition();
        if (!addExternalItem(definition)) return false;
        String bedrockId = definition.key().asString();
        int index = -1;
        for (int i = itemRegistrations.size()-1; i >= 0; i--) {
            if (itemRegistrations.get(i).bedrockIdentifier().equals(bedrockId)) {
                index = i; break;
            }
        }
        if (index < 0) throw new IllegalStateException("Missing compiled Bedrock registration");
        BedrockItemRegistration old = itemRegistrations.get(index);
        itemRegistrations.set(index, new BedrockItemRegistration(old.javaItem(),
                old.bedrockIdentifier(), variant.javaModel().asString(), old.icon(),
                old.displayName(), old.maxStackSize(), old.maxDamage(), old.enchantmentGlint(),
                variant.predicates()));

        // Files and in-process API must use the same predicate metadata.
        JsonArray candidates = mappedItems.getAsJsonArray(old.javaItem());
        for (JsonElement candidate : candidates) {
            JsonObject mapping = candidate.getAsJsonObject();
            if (!bedrockId.equals(mapping.get("bedrock_identifier").getAsString())) continue;
            mapping.addProperty("model", variant.javaModel().asString());
            if (!variant.predicates().isEmpty()) {
                JsonArray predicates = new JsonArray();
                variant.predicates().forEach(p -> predicates.add(p.toJson()));
                mapping.add("predicate", predicates.size() == 1 ? predicates.get(0) : predicates);
                if (predicates.size() > 1) mapping.addProperty("predicate_strategy", "and");
            }
            return true;
        }
        throw new IllegalStateException("Bedrock mapping missing after variant compilation");
    }

    /**
     * Legacy CustomModelData has no item_model data component. Convert the
     * observed Java carrier's selected override, then use Geyser's legacy
     * registration instead of pretending it is a modern item_model definition.
     */
    public boolean addLegacyExternalItem(@NotNull io.kalo.converter.ExternalLegacyItems.Model legacy) {
        if (!addExternalItem(legacy.definition())) return false;
        String identifier = legacy.definition().key().asString();
        for (int index = itemRegistrations.size()-1; index>=0; index--) {
            BedrockItemRegistration previous = itemRegistrations.get(index);
            if (!identifier.equals(previous.bedrockIdentifier())) continue;
            itemRegistrations.set(index, new BedrockItemRegistration(previous.javaItem(),
                    previous.bedrockIdentifier(), previous.model(), previous.icon(),
                    previous.displayName(), previous.maxStackSize(), previous.maxDamage(),
                    previous.enchantmentGlint(), List.of(), legacy.customModelData()));

            JsonArray candidates = mappedItems.getAsJsonArray(previous.javaItem());
            for (JsonElement entry : candidates) {
                JsonObject mapping = entry.getAsJsonObject();
                if (!identifier.equals(mapping.get("bedrock_identifier").getAsString())) continue;
                mapping.remove("model");
                mapping.addProperty("type", "legacy");
                mapping.addProperty("custom_model_data", legacy.customModelData());
                return true;
            }
            throw new IllegalStateException("Missing mapping after legacy item compilation");
        }
        throw new IllegalStateException("Missing record after legacy item compilation");
    }

    private void addSpriteItem(@NotNull ItemDefinition definition, @NotNull ModelDefinition.Sprite sprite) {
        Key key = definition.key();
        String icon = definition.bedrock().iconOverride() != null
                ? definition.bedrock().iconOverride()
                : key.namespace() + "_" + key.value();
        registerItem(definition, icon);
        registerItemTexture(icon, sprite.texture());
    }

    /** Common item mapping path: sprites and 3D items must use identical Geyser definitions. */
    private void registerItem(@NotNull ItemDefinition definition, @NotNull String icon) {
        Key key = definition.key();
        String bedrockId = key.namespace() + ":" + key.value();
        String javaItem = "minecraft:" + definition.java().baseMaterial().name().toLowerCase(Locale.ROOT);
        JsonObject mapping = new JsonObject();
        mapping.addProperty("type", "definition");
        mapping.addProperty("model", key.asString());
        mapping.addProperty("bedrock_identifier", bedrockId);

        // Geyser v2 reads platform-specific presentation fields from
        // `bedrock_options`. A top-level `icon` is accepted by Gson but ignored by the
        // mapping reader, whose fallback changes `testpack:ruby_sword` into
        // `testpack.ruby_sword`; that does not match the atlas key generated below.
        JsonObject bedrockOptions = new JsonObject();
        bedrockOptions.addProperty("icon", icon);
        mapping.add("bedrock_options", bedrockOptions);

        String displayName = plainName(definition);
        if (displayName != null) {
            // Geyser shows this verbatim, so it has to be the rendered name — passing the
            // key would literally display "testpack:ruby_sword" in the Bedrock inventory.
            mapping.addProperty("display_name", displayName);
        }

        JsonObject components = new JsonObject();
        components.addProperty("minecraft:max_stack_size", definition.behaviour().maxStackSize());
        if (definition.behaviour().maxDurability() != null) {
            // This section describes the Java component patch Geyser matches, not the
            // Bedrock component it eventually synthesises. `minecraft:durability` is
            // not a Java data component and makes Geyser reject the whole definition.
            components.addProperty("minecraft:max_damage", definition.behaviour().maxDurability());
        }
        if (definition.display().enchantmentGlint()) {
            components.addProperty("minecraft:enchantment_glint_override", true);
        }
        mapping.add("components", components);

        JsonArray definitions = mappedItems.has(javaItem)
                ? mappedItems.getAsJsonArray(javaItem)
                : new JsonArray();
        definitions.add(mapping);
        mappedItems.add(javaItem, definitions);

        itemRegistrations.add(new BedrockItemRegistration(
                javaItem, bedrockId, key.asString(), icon, displayName,
                definition.behaviour().maxStackSize(), definition.behaviour().maxDurability(),
                definition.display().enchantmentGlint()));
    }

    /**
     * Static cuboid 3D items share the existing Java -> Bedrock cuboid converter.
     * Unlike blocks, held items need a Bedrock attachable bound to the equipped item slot.
     * This does not pretend to port mod-specific animation or logic.
     *
     * <p>Reject unsupported models <em>before</em> publishing mappings or writing pack
     * entries. For multiple texture sheets, the atlas builder places every face's
     * resolved source in a deterministic sheet and adjusts its UV origin.</p>
     */
    private boolean addCustomItem(@NotNull ItemDefinition definition,
                                  @NotNull ModelDefinition.Custom custom) {
        Key model = custom.model();
        Writable source = javaSource.file("assets/" + model.namespace()
                + "/models/" + model.value() + ".json");
        if (source == null) {
            return false;
        }
        try {
            JsonObject javaModel = BedrockItemModelResolver.resolve(javaSource, model);
            if (javaModel == null) return false;
            Key key = definition.key();
            String geometryId = BedrockGeometry.identifierFor(key.namespace(), key.value());
            JsonObject geometry = BedrockGeometry.convert(geometryId, javaModel);
            if (geometry == null) return false;
            Key texture = singleSheet(custom, javaModel);
            BedrockItemAtlas.Result atlas = null;
            if (texture == null) {
                atlas = BedrockItemAtlas.build(custom, javaModel, geometry, javaSource);
                if (atlas == null) return false;
                texture = atlas.iconSource();
            }
            if (javaSource.file("assets/" + texture.namespace()
                    + "/textures/" + texture.value() + ".png") == null) return false;

            // Items bind to the holder's equipped slot; blocks do not.
            JsonObject bone = geometry.getAsJsonArray("minecraft:geometry").get(0)
                    .getAsJsonObject().getAsJsonArray("bones").get(0).getAsJsonObject();
            bone.addProperty("binding", "q.item_slot_to_bone_name(context.item_slot)");
            // Bedrock culls an attachable by its geometry's visible bounds, not by where the hold
            // animation moves it. Block geometry fits in one block (2x2 around y=0.5), but a held
            // model is lifted ~1.5 blocks to the hand and may be larger than a block, so it was
            // culled and the item vanished. Cover roughly -1.25..2.75 blocks vertically.
            JsonObject bounds = geometry.getAsJsonArray("minecraft:geometry").get(0)
                    .getAsJsonObject().getAsJsonObject("description");
            bounds.addProperty("visible_bounds_width", HELD_VISIBLE_BOUNDS);
            bounds.addProperty("visible_bounds_height", HELD_VISIBLE_BOUNDS);
            JsonArray boundsOffset = new JsonArray();
            boundsOffset.add(0);
            boundsOffset.add(0.75);
            boundsOffset.add(0);
            bounds.add("visible_bounds_offset", boundsOffset);
            // Java rotates and scales a held model about its centre, so pivot there too;
            // the hold animations are positioned relative to this centre.
            double[] center = BedrockItemDisplay.centerOf(bone.getAsJsonArray("cubes"));
            JsonArray pivot = new JsonArray();
            for (double value : center) pivot.add(value);
            bone.add("pivot", pivot);
            // Block geometry can name each Java texture slot separately. A held
            // single-sheet attachable instead has one Material.default, so normalize
            // all of its converted face material slots to that Bedrock material.
            for (JsonElement cubeElement : bone.getAsJsonArray("cubes")) {
                JsonObject faces = cubeElement.getAsJsonObject().getAsJsonObject("uv");
                if (faces == null) continue;
                for (var face : faces.entrySet()) {
                    face.getValue().getAsJsonObject().addProperty("material_instance", "default");
                }
            }
            String shorthand = key.namespace() + "_" + key.value();
            String icon = definition.bedrock().iconOverride() != null
                    ? definition.bedrock().iconOverride() : shorthand;

            String modelTexture = "textures/items/" + icon;
            if (atlas != null) {
                modelTexture = "textures/models/items/" + shorthand;
                pack.file(modelTexture + ".png", Writable.bytes(atlas.image()));
            }
            pack.file("models/entity/" + shorthand + ".geo.json", Json.writable(geometry));
            pack.file("attachables/" + shorthand + ".json",
                    Json.writable(BedrockAttachable.heldItem(key, geometryId, modelTexture, shorthand)));
            pack.file(BedrockItemDisplay.animationPath(shorthand), Json.writable(
                    BedrockItemDisplay.animations(shorthand, javaModel, bone.get("name").getAsString(), center,
                            definition.bedrock().holdPose())));
            registerItemTexture(icon, texture);
            registerItem(definition, icon);
            // armorCount is the number of wearable armor pieces, not all attachables.
            return true;
        } catch (Exception e) {
            LOGGER.warning("Cannot convert Bedrock 3D item " + definition.key()
                    + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Resolve texture aliases from a Java model and Kalo's authored texture overrides.
     * Only one actual texture sheet can be represented without rebuilding the UV atlas.
     */
    private static @Nullable Key singleSheet(@NotNull ModelDefinition.Custom custom,
                                              @NotNull JsonObject javaModel) {
        Map<String, String> modelTextures = new TreeMap<>();
        JsonObject textures = javaModel.getAsJsonObject("textures");
        if (textures != null) {
            textures.entrySet().forEach(entry -> {
                if (entry.getValue().isJsonPrimitive()) {
                    modelTextures.put(entry.getKey(), entry.getValue().getAsString());
                }
            });
        }
        Set<Key> used = new HashSet<>();
        JsonArray elements = javaModel.getAsJsonArray("elements");
        if (elements == null || elements.isEmpty()) {
            return null;
        }
        for (JsonElement element : elements) {
            if (!element.isJsonObject()) return null;
            JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
            if (faces == null) continue;
            for (var face : faces.entrySet()) {
                if (!face.getValue().isJsonObject()) return null;
                JsonElement textureValue = face.getValue().getAsJsonObject().get("texture");
                if (textureValue == null) continue;
                Key resolved = resolveTexture(textureValue.getAsString(), custom, modelTextures);
                if (resolved == null) return null;
                used.add(resolved);
                if (used.size() > 1) return null;
            }
        }

        // Models without explicit face references can still use a declared single sheet.
        if (used.isEmpty()) {
            used.addAll(custom.textures().values());
            if (used.isEmpty()) {
                for (String entry : modelTextures.values()) {
                    Key resolved = resolveTexture(entry, custom, modelTextures);
                    if (resolved == null) return null;
                    used.add(resolved);
                    if (used.size() > 1) return null;
                }
            }
        }
        return used.size() == 1 ? used.iterator().next() : null;
    }

    private static @Nullable Key resolveTexture(@NotNull String reference,
                                                 @NotNull ModelDefinition.Custom custom,
                                                 @NotNull Map<String, String> modelTextures) {
        Set<String> visited = new HashSet<>();
        String value = reference;
        while (value.startsWith("#")) {
            String slot = value.substring(1);
            if (!visited.add(slot)) return null;
            Key override = custom.textures().get(slot);
            if (override != null) return override;
            value = modelTextures.get(slot);
            if (value == null) return null;
        }
        // The model's own namespace is the correct default for an unqualified key.
        return Key.key(value.contains(":") ? value : custom.model().namespace() + ":" + value);
    }

    /**
     * Bedrock resolves item icons through a flat atlas keyed by shorthand, not by path, so
     * the texture is copied to a flat location and registered here.
     */
    private void registerItemTexture(@NotNull String icon, @NotNull Key texture) {
        JsonArray paths = new JsonArray();
        paths.add("textures/items/" + icon);
        JsonObject entry = new JsonObject();
        entry.add("textures", paths);
        textureData.add(icon, entry);

        copyTexture(texture, "textures/items/" + icon + ".png");
    }

    /**
     * The item form of a block, so a Bedrock player holds the block rather than a note
     * block.
     *
     * <p>Without this the block's item falls back to its Java base material, and
     * {@code JavaBlockItemCompiler} places every block from a {@code NOTE_BLOCK} stack —
     * so a Bedrock player saw a note block in the hotbar for every custom block, and every
     * block looked identical to every other. Geyser matches on the {@code item_model} that
     * compiler stamps, which is what lets them all share the one vanilla item without
     * colliding.</p>
     *
     * <p>The icon is the block's own face texture drawn flat. A Bedrock client can render a
     * true block preview instead, but that needs the item tied to the custom block's
     * identifier rather than given its own, and a flat icon is the half that is verified.</p>
     */
    private void addBlockItem(@NotNull BlockDefinition definition, @NotNull String shorthand) {
        Key icon = iconTextureFor(definition);
        if (icon == null) {
            return;
        }
        Key key = definition.key();
        // Must stay in step with JavaBlockItemCompiler, which hardcodes NOTE_BLOCK for
        // every block whatever carrier the block itself borrows.
        String javaItem = "minecraft:note_block";
        String bedrockId = key.namespace() + ":" + key.value();
        String iconKey = shorthand + "_item";

        JsonObject mapping = new JsonObject();
        mapping.addProperty("type", "definition");
        mapping.addProperty("model", key.asString());
        mapping.addProperty("bedrock_identifier", bedrockId);
        JsonObject bedrockOptions = new JsonObject();
        bedrockOptions.addProperty("icon", iconKey);
        mapping.add("bedrock_options", bedrockOptions);

        String displayName = plainName(definition.display().name());
        if (displayName != null) {
            mapping.addProperty("display_name", displayName);
        }
        JsonObject components = new JsonObject();
        components.addProperty("minecraft:max_stack_size", 64);
        mapping.add("components", components);

        JsonArray definitions = mappedItems.has(javaItem)
                ? mappedItems.getAsJsonArray(javaItem)
                : new JsonArray();
        definitions.add(mapping);
        mappedItems.add(javaItem, definitions);

        itemRegistrations.add(new BedrockItemRegistration(
                javaItem, bedrockId, key.asString(), iconKey, displayName, 64, null, false));

        registerItemTexture(iconKey, icon);
    }

    /** The face a block's flat inventory icon is drawn from. */
    private static @Nullable Key iconTextureFor(@NotNull BlockDefinition definition) {
        return switch (definition.model()) {
            case BlockModelDefinition.CubeAll cubeAll -> cubeAll.texture();
            case BlockModelDefinition.Cube cube -> cubeFaceTexture(cube.faces(), "up");
            case BlockModelDefinition.Custom custom -> {
                if (custom.textures().isEmpty()) {
                    yield null;
                }
                Map<String, Key> sorted = new TreeMap<>(custom.textures());
                yield sorted.containsKey("all") ? sorted.get("all") : sorted.values().iterator().next();
            }
        };
    }

    /**
     * Adds armor: the attachable that puts it on the Bedrock player model.
     *
     * <p>Separate from {@link #add} because armor needs more than an icon. Java paints an
     * equipment texture onto the player; Bedrock attaches a model and hides the vanilla
     * layer beneath it. Same result, different mechanism — the icon still goes through
     * {@code add} like any other item.</p>
     */
    public void addArmor(@NotNull Iterable<? extends io.kalo.content.armor.Armor> armors) {
        for (io.kalo.content.armor.Armor armor : armors) {
            io.kalo.content.armor.ArmorDefinition definition = armor.armorDefinition();

            if (!definition.item().bedrock().enabled()) {
                continue;
            }
            io.kalo.content.armor.ArmorDefinition.EquipmentTexture equipment = definition.equipment();
            if (equipment == null) {
                // Opted out of a custom worn appearance, so the base material's own armor
                // is correct on Bedrock too.
                continue;
            }

            Key key = definition.key();
            Key source = definition.slot().usesLeggingsLayer() && equipment.leggings() != null
                    ? equipment.leggings()
                    : equipment.humanoid();
            String textureName = source.namespace() + "_" + source.value();

            pack.file(BedrockAttachable.attachablePath(key),
                    Json.writable(BedrockAttachable.attachable(definition, textureName)));

            // Java keeps armor sheets under textures/entity/equipment/<layer>/; Bedrock
            // wants one flat textures/models/armor/ with a numbered suffix.
            int layer = BedrockAttachable.textureLayer(definition.slot());
            copyEquipmentTexture(source, definition.slot(),
                    BedrockAttachable.texturePath(textureName, layer) + ".png");

            attachables++;
        }
    }

    /** Armor sheets live under a different root than item textures on the Java side. */
    private void copyEquipmentTexture(@NotNull Key texture,
                                      @NotNull io.kalo.content.armor.ArmorSlot slot,
                                      @NotNull String destination) {
        String layerDir = slot.usesLeggingsLayer() ? "humanoid_leggings" : "humanoid";
        String source = "assets/" + texture.namespace() + "/textures/entity/equipment/"
                + layerDir + "/" + texture.value() + ".png";

        Writable content = javaSource.file(source);
        if (content != null) {
            pack.file(destination, content);
        }
    }

    /**
     * Adds custom blocks: their Bedrock appearance, and the record a Geyser extension
     * needs to register them.
     *
     * <p>Bedrock has real custom blocks rather than borrowed states, so nothing here
     * mirrors the carrier the Java side uses. What does have to cross over is the pairing
     * — which Java block state corresponds to which Bedrock identifier — because that is
     * what Geyser overrides. The resource pack can only supply the look; registration
     * itself happens inside Geyser.</p>
     *
     * @param allocator supplies the carrier and state each block occupies. The carrier is
     *                  part of the answer, not decoration: a block that spilled onto
     *                  tripwire or scaffolding is not a note block, and naming it as one
     *                  would override a Java state that was never placed.
     */
    public void addBlocks(@NotNull Iterable<? extends Block> blocks,
                          @NotNull java.util.function.Function<Key, BlockStateAllocator.Assignment> allocator,
                          @NotNull java.util.Set<String> skip) {
        for (Block block : blocks) {
            BlockDefinition definition = block.definition();
            if (!definition.bedrock().enabled()) {
                continue;
            }
            if (skip.contains(definition.key().asString())) {
                // Java could not place this block, so Bedrock must not either. Registering
                // on one platform and not the other means a Bedrock player sees something
                // the Java player beside them does not.
                skipped++;
                continue;
            }

            Key key = definition.key();
            // Geyser namespaces every custom block it registers itself, and a
            // custom_mappings file cannot override that, so the identifier is built the
            // one way both registration paths can agree on. The pack's blocks.json is
            // keyed by it, so a mismatch renders the block untextured.
            String shorthand = key.namespace() + "_" + key.value();
            String bedrockId = BedrockBlockRegistration.identifierFor(shorthand);

            JsonElement textures = blockTextures(definition, shorthand);
            if (textures == null) {
                // Custom geometry, which Bedrock needs authored separately.
                skipped++;
                continue;
            }

            JsonObject blockDefinition = new JsonObject();
            blockDefinition.add("textures", textures);
            blockDefinition.addProperty("sound", "stone");
            blockDefinitions.add(bedrockId, blockDefinition);

            JsonObject record = new JsonObject();
            record.addProperty("java_key", key.asString());
            record.addProperty("bedrock_identifier", bedrockId);
            // blocks.json lives in the resource pack; these names live in the block
            // behaviour sent by Geyser. Both halves are required, and the texture names
            // must point at the exact terrain-atlas shorthands generated above.
            Map<String, String> materials = blockMaterialInstances(definition, shorthand);
            JsonObject materialJson = new JsonObject();
            materials.forEach(materialJson::addProperty);
            record.add("material_instances", materialJson);
            JavaBlockMode javaMode = definition.java().mode();
            record.addProperty("java_mode", javaMode.name().toLowerCase(Locale.ROOT));
            BlockStateAllocator.Assignment assignment =
                    javaMode == JavaBlockMode.NATIVE ? allocator.apply(key) : null;
            String javaIdentifier = null;
            if (assignment != null) {
                record.addProperty("java_carrier", assignment.carrier().name());
                record.addProperty("java_carrier_state", assignment.state());
                javaIdentifier = assignment.javaIdentifier();
                record.addProperty("java_identifier", javaIdentifier);
            }
            String displayName = plainName(definition.display().name());
            if (displayName != null) {
                record.addProperty("display_name", displayName);
            }
            float hardness = definition.behaviour().unbreakable()
                    ? Float.MAX_VALUE
                    : definition.behaviour().hardness();
            record.addProperty("hardness", hardness);
            String geometry = definition.model() instanceof BlockModelDefinition.Custom
                    ? BedrockGeometry.identifierFor(key.namespace(), key.value())
                    : "minecraft:geometry.full_block";
            record.addProperty("geometry", geometry);
            mappedBlocks.add(record);
            blockRegistrations.add(new BedrockBlockRegistration(
                    key.asString(), bedrockId, javaIdentifier, geometry, displayName,
                    hardness, materials));
            addBlockItem(definition, shorthand);
        }
    }

    /**
     * Registers each face texture in the terrain atlas and returns what {@code blocks.json}
     * should point at — a single shorthand for a uniform cube, or a per-face object.
     */
    private @Nullable JsonElement blockTextures(@NotNull BlockDefinition definition, @NotNull String shorthand) {
        switch (definition.model()) {
            case BlockModelDefinition.CubeAll cubeAll -> {
                registerTerrainTexture(shorthand, cubeAll.texture());
                return new com.google.gson.JsonPrimitive(shorthand);
            }
            case BlockModelDefinition.Cube cube -> {
                JsonObject faces = new JsonObject();
                // Java's authoring shape allows an `all` fallback plus `top`/`bottom`
                // aliases. Bedrock's blocks.json does not expand those: `side` means
                // only the four lateral faces, and `particle` is not a face at all.
                // Resolve every rendered face explicitly so top and bottom cannot be
                // left untextured.
                for (String face : java.util.List.of(
                        "down", "up", "north", "south", "west", "east")) {
                    Key texture = cubeFaceTexture(cube.faces(), face);
                    String faceShorthand = shorthand + "_" + face;
                    registerTerrainTexture(faceShorthand, texture);
                    faces.addProperty(bedrockFace(face), faceShorthand);
                }
                return faces;
            }
            case BlockModelDefinition.Custom custom -> {
                // A hand-authored Java model: convert its shape to Bedrock geometry and
                // register whatever textures it declares.
                if (custom.textures().isEmpty()) {
                    // The shape may be convertible, but Geyser cannot build a material
                    // instance without a texture slot. Silently emitting an unregistered
                    // shorthand produces the purple/black missing texture in-game.
                    return null;
                }
                JsonObject geometry = convertGeometry(definition, custom);
                if (geometry == null) {
                    return null;
                }
                Map<String, Key> sorted = new TreeMap<>(custom.textures());
                sorted.forEach((slot, texture) -> registerTerrainTexture(
                        shorthand + "_" + BedrockGeometry.materialName(slot), texture));

                // blocks.json requires a valid fallback even though named geometry faces
                // use the explicit material instances in the Geyser registration.
                String fallbackSlot = sorted.containsKey("all")
                        ? "all"
                        : sorted.keySet().iterator().next();
                return new com.google.gson.JsonPrimitive(
                        shorthand + "_" + BedrockGeometry.materialName(fallbackSlot));
            }
        }
    }

    /**
     * Material name -> terrain-atlas shorthand consumed by Geyser's block API.
     *
     * <p>The generated resource pack alone cannot fill this behaviour component. An
     * absent texture makes Geyser fall back to the block identifier, which differs from
     * Kalo's underscore-separated atlas keys.</p>
     */
    private static @NotNull Map<String, String> blockMaterialInstances(
            @NotNull BlockDefinition definition, @NotNull String shorthand) {
        Map<String, String> materials = new TreeMap<>();
        switch (definition.model()) {
            case BlockModelDefinition.CubeAll ignored -> materials.put("*", shorthand);
            case BlockModelDefinition.Cube ignored -> {
                for (String face : java.util.List.of(
                        "down", "up", "north", "south", "west", "east")) {
                    materials.put(face, shorthand + "_" + face);
                }
            }
            case BlockModelDefinition.Custom custom -> {
                new TreeMap<>(custom.textures()).forEach((slot, ignored) -> {
                    String material = BedrockGeometry.materialName(slot);
                    materials.put(material, shorthand + "_" + material);
                });
            }
        }
        return Map.copyOf(materials);
    }

    private static @NotNull Key cubeFaceTexture(@NotNull java.util.Map<String, Key> textures,
                                                 @NotNull String face) {
        Key texture = switch (face) {
            case "down" -> textures.getOrDefault("down", textures.get("bottom"));
            case "up" -> textures.getOrDefault("up", textures.get("top"));
            default -> textures.get(face);
        };
        if (texture == null) {
            texture = textures.get("all");
        }
        if (texture == null) {
            // BlockModelDefinition.Cube validates this invariant. Keeping the guard here
            // makes failures from third-party implementations descriptive.
            throw new IllegalArgumentException("cube has no texture for face '" + face + "'");
        }
        return texture;
    }

    /**
     * Converts the block's Java model into Bedrock geometry and writes it into the pack.
     *
     * <p>Reads the model out of the Java pack rather than off disk, because that pack has
     * already gathered every content pack's assets in one place.</p>
     *
     * @return the geometry, or {@code null} if the model has no shape of its own — a
     *         model that only sets a parent inherits one, which cannot be resolved here
     */
    private @Nullable JsonObject convertGeometry(@NotNull BlockDefinition definition,
                                                 @NotNull BlockModelDefinition.Custom custom) {
        Key model = custom.model();
        String source = "assets/" + model.namespace() + "/models/" + model.value() + ".json";
        Writable content = javaSource.file(source);
        if (content == null) {
            return null;
        }

        try {
            JsonObject javaModel = com.google.gson.JsonParser
                    .parseString(new String(content.toByteArray(), StandardCharsets.UTF_8))
                    .getAsJsonObject();

            Key key = definition.key();
            String identifier = BedrockGeometry.identifierFor(key.namespace(), key.value());
            JsonObject geometry = BedrockGeometry.convert(identifier, javaModel);
            if (geometry == null) {
                return null;
            }

            pack.file("models/blocks/" + key.namespace() + "_" + key.value() + ".geo.json",
                    Json.writable(geometry));
            geometries.addProperty(key.asString(), identifier);
            return geometry;
        } catch (Exception e) {
            return null;
        }
    }

    private void registerTerrainTexture(@NotNull String shorthand, @NotNull Key texture) {
        JsonObject entry = new JsonObject();
        entry.addProperty("textures", "textures/blocks/" + shorthand);
        terrainTextureData.add(shorthand, entry);

        copyTexture(texture, "textures/blocks/" + shorthand + ".png");
    }

    /** Java names cube faces by direction; Bedrock uses up/down/side plus directions. */
    private static @NotNull String bedrockFace(@NotNull String javaFace) {
        return switch (javaFace) {
            case "top" -> "up";
            case "bottom" -> "down";
            case "all" -> "side";
            default -> javaFace;
        };
    }

    /** Pulls a texture out of the Java pack, which already gathered every pack's assets. */
    private void copyTexture(@NotNull Key texture, @NotNull String destination) {
        String source = "assets/" + texture.namespace() + "/textures/" + texture.value() + ".png";
        Writable content = javaSource.file(source);
        if (content != null) {
            pack.file(destination, content);
        }
    }

    /** Writes the files that describe the pack as a whole. Call once, after all adds. */
    public @NotNull Result finish() {
        // Translate Java base-pack resources into Bedrock-native paths before atlas
        // serialization. Custom item/block registrations below are still authoritative.
        JavaAssetsBedrockTranslator.Report translation =
                JavaAssetsBedrockTranslator.translate(javaSource, pack, textureData, terrainTextureData);
        if (translation.textures() > 0 || translation.soundFiles() > 0 || translation.locales() > 0) {
            LOGGER.info("Converted Java base assets for Bedrock: " + translation.textures()
                    + " textures (" + translation.vanillaTextures() + " vanilla overrides), "
                    + translation.soundFiles() + " sounds, " + translation.locales() + " language(s)");
        }
        if (translation.unsupportedAssets() > 0) {
            LOGGER.warning(translation.unsupportedAssets()
                    + " Java asset descriptor(s) not directly translatable (by type: "
                    + translation.unsupportedByType() + "). These are files, NOT a count of"
                    + " broken Bedrock items; custom models need a runtime Geyser"
                    + " item/block identity or a specialized converter. Examples: "
                    + translation.unsupportedExamples());
        }
        JsonObject itemTexture = new JsonObject();
        itemTexture.addProperty("resource_pack_name", "kalo");
        itemTexture.addProperty("texture_name", "atlas.items");
        itemTexture.add("texture_data", textureData);

        pack.file("textures/item_texture.json", Json.writable(itemTexture));
        pack.file("manifest.json", Json.writable(manifest()));

        if (!blockDefinitions.isEmpty()) {
            JsonObject blocks = new JsonObject();
            blocks.addProperty("format_version", "1.21.0");
            blockDefinitions.entrySet().forEach(entry -> blocks.add(entry.getKey(), entry.getValue()));
            pack.file("blocks.json", Json.writable(blocks));

        }
        if (!terrainTextureData.isEmpty()) {
            JsonObject terrain = new JsonObject();
            terrain.addProperty("resource_pack_name", "kalo");
            terrain.addProperty("texture_name", "atlas.terrain");
            terrain.addProperty("padding", 8);
            terrain.addProperty("num_mip_levels", 4);
            terrain.add("texture_data", terrainTextureData);
            pack.file("textures/terrain_texture.json", Json.writable(terrain));
        }

        JsonObject itemMappings = new JsonObject();
        itemMappings.addProperty("format_version", 2);
        itemMappings.add("items", mappedItems);

        int itemDefinitions = mappedItems.entrySet().stream()
                .mapToInt(entry -> entry.getValue().getAsJsonArray().size())
                .sum();
        return new Result(pack, Json.writable(itemMappings), Json.writable(blockMappings()),
                mappedItems.size(), itemDefinitions,
                blockRegistrations.size(), attachables, skipped, generation,
                List.copyOf(blockRegistrations), List.copyOf(itemRegistrations));
    }

    /**
     * Geyser's own custom-block mapping file, keyed by Java base block identifier.
     *
     * <p>Geyser v1 uses {@code state_overrides} for the allocated Java block properties;
     * a full bracketed state identifier is not a valid top-level mapping key. Each Java
     * base block can map to only one Bedrock custom block identifier in this file, so
     * multiple Kalo identifiers sharing one carrier are rejected rather than emitted as
     * a mapping Geyser cannot represent.</p>
     *
     * <p>Its own format, not Kalo's: Geyser reads {@code custom_mappings} natively, so a
     * server that runs Geyser in a separate process needs no Kalo artifact inside it at
     * all. Blocks use {@code format_version} 1 while items use 2, which is why these are
     * two files rather than one.</p>
     *
     * <p>Virtual blocks are absent by definition — they have no carrier state to override,
     * because on Java they are an entity wearing a block's appearance.</p>
     */
    private @NotNull JsonObject blockMappings() {
        // Geyser v1 does not accept a full Java block-state identifier as a JSON key.
        // The key must be the base block (minecraft:note_block), with its property values
        // nested under state_overrides (instrument=harp,note=3,powered=true).
        Map<String, String> bedrockNames = new TreeMap<>();
        Map<String, JsonObject> stateOverridesByJavaBlock = new TreeMap<>();

        for (BedrockBlockRegistration registration : blockRegistrations) {
            if (registration.javaIdentifier() == null) {
                continue;
            }

            String javaStateIdentifier = registration.javaIdentifier();
            int stateStart = javaStateIdentifier.indexOf('[');
            if (stateStart <= 0 || !javaStateIdentifier.endsWith("]")
                    || stateStart == javaStateIdentifier.length() - 2) {
                throw new IllegalStateException("Expected a full Java block-state identifier, got: "
                        + javaStateIdentifier);
            }

            String javaBlock = javaStateIdentifier.substring(0, stateStart);
            String state = javaStateIdentifier.substring(stateStart + 1, javaStateIdentifier.length() - 1);
            // Validate the unbracketed key with the same key parser used for Kalo content.
            Key.key(javaBlock);

            String bedrockName = registration.bedrockName();
            String existingBedrockName = bedrockNames.putIfAbsent(javaBlock, bedrockName);
            if (existingBedrockName != null && !existingBedrockName.equals(bedrockName)) {
                // Geyser's v1 mapping format has one custom block identifier per Java base
                // block. Multiple different Kalo block identifiers cannot safely share
                // one carrier until Kalo compiles them as permutations of one Bedrock block.
                throw new IllegalStateException("Geyser state_overrides for " + javaBlock
                        + " can only use one Bedrock block identifier; found "
                        + existingBedrockName + " and " + bedrockName);
            }

            JsonObject entry = new JsonObject();
            if (registration.displayName() != null) {
                entry.addProperty("display_name", registration.displayName());
            }
            entry.addProperty("geometry", registration.geometry());
            entry.addProperty("destructible_by_mining", registration.hardness());

            JsonObject materials = new JsonObject();
            registration.materialInstances().forEach((slot, texture) -> {
                JsonObject instance = new JsonObject();
                instance.addProperty("texture", texture);
                instance.addProperty("render_method", "opaque");
                instance.addProperty("face_dimming", true);
                instance.addProperty("ambient_occlusion", true);
                materials.add(slot, instance);
            });
            entry.add("material_instances", materials);

            JsonObject stateOverrides = stateOverridesByJavaBlock.computeIfAbsent(
                    javaBlock, ignored -> new JsonObject());
            if (stateOverrides.has(state)) {
                throw new IllegalStateException("Duplicate Geyser Java block state: "
                        + javaStateIdentifier);
            }
            stateOverrides.add(state, entry);
        }

        JsonObject blocks = new JsonObject();
        stateOverridesByJavaBlock.forEach((javaBlock, stateOverrides) -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", bedrockNames.get(javaBlock));
            // Kalo only owns the allocated states, not every other state of the carrier.
            entry.addProperty("included_in_creative_inventory", false);
            entry.addProperty("only_override_states", true);
            entry.add("state_overrides", stateOverrides);
            blocks.add(javaBlock, entry);
        });

        JsonObject mappings = new JsonObject();
        mappings.addProperty("format_version", 1);
        mappings.add("blocks", blocks);
        return mappings;
    }

    /**
     * @param pack        the Bedrock pack, ready to be written as {@code .mcpack}
     * @param itemMappings  Geyser's custom_mappings file for items (format_version 2)
     * @param blockMappings Geyser's custom_mappings file for blocks (format_version 1);
     *                      a separate file because the two formats version separately
     * @param mappedCount  how many vanilla items carry at least one custom definition
     * @param itemCount    how many custom items exist across them — the number a reader
     *                     expects, since a thousand custom items may all sit on PAPER
     * @param blockCount   how many custom blocks got a Bedrock appearance
     * @param armorCount   how many armor pieces render on the Bedrock player model
     * @param skippedCount content Bedrock did not get, whether because it needs geometry
     *                     Kalo cannot produce or because Java could not place it either
     */
    public record Result(@NotNull ResourcePack pack,
                         @NotNull Writable itemMappings, @NotNull Writable blockMappings,
                         int mappedCount, int itemCount, int blockCount, int armorCount,
                         int skippedCount,
                         @NotNull BedrockRegistrationSnapshot.Generation generation,
                         @NotNull List<BedrockBlockRegistration> registrations,
                         @NotNull List<BedrockItemRegistration> itemRegistrations) {
        public Result {
            registrations = List.copyOf(registrations);
            itemRegistrations = List.copyOf(itemRegistrations);
        }
    }

    private static @Nullable String plainName(@NotNull ItemDefinition definition) {
        return plainName(definition.display().name());
    }

    private static @Nullable String plainName(
            @Nullable net.kyori.adventure.text.Component component) {
        return component == null
                ? null
                : PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static @NotNull JsonObject manifest() {
        JsonObject header = new JsonObject();
        header.addProperty("name", "Kalo Bedrock Content");
        header.addProperty("description", "Generated by Kalo");
        header.addProperty("uuid", stableUuid("kalo-bedrock-header"));
        header.add("version", version());
        // Oldest Bedrock version this pack's format is valid for.
        header.add("min_engine_version", engineVersion());

        JsonObject module = new JsonObject();
        module.addProperty("type", "resources");
        module.addProperty("description", "Kalo generated resources");
        module.addProperty("uuid", stableUuid("kalo-bedrock-module"));
        module.add("version", version());

        JsonArray modules = new JsonArray();
        modules.add(module);

        JsonObject manifest = new JsonObject();
        manifest.addProperty("format_version", 2);
        manifest.add("header", header);
        manifest.add("modules", modules);
        return manifest;
    }

    /** Bedrock manifests take versions as [major, minor, patch], not as a string. */
    private static @NotNull JsonArray version() {
        JsonArray version = new JsonArray();
        version.add(1);
        version.add(0);
        version.add(0);
        return version;
    }

    private static @NotNull JsonArray engineVersion() {
        JsonArray version = new JsonArray();
        version.add(1);
        version.add(21);
        version.add(0);
        return version;
    }

    /**
     * Derived from a fixed name so the pack keeps the same identity across regenerations
     * — a changing uuid makes Bedrock treat it as a different pack every time.
     */
    private static @NotNull String stableUuid(@NotNull String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
