package io.kalo.platform.bedrock;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BedrockItemIconRendererTest {

    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;

    private static BufferedImage solid(int argb) {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setRGB(x, y, argb);
        return image;
    }

    private static JsonObject model(String gui) {
        return JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],"faces":{
                  "up":{"uv":[0,0,16,16],"texture":"#top"},
                  "north":{"uv":[0,0,16,16],"texture":"#side"},
                  "south":{"uv":[0,0,16,16],"texture":"#side"},
                  "east":{"uv":[0,0,16,16],"texture":"#side"},
                  "west":{"uv":[0,0,16,16],"texture":"#side"},
                  "down":{"uv":[0,0,16,16],"texture":"#side"}}}],
                 "display":{"gui":%s}}""".formatted(gui)).getAsJsonObject();
    }

    private static BufferedImage draw(JsonObject model) throws Exception {
        byte[] png = BedrockItemIconRenderer.render(model,
                ref -> ref.equals("#top") ? solid(GREEN) : solid(RED));
        assertNotNull(png);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        if (System.getenv("KALO_ICON_DUMP") != null) {
            Files.write(Path.of(System.getenv("KALO_ICON_DUMP")), png);
        }
        return image;
    }

    @Test
    void isometricGuiShowsTheTopAboveTwoSides() throws Exception {
        BufferedImage image = draw(model("{\"rotation\":[30,225,0],\"scale\":[0.625,0.625,0.625]}"));
        assertEquals(BedrockItemIconRenderer.SIZE, image.getWidth());
        int middle = image.getWidth() / 2;
        assertEquals(GREEN, image.getRGB(middle, image.getHeight() / 2 - 25), "the top face is drawn above the middle");
        assertEquals(RED, image.getRGB(middle - 20, image.getHeight() / 2 + 20), "left side");
        assertEquals(RED, image.getRGB(middle + 20, image.getHeight() / 2 + 20), "right side");
        boolean red = false;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) red |= image.getRGB(x, y) == RED;
        assertTrue(red, "a side face is visible");
    }

    @Test
    void withoutGuiTheFrontFaceFillsTheIcon() throws Exception {
        BufferedImage image = draw(JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],"faces":{
                  "south":{"uv":[0,0,16,16],"texture":"#side"}}}]}""").getAsJsonObject());
        assertEquals(RED, image.getRGB(2, 2));
        assertEquals(RED, image.getRGB(BedrockItemIconRenderer.SIZE - 3, BedrockItemIconRenderer.SIZE - 3));
    }

    @Test
    void transparentPixelsAreNotDrawn() throws Exception {
        BufferedImage hollow = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        byte[] png = BedrockItemIconRenderer.render(JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],"faces":{
                  "south":{"uv":[0,0,16,16],"texture":"#side"}}}]}""").getAsJsonObject(), ref -> hollow);
        assertNull(png, "an all-transparent model draws nothing, so the caller keeps the raw sheet");
    }

    @Test
    void modelWithoutElementsDrawsNothing() {
        assertNull(BedrockItemIconRenderer.render(new JsonObject(), ref -> solid(RED)));
    }
}
