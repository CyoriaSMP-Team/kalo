package io.kalo.platform.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.kalo.content.item.definition.BedrockOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Turns Java's display transforms into the two Bedrock held-item animations.
 * The perspective-specific coordinate solving lives in {@link BedrockHeldItemPoseSolver}.
 */
final class BedrockItemDisplay {

    static final String FIRST_PERSON = "firstperson_righthand";
    static final String THIRD_PERSON = "thirdperson_righthand";

    private BedrockItemDisplay() {
    }

    static @NotNull String animationId(@NotNull String shorthand, boolean firstPerson) {
        return "animation." + shorthand + (firstPerson ? ".hold_first_person" : ".hold_third_person");
    }

    static @NotNull String animationPath(@NotNull String shorthand) {
        return "animations/" + shorthand + ".animation.json";
    }

    /**
     * @param javaModel the resolved model; its {@code display} may be absent
     * @param boneName  the bone carrying the hand binding, which is what gets animated
     * @param bonePivot the Bedrock geometry bone pivot in file coordinates (RSPM contract)
     * @param override  optional per-item correction, applied after frame solving
     */
    static @NotNull JsonObject animations(@NotNull String shorthand, @NotNull JsonObject javaModel,
                                          @NotNull String boneName, double[] bonePivot,
                                          @Nullable BedrockOptions.HoldPose override) {
        JsonObject display = javaModel.has("display") && javaModel.get("display").isJsonObject()
                ? javaModel.getAsJsonObject("display") : new JsonObject();

        JsonObject animations = new JsonObject();
        animations.add(animationId(shorthand, true),
                pose(boneName, display.get(FIRST_PERSON), bonePivot,
                        override == null ? null : override.firstPerson(),
                        BedrockHeldItemPoseSolver.Perspective.FIRST_PERSON));
        animations.add(animationId(shorthand, false),
                pose(boneName, display.get(THIRD_PERSON), bonePivot,
                        override == null ? null : override.thirdPerson(),
                        BedrockHeldItemPoseSolver.Perspective.THIRD_PERSON));

        JsonObject root = new JsonObject();
        root.addProperty("format_version", "1.10.0");
        root.add("animations", animations);
        return root;
    }

    private static @NotNull JsonObject pose(@NotNull String bone, @Nullable JsonElement authored,
                                            double[] bonePivot, BedrockOptions.@Nullable View override,
                                            BedrockHeldItemPoseSolver.Perspective perspective) {
        BedrockHeldItemPoseSolver.Display display = readDisplay(authored);
        BedrockHeldItemPoseSolver.Pose solved =
                BedrockHeldItemPoseSolver.solve(perspective, display, bonePivot);

        double[] position = solved.position().toArray();
        double[] rotation = solved.rotation().toArray();
        double[] scale = solved.scale().toArray();

        // User-authored Bedrock offsets are deliberately applied after the calibrated
        // Java-to-Bedrock frame conversion, so they remain intuitive bone-space deltas.
        if (override != null) {
            add(position, override.position());
            add(rotation, override.rotation());
            if (override.scale() != null) {
                for (int axis = 0; axis < scale.length; axis++) {
                    scale[axis] *= override.scale();
                }
            }
        }

        JsonObject boneAnimation = new JsonObject();
        boneAnimation.add("rotation", array(rotation));
        boneAnimation.add("position", array(position));
        if (!isIdentityScale(scale)) {
            // Bedrock bone animations accept per-axis scale. Retain Java's non-uniform
            // scaling instead of collapsing X/Y/Z into one average value.
            boneAnimation.add("scale", array(scale));
        }

        JsonObject bones = new JsonObject();
        bones.add(bone, boneAnimation);
        JsonObject animation = new JsonObject();
        animation.addProperty("loop", true);
        animation.add("bones", bones);
        return animation;
    }

    private static BedrockHeldItemPoseSolver.Display readDisplay(@Nullable JsonElement authored) {
        if (authored == null || !authored.isJsonObject()) {
            return BedrockHeldItemPoseSolver.Display.identity();
        }

        JsonObject transform = authored.getAsJsonObject();
        return new BedrockHeldItemPoseSolver.Display(
                vector(transform.get("translation"), 0),
                vector(transform.get("rotation"), 0),
                vector(transform.get("scale"), 1)
        );
    }

    /** Centre of the converted cubes' bounding box, ignoring per-cube rotation. */
    static double[] centerOf(@NotNull JsonArray cubes) {
        double[] min = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] max = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (JsonElement element : cubes) {
            JsonObject cube = element.getAsJsonObject();
            JsonArray origin = cube.getAsJsonArray("origin");
            JsonArray size = cube.getAsJsonArray("size");
            for (int axis = 0; axis < 3; axis++) {
                double low = origin.get(axis).getAsDouble();
                min[axis] = Math.min(min[axis], low);
                max[axis] = Math.max(max[axis], low + size.get(axis).getAsDouble());
            }
        }
        return new double[]{(min[0] + max[0]) / 2, (min[1] + max[1]) / 2, (min[2] + max[2]) / 2};
    }

    private static BedrockHeldItemPoseSolver.Vec3 vector(@Nullable JsonElement element, double fallback) {
        double[] values = {fallback, fallback, fallback};
        if (element != null && element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int index = 0; index < 3 && index < array.size(); index++) {
                if (array.get(index).isJsonPrimitive()
                        && array.get(index).getAsJsonPrimitive().isNumber()) {
                    values[index] = array.get(index).getAsDouble();
                }
            }
        }
        return BedrockHeldItemPoseSolver.Vec3.from(values);
    }

    private static void add(double[] target, @Nullable List<Double> delta) {
        if (delta == null) return;
        for (int axis = 0; axis < 3 && axis < delta.size(); axis++) {
            target[axis] += delta.get(axis);
        }
    }

    private static boolean isIdentityScale(double[] scale) {
        return scale[0] == 1.0 && scale[1] == 1.0 && scale[2] == 1.0;
    }

    private static JsonArray array(double[] values) {
        JsonArray array = new JsonArray();
        for (double value : values) {
            array.add(Math.abs(value) < 0.0000001 ? 0 : value);
        }
        return array;
    }
}
