package io.kalo.platform.bedrock;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.kalo.content.item.definition.ItemDefinition;
import io.kalo.content.item.definition.ModelDefinition;
import io.kalo.pack.PackFormats;
import io.kalo.pack.PackMeta;
import io.kalo.pack.ResourcePack;
import io.kalo.pack.ResourcePackImpl;
import io.kalo.pack.Writable;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The held-item converter derived from ResourcePackManager, driven through Kalo's adapter. */
class RspmItemConverterTest {

    private static byte[] png(int size) throws IOException {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                image.setRGB(x, y, 0xFFCC3322);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", out);
        return out.toByteArray();
    }

    private static ResourcePack javaPack() throws IOException {
        ResourcePack java = new ResourcePackImpl(PackMeta.of(PackFormats.CURRENT, "java"));
        java.file("assets/testpack/textures/item/wrench.png", Writable.bytes(png(32)));
        java.file("assets/testpack/models/item/wrench.json", Writable.string("""
                {
                  "texture_size":[64,64],
                  "textures":{"0":"testpack:item/wrench"},
                  "elements":[{
                    "from":[4,0,4],"to":[12,12,12],
                    "faces":{"north":{"texture":"#0","uv":[0,0,8,8]}}
                  }],
                  "display":{"thirdperson_righthand":{"translation":[0,2,0],"scale":[0.5,0.5,0.5]}}
                }
                """));
        return java;
    }

    @Test
    void producesTheFullHeldItemBundleNamedForTheItem() throws Exception {
        Key key = Key.key("testpack", "wrench");
        JsonObject model = JsonParser.parseString(
                new String(javaPack().file("assets/testpack/models/item/wrench.json").toByteArray())).getAsJsonObject();

        RspmItemConverter.Output out = RspmItemConverter.convert(key, "testpack_wrench", model, javaPack());

        assertNotNull(out);
        Map<String, byte[]> files = out.files();
        assertTrue(files.containsKey("attachables/testpack_wrench.json"), files.keySet().toString());
        assertTrue(files.containsKey("models/entity/testpack_wrench.geo.json"));
        assertTrue(files.containsKey("animations/testpack_wrench.animation.json"));
        assertTrue(files.containsKey("textures/items/testpack_wrench.png"), "rendered inventory icon");
        assertEquals("textures/items/testpack_wrench", out.iconPath());

        JsonObject attachable = JsonParser.parseString(new String(files.get("attachables/testpack_wrench.json")))
                .getAsJsonObject().getAsJsonObject("minecraft:attachable").getAsJsonObject("description");
        // Must equal the item's Bedrock identifier, which is its Kalo key.
        assertEquals("testpack:wrench", attachable.get("identifier").getAsString());
    }

    @Test
    void uvsAreInAtlasPixelsOnTheDeclaredAtlasSize() throws Exception {
        Key key = Key.key("testpack", "wrench");
        JsonObject model = JsonParser.parseString(
                new String(javaPack().file("assets/testpack/models/item/wrench.json").toByteArray())).getAsJsonObject();

        RspmItemConverter.Output out = RspmItemConverter.convert(key, "testpack_wrench", model, javaPack());

        assertNotNull(out);
        JsonObject geometry = JsonParser.parseString(new String(out.files().get("models/entity/testpack_wrench.geo.json")))
                .getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        // The 32px texture is the atlas; Java UV 0..8 of 16 is 16 of its 32 pixels, whatever texture_size says.
        assertEquals(32, geometry.getAsJsonObject("description").get("texture_width").getAsInt());
        JsonObject north = geometry.getAsJsonArray("bones").get(0).getAsJsonObject()
                .getAsJsonArray("cubes").get(0).getAsJsonObject().getAsJsonObject("uv").getAsJsonObject("north");
        assertEquals(16, north.getAsJsonArray("uv_size").get(0).getAsDouble(), 1e-9);
    }

    @Test
    void theCompilerUsesItWhenAskedAndRegistersTheRenderedIcon() throws Exception {
        ItemDefinition definition = ItemDefinition.builder(Key.key("testpack", "wrench"))
                .model(new ModelDefinition.Custom(Key.key("testpack", "item/wrench"), Map.of()))
                .build();
        ResourcePack bedrock = new ResourcePackImpl(PackMeta.of(0, "bedrock"));
        BedrockPackCompiler compiler = new BedrockPackCompiler(javaPack(), bedrock);
        compiler.useRspmItemConverter(true);
        compiler.add(List.of(new BedrockPackCompilerTest.StubItem(definition)));
        BedrockPackCompiler.Result result = compiler.finish();

        assertEquals(1, result.itemCount());
        assertEquals(0, result.skippedCount());
        assertNotNull(result.pack().file("attachables/testpack_wrench.json"));
        assertNotNull(result.pack().file("textures/items/testpack_wrench.png"));
        String itemTexture = new String(result.pack().file("textures/item_texture.json").toByteArray());
        assertTrue(itemTexture.contains("textures/items/testpack_wrench"), itemTexture);
    }
}
