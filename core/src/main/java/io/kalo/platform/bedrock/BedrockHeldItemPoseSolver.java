// SPDX-License-Identifier: LGPL-3.0-only
//
// This file is a derivative of HeldItemTransform from ResourcePackManager
// (https://github.com/MagmaGuy/ResourcePackManager) by MagmaGuy, which its project page on
// Modrinth lists under the GNU Lesser General Public License v3.0 only. It is therefore
// distributed under LGPL-3.0-only, not under Kalo's MIT license. Changes: rewritten against
// Kalo's own Vec3/Matrix3 types and its Display/Pose records. See LICENSES/ and
// THIRD_PARTY_NOTICES.md. The rest of Kalo stays MIT; Kalo's source and build are public, so
// this file can be modified and the plugin rebuilt with `./gradlew shadowJar`.
package io.kalo.platform.bedrock;

/**
 * Solves Java's two held-item display contexts against Bedrock's player hand rig.
 *
 * <p>Java applies item transforms in a camera/model frame. Bedrock applies animation
 * transforms to a bone bound to the player's item slot. The two frames are not aligned,
 * and the camera frame only exists in first person, so each view gets its own calibrated
 * basis and hand anchor.</p>
 *
 * <p>The rig constants correspond to the vanilla Bedrock player resource-pack pose used
 * by Bedrock 1.21.130 and newer. Keep the calibration isolated here so a client-version
 * change can be measured and updated without changing model parsing or pack generation.</p>
 */
final class BedrockHeldItemPoseSolver {

    private static final Vec3 JAVA_BLOCK_CENTER = new Vec3(0, 8, 0);
    private static final Vec3 ITEM_SLOT_BINDING_POINT = new Vec3(0, 24, 0);

    private static final Vec3 RIGHT_ARM_PIVOT = new Vec3(-5, 22, 0);
    private static final Vec3 RIGHT_ITEM_PIVOT = new Vec3(-6, 15, 1);

    // First-person player pose and camera calibration.
    private static final Vec3 FIRST_PERSON_ARM_POSITION = new Vec3(13.5, -10, 12);
    private static final Vec3 FIRST_PERSON_ARM_ROTATION = new Vec3(95, -45, 115);
    private static final Vec3 FIRST_PERSON_ITEM_POSITION = new Vec3(0, 0, -1);
    private static final Vec3 FIRST_PERSON_CAMERA_POSITION = new Vec3(0, 27.41, 0);
    private static final Vec3 JAVA_FIRST_PERSON_HAND = new Vec3(0.56, -0.52, -0.72);

    // Java's third-person hand-layer offset, measured in model pixels.
    private static final Vec3 THIRD_PERSON_ITEM_OFFSET = new Vec3(1, 2, -10);

    private static final Frame FIRST_PERSON_FRAME = firstPersonFrame();
    private static final Frame THIRD_PERSON_FRAME = thirdPersonFrame();

    private BedrockHeldItemPoseSolver() {
    }

    enum Perspective {
        FIRST_PERSON,
        THIRD_PERSON
    }

    record Display(Vec3 translation, Vec3 rotation, Vec3 scale) {
        static Display identity() {
            return new Display(Vec3.ZERO, Vec3.ZERO, Vec3.ONE);
        }
    }

    record Pose(Vec3 position, Vec3 rotation, Vec3 scale) {
    }

    static Pose solve(Perspective perspective, Display display, double[] bonePivot) {
        Frame frame = perspective == Perspective.FIRST_PERSON
                ? FIRST_PERSON_FRAME
                : THIRD_PERSON_FRAME;

        // Bedrock geometry coordinates mirror Java X. The geometry compiler has already
        // centred Java's 8/8/8 model-space origin at 0/8/0.
        Vec3 pivot = toRendered(Vec3.from(bonePivot));
        Vec3 pivotFromJavaOrigin = pivot.subtract(JAVA_BLOCK_CENTER);
        Vec3 scaledPivotOffset = pivotFromJavaOrigin.multiply(display.scale());

        // Java applies XYZ display rotations about the model centre. Compose that
        // orientation with the selected camera/arm frame before solving bone Euler angles.
        Matrix3 modelRotation = rotationX(display.rotation().x())
                .multiply(rotationY(display.rotation().y()))
                .multiply(rotationZ(display.rotation().z()));
        Matrix3 boneRotation = frame.javaToBedrock().multiply(modelRotation);

        // The animation position is the hand anchor plus Java's translated model origin,
        // corrected for the bone pivot so scaling/rotation continue around Java's centre.
        Vec3 renderedPosition = frame.handAnchor()
                .add(frame.javaToBedrock().apply(display.translation()))
                .add(boneRotation.apply(scaledPivotOffset).subtract(pivot));

        return new Pose(
                toFile(renderedPosition),
                boneEuler(boneRotation),
                display.scale()
        );
    }

    private static Frame firstPersonFrame() {
        // Java's camera looks down -Z; the Bedrock first-person attachable preview looks +Z.
        Matrix3 cameraFacing = rotationY(180);
        Matrix3 armOrientation = bedrockBoneRotation(FIRST_PERSON_ARM_ROTATION);
        Matrix3 armOrientationInverse = armOrientation.transpose();

        Vec3 armPivot = toRendered(RIGHT_ARM_PIVOT);
        Vec3 itemPivot = toRendered(RIGHT_ITEM_PIVOT);

        Vec3 handInCamera = cameraFacing.apply(JAVA_FIRST_PERSON_HAND.multiply(16))
                .add(toRendered(FIRST_PERSON_CAMERA_POSITION));

        // Express the Java camera hand point in the unposed right-arm coordinate frame.
        Vec3 handInArm = armOrientationInverse.apply(
                        handInCamera.subtract(armPivot.add(toRendered(FIRST_PERSON_ARM_POSITION))))
                .add(armPivot);

        // The Bedrock item-slot binding point is offset from the rightItem bone pivot.
        Vec3 itemMountOffset = itemPivot.add(toRendered(FIRST_PERSON_ITEM_POSITION))
                .subtract(ITEM_SLOT_BINDING_POINT);
        Vec3 handAnchor = handInArm.subtract(itemMountOffset);

        return new Frame(armOrientationInverse.multiply(cameraFacing), handAnchor);
    }

