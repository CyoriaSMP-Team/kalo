package io.kalo.platform.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The coordinate maths is the part that fails invisibly — a mirrored model still looks
 * like a model — so it is pinned here rather than left to a visual check.
 */
class BedrockGeometryTest {

    private static JsonObject model(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonObject firstCube(JsonObject geometry) {
        return geometry.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                .getAsJsonArray("bones").get(0).getAsJsonObject()
                .getAsJsonArray("cubes").get(0).getAsJsonObject();
    }

    private static double[] doubles(JsonArray array) {
        double[] values = new double[array.size()];
        for (int i = 0; i < array.size(); i++) {
            values[i] = array.get(i).getAsDouble();
        }
        return values;
    }

    @Test
    void aFullBlockLandsAtTheBedrockOrigin() {
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],"faces":{}}]}
                """));

        assertNotNull(geometry);
        JsonObject cube = firstCube(geometry);

        // Bedrock centres X and Z on the block and measures Y from the floor.
        assertArrayEquals(new double[]{-8, 0, -8}, doubles(cube.getAsJsonArray("origin")));
        assertArrayEquals(new double[]{16, 16, 16}, doubles(cube.getAsJsonArray("size")));
    }

    @Test
    void xIsMirroredSoTheOriginComesFromTheFarCorner() {
        // The failure this guards: using from.x - 8 gives 2 here instead of -4, which is
        // only visibly wrong once the model is asymmetric.
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[10,0,3],"to":[12,4,5],"faces":{}}]}
                """));

        JsonObject cube = firstCube(geometry);
        assertArrayEquals(new double[]{-4, 0, -5}, doubles(cube.getAsJsonArray("origin")));
        assertArrayEquals(new double[]{2, 4, 2}, doubles(cube.getAsJsonArray("size")));
    }

    @Test
    void faceNamesStayPutBecauseTheCubeCoordinatesAlreadyMirrorX() {
        assertEquals("east", BedrockGeometry.mirrorFace("east"));
        assertEquals("west", BedrockGeometry.mirrorFace("west"));
        assertEquals("north", BedrockGeometry.mirrorFace("north"));
        assertEquals("up", BedrockGeometry.mirrorFace("up"));
    }

    @Test
    void uvCornersBecomeACornerPlusASize() {
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],
                  "faces":{"north":{"uv":[2,3,10,11],"texture":"#0"}}}]}
                """));

        JsonObject north = firstCube(geometry).getAsJsonObject("uv").getAsJsonObject("north");
        assertArrayEquals(new double[]{2, 3}, doubles(north.getAsJsonArray("uv")));
        assertArrayEquals(new double[]{8, 8}, doubles(north.getAsJsonArray("uv_size")));
    }

    @Test
    void flippedUvsKeepTheirNegativeSize() {
        // Java allows the corners in either order to flip a texture. Bedrock supports
        // negative uv_size too; abs() would erase the authored flip.
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],
                  "faces":{"north":{"uv":[10,11,2,3]}}}]}
                """));

        JsonObject north = firstCube(geometry).getAsJsonObject("uv").getAsJsonObject("north");
        assertArrayEquals(new double[]{10, 11}, doubles(north.getAsJsonArray("uv")));
        assertArrayEquals(new double[]{-8, -8}, doubles(north.getAsJsonArray("uv_size")));
    }

    @Test
    void aFaceWithNoUvUsesJavasExactInferredCoordinates() {
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],"faces":{"north":{"texture":"#0"}}}]}
                """));

        JsonObject north = firstCube(geometry).getAsJsonObject("uv").getAsJsonObject("north");
        assertArrayEquals(new double[]{0, 0}, doubles(north.getAsJsonArray("uv")));
        assertArrayEquals(new double[]{16, 16}, doubles(north.getAsJsonArray("uv_size")));
        assertEquals("0", north.get("material_instance").getAsString());
    }

    @Test
    void elementRotationCarriesOverWithTheMirroredSign() {
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],
                  "rotation":{"origin":[8,8,8],"axis":"y","angle":22.5},"faces":{}}]}
                """));

        JsonObject cube = firstCube(geometry);
        assertArrayEquals(new double[]{0, 8, 0}, doubles(cube.getAsJsonArray("pivot")));
        assertArrayEquals(new double[]{0, 22.5, 0}, doubles(cube.getAsJsonArray("rotation")));
    }

    @Test
    void horizontalFacesReverseTheirUvDirectionForBedrock() {
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],
                  "faces":{"up":{"uv":[2,3,10,11]}}}]}
                """));

        JsonObject up = firstCube(geometry).getAsJsonObject("uv").getAsJsonObject("up");
        assertArrayEquals(new double[]{10, 11}, doubles(up.getAsJsonArray("uv")));
        assertArrayEquals(new double[]{-8, -8}, doubles(up.getAsJsonArray("uv_size")));
    }

    @Test
    void faceUvRotationAndTextureSlotSurviveConversion() {
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],
                  "faces":{"south":{"uv":[0,0,16,16],"rotation":90,"texture":"#side"}}}]}
                """));

        JsonObject south = firstCube(geometry).getAsJsonObject("uv").getAsJsonObject("south");
        assertEquals(90, south.get("uv_rotation").getAsInt());
        assertEquals("side", south.get("material_instance").getAsString());
    }

    @Test
    void aParentOnlyModelHasNoShapeToConvert() {
        // Very common: a model that just points at block/cube_all and sets textures.
        assertNull(BedrockGeometry.convert("geometry.kalo.x", model("""
                {"parent":"minecraft:block/cube_all","textures":{"all":"testpack:block/x"}}
                """)));
    }

    @Test
    void geometryIdentifiersAreNamespacedPerPack() {
        // Two packs may both define "chair"; the identifier has to keep them apart.
        assertEquals("geometry.kalo.testpack_chair", BedrockGeometry.identifierFor("testpack", "chair"));
    }

    @Test
    void wholeNumbersSerializeWithoutADecimalPoint() {
        // Bedrock's own geometry files look like this, and a diff against them should not
        // be all noise.
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.x", model("""
                {"elements":[{"from":[0,0,0],"to":[16,16,16],"faces":{}}]}
                """));

        assertTrue(geometry.toString().contains("[-8,0,-8]"), geometry.toString());
    }

    private static void assertArrayEquals(double[] expected, double[] actual) {
        org.junit.jupiter.api.Assertions.assertArrayEquals(expected, actual, 1e-9);
    }

    @Test
    void aReversedFromToIsTheSameBoxNotANegativeSize() {
        // Seen in a real Blockbench export: an outline cube authored from the far corner.
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.t", model("""
                {"elements":[{"from":[16.36,24.79,16.36],"to":[-0.36,-1.05,-0.36],
                  "faces":{"north":{"uv":[0,0,2,2],"texture":"#0"}}}]}
                """));
        JsonObject cube = firstCube(geometry);
        double[] size = doubles(cube.getAsJsonArray("size"));
        for (double axis : size) {
            assertTrue(axis >= 0, "cube size must not be negative, got " + axis);
        }
        assertEquals(16.72, size[0], 1e-9);
        assertEquals(25.84, size[1], 1e-9);
        double[] origin = doubles(cube.getAsJsonArray("origin"));
        assertEquals(8 - 16.36, origin[0], 1e-9);
        assertEquals(-1.05, origin[1], 1e-9);
        assertEquals(-0.36 - 8, origin[2], 1e-9);
    }

    @Test
    void javaUvsStayInTheSixteenGridWhateverTheBlockbenchTextureSize() {
        // 28px of a 36px sheet is exported by Blockbench as 12.44444; it must still read as 12.44444/16
        // of the image in Bedrock, so the declared grid is 16x16 and the UV is passed through.
        JsonObject geometry = BedrockGeometry.convert("geometry.kalo.t", model("""
                {"texture_size":[36,36],"elements":[{"from":[0,0,0],"to":[2,2,2],
                  "faces":{"north":{"uv":[12.44444,11.55556,13.33333,11.88889],"texture":"#0"}}}]}
                """));
        JsonObject description = geometry.getAsJsonArray("minecraft:geometry").get(0)
                .getAsJsonObject().getAsJsonObject("description");
        assertEquals(16, description.get("texture_width").getAsInt());
        assertEquals(16, description.get("texture_height").getAsInt());
        JsonObject north = firstCube(geometry).getAsJsonObject("uv").getAsJsonObject("north");
        assertEquals(12.44444, north.getAsJsonArray("uv").get(0).getAsDouble(), 1e-9);
    }
}
