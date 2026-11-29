package io.kalo.platform.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.function.Function;

/**
 * Draws the inventory icon of a 3D item from its Java model.
 *
 * <p>Java shows a 3D item in the inventory by drawing its model through the
 * {@code display.gui} transform. Bedrock cannot do that for a pack item: it shows one flat
 * picture. Registering the model's raw texture sheet as that picture shows the player a
 * jumble of unfolded faces, so the picture has to be drawn here, once, at pack build time.</p>
 *
 * <p>The projection is the one the Java model format documents: the model is centred on the
 * middle of its 16-unit grid, then {@code scale}, {@code rotation} (degrees, X then Y then Z
 * about the centre) and {@code translation} (1/16 of a block) from {@code display.gui} are
 * applied, and the result is viewed straight down the Z axis from the south, one block
 * filling the icon. Faces are drawn with a depth buffer, nearest-neighbour sampled so the
 * pixel art stays crisp, and a pixel with no alpha is not drawn.</p>
 *
 * <p>Pure Java, no server and no Bukkit, so it runs in the compiler's tests.</p>
 */
final class BedrockItemIconRenderer {

    private BedrockItemIconRenderer() {
    }

    /** The side length of the produced icon in pixels. */
    static final int SIZE = 128;

    /**
     * The area drawn into, three icons wide. A model authored larger than the 16-unit grid
     * would be cut off at the icon's edge; drawing on a bigger canvas first shows how much
     * of it there is, so the icon can be fitted to it.
     */
    private static final int CANVAS = SIZE * 3;

    /** Faces in Java's naming with their outward normal in model space. */
    private static final String[] FACES = {"north", "south", "east", "west", "up", "down"};

    /**
     * @param javaModel      the resolved Java model, with {@code elements} and {@code display}
     * @param textureForFace gives the image for a face's {@code texture} reference
     *                       (for example {@code #0}), or {@code null} when it is unavailable
     * @return the icon as PNG bytes, or {@code null} when nothing could be drawn
     */
    static byte @Nullable [] render(@NotNull JsonObject javaModel,
                                    @NotNull Function<String, BufferedImage> textureForFace) {
        JsonArray elements = javaModel.getAsJsonArray("elements");
        if (elements == null || elements.isEmpty()) {
            return null;
        }

        double[] translation = {0, 0, 0};
        double[] rotation = {0, 0, 0};
        double[] scale = {1, 1, 1};
        if (javaModel.get("display") instanceof JsonObject display
                && display.get("gui") instanceof JsonObject gui) {
            read(gui.get("translation"), translation);
            read(gui.get("rotation"), rotation);
            read(gui.get("scale"), scale);
        }
        double[][] matrix = rotationMatrix(rotation);

        BufferedImage image = new BufferedImage(CANVAS, CANVAS, BufferedImage.TYPE_INT_ARGB);
        double[] depth = new double[CANVAS * CANVAS];
        java.util.Arrays.fill(depth, -Double.MAX_VALUE);
        boolean drawn = false;

        for (JsonElement entry : elements) {
            if (!(entry instanceof JsonObject element)) {
                continue;
            }
            double[] from = vector(element.get("from"));
            double[] to = vector(element.get("to"));
            JsonObject faces = element.getAsJsonObject("faces");
            if (from == null || to == null || faces == null) {
                continue;
            }
            for (String name : FACES) {
                if (!(faces.get(name) instanceof JsonObject face)) {
                    continue;
                }
                BufferedImage texture = face.get("texture") == null ? null
                        : textureForFace.apply(face.get("texture").getAsString());
                if (texture == null) {
                    continue;
                }
                double[] uv = uvOf(face, name, from, to);
                int rotate = face.has("rotation") ? face.get("rotation").getAsInt() : 0;
                drawn |= drawFace(image, depth, texture, name, from, to, uv, rotate,
                        element.getAsJsonObject("rotation"), matrix, scale, translation);
            }
        }
        if (!drawn) {
            return null;
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            return ImageIO.write(fit(image), "PNG", out) ? out.toByteArray() : null;
        } catch (IOException e) {
            return null;
        }
    }

    // -- one face --------------------------------------------------------------------------

