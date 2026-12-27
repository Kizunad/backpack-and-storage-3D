package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ModelAssetGeometryTest {
    private static final Identifier TEXTURE = Identifier.parse("test:geometry");
    private static final int FACE_COUNT = 6;
    private static final int VERTICES_PER_FACE = 4;
    private static final float EPSILON = 0.00001f;
    private static final float PIXEL_SCALE = 1 / 16f;
    private static final float ROTATION_RADIANS = 0.7f;
    private static final float DEPTH_SCALE = 0.3f;
    private static final float GUI_SCALE = 2;
    private static final int UP_FACE = 4;
    private static final int DOWN_FACE = 5;

    @Test
    void copiedAndGuiScaledPosesPreserveNormalNormalization() {
        var source = new PoseStack();
        source.mulPose(new Matrix4f().scaling(PIXEL_SCALE, -PIXEL_SCALE, DEPTH_SCALE));
        var normal = new Vector3f(1, 1, 1).normalize();
        var expected = source.last().transformNormal(normal, new Vector3f());
        for (var copy : List.of(ModelAsset.copy(source), ModelAsset.scaled(source, GUI_SCALE))) {
            var actual = copy.last().transformNormal(normal, new Vector3f());
            assertEquals(1, actual.length(), EPSILON);
            assertTrue(expected.equals(actual, EPSILON));
        }
    }

    @Test
    void reflectedPoseKeepsFaceWindingAndTransformedNormalAligned() {
        for (int rotation = 0; rotation < VERTICES_PER_FACE; rotation++) {
            var asset = new ModelAsset(cubeModel(rotation));
            var baseline = vertices(asset, new Matrix4f());
            for (var transform : List.of(new Matrix4f(), new Matrix4f().scaling(1, -1, -1),
                    new Matrix4f().scaling(PIXEL_SCALE, -PIXEL_SCALE, PIXEL_SCALE),
                    new Matrix4f().rotateY(ROTATION_RADIANS).scale(1, -1, DEPTH_SCALE))) {
                var actual = vertices(asset, transform);
                assertEquals(FACE_COUNT * VERTICES_PER_FACE, actual.positions.size());
                verifyFaces(actual);
                verifyUvs(baseline, actual, new Matrix4f(transform).invert());
            }
        }
    }

    @Test
    void topAndBottomFacesLayTheTextureLikeVanillaAndBlockbench() {
        // 原版 FaceInfo：顶面贴图左上角在 (小 x, 小 z)、横向沿 +x、纵向沿 +z；底面左上角在 (小 x, 大 z)、纵向沿 −z。
        var flat = vertices(new ModelAsset(cubeModel(0)), new Matrix4f());
        var low = corner(flat, UP_FACE, 0, 0);
        assertTrue(low.equals(lowest(flat, UP_FACE, false, false), EPSILON), "顶面贴图左上角应在小 x、小 z");
        assertTrue(corner(flat, UP_FACE, 1, 0).equals(lowest(flat, UP_FACE, true, false), EPSILON), "顶面横向沿 +x");
        assertTrue(corner(flat, DOWN_FACE, 0, 0).equals(lowest(flat, DOWN_FACE, false, true), EPSILON),
                "底面贴图左上角应在小 x、大 z");
        assertTrue(corner(flat, DOWN_FACE, 1, 0).equals(lowest(flat, DOWN_FACE, true, true), EPSILON), "底面横向沿 +x");
        // rotation 1 是顺时针一刻（从上往下看，北在上）：左上角那一格移到右上，即 (大 x, 小 z)。
        var turned = vertices(new ModelAsset(cubeModel(1)), new Matrix4f());
        assertTrue(corner(turned, UP_FACE, 0, 0).equals(lowest(turned, UP_FACE, true, false), EPSILON),
                "rotation 应顺时针转贴图");
    }

    /** 面上取到贴图坐标 (u, v) 的那个角点。 */
    private static Vector3f corner(RecordingConsumer vertices, int face, float u, float v) {
        for (int index = face * VERTICES_PER_FACE; index < (face + 1) * VERTICES_PER_FACE; index++) {
            if (vertices.uvs.get(index).equals(new Vector2f(u, v), EPSILON)) {
                return vertices.positions.get(index);
            }
        }
        throw new AssertionError("面上没有贴图角 " + u + "," + v);
    }

    /** 面上 x、z 取极值的角点：highX、highZ 为真取大的一侧。 */
    private static Vector3f lowest(RecordingConsumer vertices, int face, boolean highX, boolean highZ) {
        Vector3f best = null;
        for (int index = face * VERTICES_PER_FACE; index < (face + 1) * VERTICES_PER_FACE; index++) {
            var point = vertices.positions.get(index);
            float score = (highX ? point.x : -point.x) + (highZ ? point.z : -point.z);
            if (best == null || score > (highX ? best.x : -best.x) + (highZ ? best.z : -best.z) + EPSILON) {
                best = point;
            }
        }
        return best;
    }

    @Test
    void bakedGeometryFollowsThePoseAndIsTheSameWhenThePoseReturns() throws Exception {
        // 有开合动画的模型按姿态各烘焙一份：开盖、半开和关着的几何互不相同，换回关着时和第一次逐点相同。
        Path root = Path.of(System.getProperty("bs3d.projectRoot"), "client/src/test/resources/fixtures");
        var asset = new ModelAsset(BbModel.read(root, new ModelConfig.Entry(
                Identifier.fromNamespaceAndPath("example", "pouch"), root.resolve("LidPouch.bbmodel"), null, null,
                java.util.Map.of())));
        var closed = positions(asset, 0);
        var open = positions(asset, 1);
        var half = positions(asset, 0.5f);
        var closedAgain = positions(asset, 0);
        var openAgain = positions(asset, 1);
        assertFalse(closed.isEmpty());
        assertEquals(closed, closedAgain);
        assertEquals(open, openAgain);
        assertFalse(closed.equals(open));
        assertFalse(open.equals(half));
        assertFalse(closed.equals(half));
    }

    private static List<Vector3f> positions(ModelAsset asset, float lid) {
        var collector = new GeometryCollector();
        asset.render(new PoseStack(), collector, lid, null);
        var vertices = new RecordingConsumer();
        collector.geometry().render(collector.pose(), vertices);
        return vertices.positions;
    }

    private static RecordingConsumer vertices(ModelAsset asset, Matrix4f transform) {
        var collector = new GeometryCollector();
        var matrices = new PoseStack();
        matrices.mulPose(transform);
        asset.render(matrices, collector, 0, null);
        var vertices = new RecordingConsumer();
        collector.geometry().render(collector.pose(), vertices);
        return vertices;
    }

    private static void verifyFaces(RecordingConsumer vertices) {
        var center = center(vertices.positions);
        for (int face = 0; face < FACE_COUNT; face++) {
            int start = face * VERTICES_PER_FACE;
            Vector3f first = vertices.positions.get(start);
            Vector3f second = vertices.positions.get(start + 1);
            Vector3f third = vertices.positions.get(start + 2);
            Vector3f winding = new Vector3f(second).sub(first).cross(new Vector3f(third).sub(first)).normalize();
            for (int vertex = start; vertex < start + VERTICES_PER_FACE; vertex++) {
                Vector3f normal = vertices.normals.get(vertex);
                assertEquals(1, normal.length(), EPSILON, "提交法线必须归一化");
                assertEquals(1, winding.dot(normal), EPSILON, "六个面的绕序必须与提交法线同向");
                assertTrue(new Vector3f(first).sub(center).dot(normal) > 0, "提交法线必须朝模型外侧");
            }
        }
    }

    private static Vector3f center(List<Vector3f> positions) {
        var sum = new Vector3f();
        for (var position : positions) {
            sum.add(position);
        }
        return sum.div(positions.size());
    }

    private static void verifyUvs(RecordingConsumer baseline, RecordingConsumer actual, Matrix4f inverse) {
        for (int index = 0; index < actual.positions.size(); index++) {
            var original = inverse.transformPosition(actual.positions.get(index), new Vector3f());
            int faceStart = index / VERTICES_PER_FACE * VERTICES_PER_FACE;
            int matched = -1;
            for (int vertex = faceStart; vertex < faceStart + VERTICES_PER_FACE; vertex++) {
                if (original.equals(baseline.positions.get(vertex), EPSILON)) {
                    matched = vertex;
                    break;
                }
            }
            assertTrue(matched >= 0, "反射不能改变面顶点");
            assertEquals(baseline.uvs.get(matched), actual.uvs.get(index), "绕序变化不能翻转贴图");
        }
    }

    @Test
    void glowingCubesRaiseOnlyTheirOwnBlockLight() {
        int dim = LightCoordsUtil.pack(2, 7);
        assertEquals(java.util.Set.of(dim), java.util.Set.copyOf(lights(cubeModel(0), dim)));
        assertEquals(java.util.Set.of(LightCoordsUtil.block(LightCoordsUtil.pack(12, 0))),
                lights(glowing(12), dim).stream().map(LightCoordsUtil::block)
                        .collect(java.util.stream.Collectors.toSet()));
        // 四周比它亮时不会被压暗。
        assertEquals(java.util.Set.of(LightCoordsUtil.FULL_BRIGHT),
                java.util.Set.copyOf(lights(glowing(12), LightCoordsUtil.FULL_BRIGHT)));
    }

    private static BbModel glowing(int emission) {
        var plain = cubeModel(0).cubes().getFirst();
        return new BbModel(
                List.of(new BbModel.Cube(plain.from(), plain.to(), plain.origin(), plain.rotation(), plain.bones(),
                        plain.faces(), emission)),
                java.util.Map.of(), null, null);
    }

    private static List<Integer> lights(BbModel model, int light) {
        var collector = new GeometryCollector();
        new ModelAsset(model).render(new PoseStack(), collector, 0, null, light, OverlayTexture.NO_OVERLAY);
        var vertices = new RecordingConsumer();
        collector.geometry().render(collector.pose(), vertices);
        return vertices.lights;
    }

    private static BbModel cubeModel(int rotation) {
        var face = new BbModel.Face(TEXTURE, 0, 0, 1, 1, rotation);
        var bone = new BbModel.Bone("cube", "cube", new Vector3f(), new Vector3f());
        return new BbModel(
                List.of(new BbModel.Cube(
                        new Vector3f(0, 0, 0),
                        new Vector3f(1, 1, 1),
                        new Vector3f(),
                        new Vector3f(),
                        List.of(bone),
                        List.of(face, face, face, face, face, face))),
                java.util.Map.of(),
                null,
                null);
    }

    private static final class GeometryCollector extends SubmitNodeStorage {
        private PoseStack.Pose pose;
        private SubmitNodeCollector.CustomGeometryRenderer geometry;

        @Override
        public void submitCustomGeometry(
                PoseStack matrices, RenderType type, SubmitNodeCollector.CustomGeometryRenderer geometry) {
            pose = matrices.last().copy();
            this.geometry = geometry;
        }

        PoseStack.Pose pose() {
            return pose;
        }

        SubmitNodeCollector.CustomGeometryRenderer geometry() {
            return geometry;
        }
    }

    private static final class RecordingConsumer implements VertexConsumer {
        private final List<Vector3f> positions = new ArrayList<>();
        private final List<Vector3f> normals = new ArrayList<>();
        private final List<Vector2f> uvs = new ArrayList<>();
        private final List<Integer> lights = new ArrayList<>();

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            positions.add(new Vector3f(x, y, z));
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            uvs.add(new Vector2f(u, v));
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            lights.add(u | v << 16);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            normals.add(new Vector3f(x, y, z));
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            return this;
        }

    }
}
