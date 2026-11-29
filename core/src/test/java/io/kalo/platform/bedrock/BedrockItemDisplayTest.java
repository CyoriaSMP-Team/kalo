package io.kalo.platform.bedrock;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.kalo.content.item.definition.BedrockOptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BedrockItemDisplayTest {

    private static final double[] CENTER = {0, 8, 0};

    private static JsonObject pose(JsonObject out, boolean firstPerson) {
        return out.getAsJsonObject("animations")
                .getAsJsonObject(BedrockItemDisplay.animationId("ns_a", firstPerson))
                .getAsJsonObject("bones").getAsJsonObject("kalo");
    }

    private static double at(JsonObject pose, String key, int index) {
        return pose.getAsJsonArray(key).get(index).getAsDouble();
    }

    private static double scaleAt(JsonObject pose, int axis) {
        return pose.has("scale") ? at(pose, "scale", axis) : 1.0;
    }

    @Test
    void neutralItemUsesSeparateFirstAndThirdPersonHandFrames() {
        JsonObject out = BedrockItemDisplay.animations("ns_a", new JsonObject(), "kalo", CENTER, null);
        JsonObject first = pose(out, true);
        JsonObject third = pose(out, false);

        // First person is solved in the camera/arm frame; third person follows the arm frame.
        assertEquals(-4.02055, at(first, "position", 0), 0.0001);
        assertEquals(18.89961, at(first, "position", 1), 0.0001);
        assertEquals(-2.94805, at(first, "position", 2), 0.0001);
        assertEquals(0, at(third, "position", 0), 0.0001);
        assertEquals(13, at(third, "position", 1), 0.0001);
        assertEquals(-3, at(third, "position", 2), 0.0001);

        assertNotEquals(at(first, "rotation", 0), at(third, "rotation", 0));
        assertTrue(first.has("rotation"));
        assertTrue(third.has("rotation"));
        assertTrue(!first.has("scale"));
        assertTrue(!third.has("scale"));
    }

    @Test
    void eachJavaDisplayContextIsSolvedAgainstItsOwnFrame() {
        JsonObject model = JsonParser.parseString("""
                {
                  "display": {
                    "firstperson_righthand": {
                      "rotation": [10, 20, 30],
                      "translation": [1, 2, 3],
                      "scale": [0.5, 1.0, 1.5]
                    },
                    "thirdperson_righthand": {
                      "rotation": [0, -90, 25],
                      "translation": [0, 4, 0],
                      "scale": [2, 2, 2]
                    }
                  }
                }
                """).getAsJsonObject();

        JsonObject out = BedrockItemDisplay.animations("ns_a", model, "kalo", CENTER, null);
        JsonObject first = pose(out, true);
        JsonObject third = pose(out, false);

        assertNotEquals(at(first, "position", 0), at(third, "position", 0));
        assertNotEquals(at(first, "rotation", 1), at(third, "rotation", 1));

        // Java's three scale axes survive conversion, including non-uniform scale.
        assertEquals(0.5, at(first, "scale", 0), 0.000001);
        assertEquals(1.0, at(first, "scale", 1), 0.000001);
        assertEquals(1.5, at(first, "scale", 2), 0.000001);
        assertEquals(2.0, at(third, "scale", 0), 0.000001);
        assertEquals(2.0, at(third, "scale", 1), 0.000001);
        assertEquals(2.0, at(third, "scale", 2), 0.000001);
    }

    @Test
    void bedrockOverrideIsAppliedAfterThePerspectiveSolution() {
        JsonObject baseline = BedrockItemDisplay.animations(
                "ns_a", new JsonObject(), "kalo", CENTER, null);
        BedrockOptions.HoldPose override = new BedrockOptions.HoldPose(null,
                new BedrockOptions.View(List.of(1.0, 2.0, 3.0),
                        List.of(0.0, 90.0, 0.0), 0.5));
        JsonObject corrected = BedrockItemDisplay.animations(
                "ns_a", new JsonObject(), "kalo", CENTER, override);

        JsonObject baseThird = pose(baseline, false);
        JsonObject changedThird = pose(corrected, false);
        JsonObject unchangedFirst = pose(corrected, true);
        JsonObject baselineFirst = pose(baseline, true);

        for (int axis = 0; axis < 3; axis++) {
            assertEquals(at(baseThird, "position", axis) + axis + 1,
                    at(changedThird, "position", axis), 0.000001);
            assertEquals(scaleAt(baseThird, axis) * 0.5,
                    at(changedThird, "scale", axis), 0.000001);
            assertEquals(at(baselineFirst, "position", axis),
                    at(unchangedFirst, "position", axis), 0.000001);
            assertEquals(at(baselineFirst, "rotation", axis),
                    at(unchangedFirst, "rotation", axis), 0.000001);
        }
        assertEquals(at(baseThird, "rotation", 1) + 90,
                at(changedThird, "rotation", 1), 0.000001);
    }
    @Test
    void rspmPivotContractKeepsModelBoundingBoxCentreOutOfBonePivotInput() {
        JsonObject model = JsonParser.parseString("""
                {
                  "elements": [
                    {"from": [7, 12.25, -2.75], "to": [9, 14.25, 22]},
                    {"from": [6.2, 12.25, 22], "to": [9.75, 15.75, 25.34]}
                  ],
                  "display": {
                    "thirdperson_righthand": {
                      "rotation": [-90, 0, 0],
                      "translation": [0, -1, 4.75],
                      "scale": [0.6, 0.6, 0.6]
                    }
                  }
                }
                """).getAsJsonObject();

        double[] boundingCenter = BedrockItemDisplay.centerOf(
                BedrockGeometry.convert("geometry.test.item", model)
                        .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                        .getAsJsonArray("bones").get(0).getAsJsonObject()
                        .getAsJsonArray("cubes"));
        assertNotEquals(0.0, boundingCenter[0], 0.000001);
        assertNotEquals(0.0, boundingCenter[2], 0.000001);
        // RSPM's geometry frame has Y centred at Java's model origin (subtract 8).
        double rspmPivotY = boundingCenter[1] - 8.0;
        assertEquals(6.0, rspmPivotY, 0.000001);

        JsonObject out = BedrockItemDisplay.animations("ns_a", model, "kalo", new double[]{0, 0, 0}, null);
        JsonObject third = pose(out, false);
        assertEquals(-0.0, at(third, "position", 0), 0.0001);
        assertEquals(30.55, at(third, "position", 1), 0.0001);
        assertEquals(-2.0, at(third, "position", 2), 0.0001);
        assertEquals(0.6, scaleAt(third, 0), 0.000001);
    }

}