    private static boolean drawFace(BufferedImage image, double[] depth, BufferedImage texture,
                                    String face, double[] from, double[] to, double[] uv,
                                    int uvRotation, @Nullable JsonObject elementRotation,
                                    double[][] matrix, double[] scale, double[] translation) {
        // Corners in the order: top-left, top-right, bottom-right, bottom-left, as seen
        // looking at the face from outside, which is the order Java's UVs are laid out in.
        double[][] corner = corners(face, from, to);
        double[][] world = new double[4][];
        for (int i = 0; i < 4; i++) {
            double[] p = corner[i].clone();
            if (elementRotation != null) {
                p = rotateElement(p, elementRotation);
            }
            // Centre on the middle of the 16 grid, in block units.
            double[] c = {p[0] / 16 - 0.5, p[1] / 16 - 0.5, p[2] / 16 - 0.5};
            c[0] *= scale[0];
            c[1] *= scale[1];
            c[2] *= scale[2];
            c = multiply(matrix, c);
            c[0] += translation[0] / 16;
            c[1] += translation[1] / 16;
            world[i] = c;
        }

        // Skip a face that points away from the viewer, who looks down -Z from +Z.
        double[] e1 = subtract(world[1], world[0]);
        double[] e2 = subtract(world[3], world[0]);
        double normalZ = e1[0] * e2[1] - e1[1] * e2[0];
        if (normalZ >= 0) {
            return false;
        }

        // Texture coordinates for the corners, turned by the face's own rotation.
        double[][] corner_uv = {
                {uv[0], uv[1]}, {uv[2], uv[1]}, {uv[2], uv[3]}, {uv[0], uv[3]}};
        int shift = Math.floorMod(uvRotation / 90, 4);

        int w = texture.getWidth();
        int h = frameHeight(texture);
        boolean any = false;

        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double[][] screen = new double[4][2];
        for (int i = 0; i < 4; i++) {
            screen[i][0] = CANVAS / 2.0 + world[i][0] * SIZE;
            screen[i][1] = CANVAS / 2.0 - world[i][1] * SIZE;
            minX = Math.min(minX, screen[i][0]);
            maxX = Math.max(maxX, screen[i][0]);
            minY = Math.min(minY, screen[i][1]);
            maxY = Math.max(maxY, screen[i][1]);
        }
        int x0 = Math.max(0, (int) Math.floor(minX));
        int x1 = Math.min(CANVAS - 1, (int) Math.ceil(maxX));
        int y0 = Math.max(0, (int) Math.floor(minY));
        int y1 = Math.min(CANVAS - 1, (int) Math.ceil(maxY));

        // The face is a parallelogram, so a pixel maps back to (s, t) in 0..1 by solving
        // pixel = origin + s * edgeS + t * edgeT.
        double ox = screen[0][0], oy = screen[0][1];
        double sx = screen[1][0] - ox, sy = screen[1][1] - oy;
        double tx = screen[3][0] - ox, ty = screen[3][1] - oy;
        double det = sx * ty - sy * tx;
        if (Math.abs(det) < 1e-9) {
            return false;
        }
        double z0 = world[0][2];
        double zs = world[1][2] - world[0][2];
        double zt = world[3][2] - world[0][2];

        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double px = x + 0.5 - ox;
                double py = y + 0.5 - oy;
                double s = (px * ty - py * tx) / det;
                double t = (sx * py - sy * px) / det;
                if (s < 0 || s >= 1 || t < 0 || t >= 1) {
                    continue;
                }
                double z = z0 + s * zs + t * zt;
                int at = y * CANVAS + x;
                if (z <= depth[at]) {
                    continue;
                }
                double[] q = rotateUv(s, t, shift);
                double u = lerp(corner_uv[0][0], corner_uv[1][0], q[0]);
                double v = lerp(corner_uv[0][1], corner_uv[3][1], q[1]);
                int tx2 = clamp((int) Math.floor(u / 16 * w), w);
                int ty2 = clamp((int) Math.floor(v / 16 * h), h);
                int argb = texture.getRGB(tx2, ty2);
                if ((argb >>> 24) == 0) {
                    continue;
                }
                depth[at] = z;
                image.setRGB(x, y, argb);
                any = true;
            }
        }
        return any;
    }

    /**
     * The middle of the canvas as an icon. A model that fits is cut out unchanged, so the
     * author's own framing is kept; one that overflows is shrunk to fit with a small margin
     * instead of being cropped.
     */
    private static BufferedImage fit(BufferedImage canvas) {
        int minX = CANVAS, minY = CANVAS, maxX = -1, maxY = -1;
        for (int y = 0; y < CANVAS; y++) {
            for (int x = 0; x < CANVAS; x++) {
                if ((canvas.getRGB(x, y) >>> 24) != 0) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        int low = (CANVAS - SIZE) / 2;
        int high = low + SIZE - 1;
        BufferedImage icon = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        if (minX >= low && minY >= low && maxX <= high && maxY <= high) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    icon.setRGB(x, y, canvas.getRGB(low + x, low + y));
                }
            }
            return icon;
        }
        int margin = 4;
        int width = maxX - minX + 1, height = maxY - minY + 1;
        double factor = (SIZE - 2.0 * margin) / Math.max(width, height);
        int offsetX = (int) Math.round((SIZE - width * factor) / 2);
        int offsetY = (int) Math.round((SIZE - height * factor) / 2);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int sx = (int) Math.floor((x - offsetX) / factor) + minX;
                int sy = (int) Math.floor((y - offsetY) / factor) + minY;
                if (sx >= minX && sx <= maxX && sy >= minY && sy <= maxY) {
                    icon.setRGB(x, y, canvas.getRGB(sx, sy));
                }
            }
        }
        return icon;
    }

    // -- geometry --------------------------------------------------------------------------

    private static double[][] corners(String face, double[] f, double[] t) {
        double x0 = f[0], y0 = f[1], z0 = f[2], x1 = t[0], y1 = t[1], z1 = t[2];
        return switch (face) {
            case "south" -> new double[][]{{x0, y1, z1}, {x1, y1, z1}, {x1, y0, z1}, {x0, y0, z1}};
            case "north" -> new double[][]{{x1, y1, z0}, {x0, y1, z0}, {x0, y0, z0}, {x1, y0, z0}};
            case "east" -> new double[][]{{x1, y1, z1}, {x1, y1, z0}, {x1, y0, z0}, {x1, y0, z1}};
            case "west" -> new double[][]{{x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}, {x0, y0, z0}};
            case "up" -> new double[][]{{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
            default -> new double[][]{{x0, y0, z1}, {x1, y0, z1}, {x1, y0, z0}, {x0, y0, z0}};
        };
    }

    /** A face's UV box, or the one Java derives from the element when the face gives none. */
    private static double[] uvOf(JsonObject face, String name, double[] f, double[] t) {
        if (face.get("uv") instanceof JsonArray array && array.size() == 4) {
            return new double[]{array.get(0).getAsDouble(), array.get(1).getAsDouble(),
                    array.get(2).getAsDouble(), array.get(3).getAsDouble()};
        }
        return switch (name) {
            case "north" -> new double[]{16 - t[0], 16 - t[1], 16 - f[0], 16 - f[1]};
            case "south" -> new double[]{f[0], 16 - t[1], t[0], 16 - f[1]};
            case "east" -> new double[]{16 - t[2], 16 - t[1], 16 - f[2], 16 - f[1]};
            case "west" -> new double[]{f[2], 16 - t[1], t[2], 16 - f[1]};
            case "up" -> new double[]{f[0], f[2], t[0], t[2]};
            default -> new double[]{f[0], 16 - t[2], t[0], 16 - f[2]};
        };
    }

    private static double[] rotateElement(double[] p, JsonObject rotation) {
        double[] origin = vector(rotation.get("origin"));
        if (origin == null || !rotation.has("axis") || !rotation.has("angle")) {
            return p;
        }
        double angle = Math.toRadians(rotation.get("angle").getAsDouble());
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double x = p[0] - origin[0], y = p[1] - origin[1], z = p[2] - origin[2];
        double[] r = switch (rotation.get("axis").getAsString()) {
            case "x" -> new double[]{x, y * cos - z * sin, y * sin + z * cos};
            case "y" -> new double[]{x * cos + z * sin, y, -x * sin + z * cos};
            default -> new double[]{x * cos - y * sin, x * sin + y * cos, z};
        };
        return new double[]{r[0] + origin[0], r[1] + origin[1], r[2] + origin[2]};
    }

    /**
     * Right-handed rotation in degrees. Z is applied to the model first, then Y, then X, so
     * the X tilt is a tilt of the view and does not swing round with the turn about Y.
     */
    private static double[][] rotationMatrix(double[] degrees) {
        double a = Math.toRadians(degrees[0]), b = Math.toRadians(degrees[1]),
                c = Math.toRadians(degrees[2]);
        double[][] rx = {{1, 0, 0}, {0, Math.cos(a), -Math.sin(a)}, {0, Math.sin(a), Math.cos(a)}};
        double[][] ry = {{Math.cos(b), 0, Math.sin(b)}, {0, 1, 0}, {-Math.sin(b), 0, Math.cos(b)}};
        double[][] rz = {{Math.cos(c), -Math.sin(c), 0}, {Math.sin(c), Math.cos(c), 0}, {0, 0, 1}};
        return product(rx, product(ry, rz));
    }

    private static double[][] product(double[][] a, double[][] b) {
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    r[i][j] += a[i][k] * b[k][j];
                }
            }
        }
        return r;
    }

    private static double[] multiply(double[][] m, double[] v) {
        return new double[]{
                m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
                m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
                m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2]};
    }

    private static double[] subtract(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    // -- small helpers ---------------------------------------------------------------------

    private static double[] rotateUv(double s, double t, int quarterTurns) {
        return switch (quarterTurns) {
            case 1 -> new double[]{t, 1 - s};
            case 2 -> new double[]{1 - s, 1 - t};
            case 3 -> new double[]{1 - t, s};
            default -> new double[]{s, t};
        };
    }

    /** An animated Java texture stacks square frames; the icon uses the first. */
    private static int frameHeight(BufferedImage texture) {
        int w = texture.getWidth(), h = texture.getHeight();
        return h > w && h % w == 0 ? w : h;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static int clamp(int value, int size) {
        return Math.max(0, Math.min(size - 1, value));
    }

    private static double @Nullable [] vector(@Nullable JsonElement element) {
        if (!(element instanceof JsonArray array) || array.size() < 3) {
            return null;
        }
        return new double[]{array.get(0).getAsDouble(), array.get(1).getAsDouble(),
                array.get(2).getAsDouble()};
    }

    private static void read(@Nullable JsonElement element, double[] target) {
        double[] value = vector(element);
        if (value != null) {
            System.arraycopy(value, 0, target, 0, 3);
        }
    }
}