    private static Frame thirdPersonFrame() {
        // Java's held-item layer applies a fixed hand rotation after moving to the arm.
        // Convert that frame into Bedrock's mirrored player-model coordinate system.
        Matrix3 javaModelToBedrock = new Matrix3(new double[][]{
                {-1, 0, 0},
                {0, -1, 0},
                {0, 0, 1}
        });
        Matrix3 handOrientation = javaModelToBedrock
                .multiply(rotationX(-90).multiply(rotationY(180)));

        Vec3 armPivot = toRendered(RIGHT_ARM_PIVOT);
        Vec3 itemPivot = toRendered(RIGHT_ITEM_PIVOT);
        Vec3 itemMountOffset = itemPivot.subtract(ITEM_SLOT_BINDING_POINT);

        Vec3 handAnchor = armPivot.subtract(itemMountOffset)
                .add(handOrientation.apply(THIRD_PERSON_ITEM_OFFSET));
        return new Frame(handOrientation, handAnchor);
    }

    /**
     * Bedrock bone Euler angles are not the same as Java display Euler angles:
     * a file rotation (x,y,z) is rendered as Rz(z) * Ry(-y) * Rx(-x).
     */
    private static Matrix3 bedrockBoneRotation(Vec3 angles) {
        return rotationZ(angles.z())
                .multiply(rotationY(-angles.y()))
                .multiply(rotationX(-angles.x()));
    }

    private static Vec3 boneEuler(Matrix3 matrix) {
        double sinY = clamp(-matrix.value(2, 0), -1, 1);
        double x;
        double y;
        double z;

        if (Math.abs(sinY) < 0.9999995) {
            y = Math.asin(sinY);
            x = Math.atan2(matrix.value(2, 1), matrix.value(2, 2));
            z = Math.atan2(matrix.value(1, 0), matrix.value(0, 0));
        } else {
            y = Math.copySign(Math.PI / 2, sinY);
            x = Math.atan2(-matrix.value(1, 2), matrix.value(1, 1));
            z = 0;
        }

        return new Vec3(-Math.toDegrees(x), -Math.toDegrees(y), Math.toDegrees(z));
    }

    private static Matrix3 rotationX(double degrees) {
        double angle = Math.toRadians(degrees);
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new Matrix3(new double[][]{
                {1, 0, 0},
                {0, cosine, -sine},
                {0, sine, cosine}
        });
    }

    private static Matrix3 rotationY(double degrees) {
        double angle = Math.toRadians(degrees);
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new Matrix3(new double[][]{
                {cosine, 0, sine},
                {0, 1, 0},
                {-sine, 0, cosine}
        });
    }

    private static Matrix3 rotationZ(double degrees) {
        double angle = Math.toRadians(degrees);
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new Matrix3(new double[][]{
                {cosine, -sine, 0},
                {sine, cosine, 0},
                {0, 0, 1}
        });
    }

    private static Vec3 toRendered(Vec3 fileCoordinates) {
        return new Vec3(-fileCoordinates.x(), fileCoordinates.y(), fileCoordinates.z());
    }

    private static Vec3 toFile(Vec3 renderedCoordinates) {
        return new Vec3(-renderedCoordinates.x(), renderedCoordinates.y(), renderedCoordinates.z());
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private record Frame(Matrix3 javaToBedrock, Vec3 handAnchor) {
    }

    record Vec3(double x, double y, double z) {
        private static final Vec3 ZERO = new Vec3(0, 0, 0);
        private static final Vec3 ONE = new Vec3(1, 1, 1);

        static Vec3 from(double[] value) {
            if (value == null || value.length < 3) {
                throw new IllegalArgumentException("A three-axis vector is required");
            }
            return new Vec3(value[0], value[1], value[2]);
        }

        Vec3 add(Vec3 other) {
            return new Vec3(x + other.x, y + other.y, z + other.z);
        }

        Vec3 subtract(Vec3 other) {
            return new Vec3(x - other.x, y - other.y, z - other.z);
        }

        Vec3 multiply(double factor) {
            return new Vec3(x * factor, y * factor, z * factor);
        }

        Vec3 multiply(Vec3 other) {
            return new Vec3(x * other.x, y * other.y, z * other.z);
        }

        double[] toArray() {
            return new double[]{x, y, z};
        }
    }

    private record Matrix3(double[][] values) {
        Vec3 apply(Vec3 vector) {
            return new Vec3(
                    values[0][0] * vector.x() + values[0][1] * vector.y() + values[0][2] * vector.z(),
                    values[1][0] * vector.x() + values[1][1] * vector.y() + values[1][2] * vector.z(),
                    values[2][0] * vector.x() + values[2][1] * vector.y() + values[2][2] * vector.z()
            );
        }

        Matrix3 multiply(Matrix3 other) {
            double[][] product = new double[3][3];
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    for (int index = 0; index < 3; index++) {
                        product[row][column] += values[row][index] * other.values[index][column];
                    }
                }
            }
            return new Matrix3(product);
        }

        Matrix3 transpose() {
            double[][] transposed = new double[3][3];
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    transposed[row][column] = values[column][row];
                }
            }
            return new Matrix3(transposed);
        }

        double value(int row, int column) {
            return values[row][column];
        }
    }
}
