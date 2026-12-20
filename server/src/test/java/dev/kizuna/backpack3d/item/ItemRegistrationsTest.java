package dev.kizuna.backpack3d.item;

import dev.kizuna.backpack3d.TestRegistries;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ContainerItem;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ItemEntry;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ItemRegistry;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.PlainItem;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.SlingSide;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.TorsoFit;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.WaistFit;
import com.google.protobuf.UnknownFieldSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ItemRegistrationsTest {
    @TempDir Path directory;
    private static final Identifier WEIGHT = Identifier.fromNamespaceAndPath("bs3d_weights", "weight");
    // 新版本可能增加的贴合方式；旧版本读到时只能拒绝，不能猜成挂包或整圈。
    private static final int UNKNOWN_WAIST_FIT = 7;

    @BeforeAll
    static void bootstrap() {
        // 与附属一样在注册表冻结前登记，使用真实物品注册表验证两种条目。
        TestRegistries.bootstrap();
    }

    @Test
    void wearableCatalogRegistersRealNonContainerAndRejectsInvalidBindingsBeforeRegistration() {
        var items = ItemRegistrations.registerText("test:wearable", """
                version: 1
                items { id: "test_registry:wearable" wearable {
                  title: "饰物" model: "test_registry:wearable"
                  slots { layer: "neck" bone: "chest" offset { x: 0.125 } }
                } }
                """);
        TestRegistries.bindComponents();
        var stack = WearableItems.create(Identifier.parse("test_registry:wearable"));
        assertEquals(1, items.size());
        assertEquals(1, stack.getMaxStackSize());
        assertNull(ContainerItems.definition(stack));
        assertEquals("chest", WearableItems.definition(stack).slots().getFirst().getBone());
        String validId = "test_registry:must_not_register";
        String prefix = "version: 1 items { id: '" + validId + "' plain {} } ";
        for (String slots : List.of("", "slots { layer: 'head' }",
                "slots { layer: 'head' bone: 'head' offset { x: nan } }",
                "slots { layer: 'head' bone: 'head' } slots { layer: 'head' bone: 'head' }")) {
            String invalid = prefix + "items { id: 'test_registry:invalid' wearable { title: '坏饰物' "
                    + "model: 'test_registry:invalid' " + slots + "} }";
            assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("invalid", invalid));
            assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse(validId)));
        }
    }

    @Test
    void textRegistryRegistersPlainAndContainerItems() {
        var items = ItemRegistrations.registerText("test:text", """
                version: 1
                items {
                  id: "test_botany:end_seed"
                  description_translation_key: "item.test_botany.end_seed.description"
                  creative_tab: "minecraft:natural"
                  optional_fields { id: "bs3d_weights:weight" json: '{"grams": 3}' }
                  plain { max_count: 16 }
                }
                items {
                  id: "test_botany:seed_pouch"
                  container {
                    title: "种子袋"
                    model: "test_botany:seed_pouch"
                    inside { width: 1 height: 1 depth: 2 }
                    outside { width: 1 height: 2 depth: 2 }
                    mounts: WAIST_RIGHT_FRONT
                    mounts: WAIST_LEFT_FRONT
                  }
                }
                """);
        assertEquals(2, items.size());
        TestRegistries.bindComponents();

        var seed = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("test_botany", "end_seed")));
        assertEquals(16, seed.getMaxStackSize());
        assertNull(ContainerItems.definition(seed));
        var metadata = ItemMetadata.of(seed);
        assertEquals("item.test_botany.end_seed.description", metadata.descriptionTranslationKey());
        assertEquals(3, metadata.optional(WEIGHT).orElseThrow().get("grams").getAsInt());

        var pouch = ContainerItems.create(Identifier.fromNamespaceAndPath("test_botany", "seed_pouch"));
        var definition = ContainerItems.definition(pouch);
        assertEquals(Volumes.size(1, 1, 2), definition.inside());
        assertEquals(List.of(Mount.WAIST_RIGHT_FRONT, Mount.WAIST_LEFT_FRONT), definition.mounts());
        assertEquals("test_botany:seed_pouch", definition.model());
    }

    @Test
    void waistFitDefaultsToHangingAndAcceptsRingOnWaistMount() {
        // 省略 waist_fit 的旧清单仍是挂包；腰挂容器可以声明整圈腰带。
        ItemRegistrations.registerText("test:waist_fit", """
                version: 1
                items { id: "test_fit:pouch" container {
                  title: "挂包" model: "test_fit:pouch"
                  inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                  mounts: WAIST_RIGHT_FRONT
                } }
                items { id: "test_fit:belt" container {
                  title: "腰带" model: "test_fit:belt"
                  inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                  mounts: WAIST_RIGHT_FRONT
                  waist_fit: WAIST_FIT_RING
                } }
                """);
        TestRegistries.bindComponents();
        var pouch = ContainerItems.definition(ContainerItems.create(Identifier.parse("test_fit:pouch")));
        var belt = ContainerItems.definition(ContainerItems.create(Identifier.parse("test_fit:belt")));
        assertEquals(WaistFit.WAIST_FIT_HANGING, pouch.waistFit());
        assertFalse(pouch.waistRing());
        assertTrue(belt.waist());
        assertTrue(belt.waistRing());
    }

    @Test
    void waistRingOutsideWaistMountsOrUnknownFitRegistersNothing() {
        // 整圈腰带只能声明在腰挂容器上；读不懂的贴合方式也拒绝。非法时什么都不注册。
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("test:torso_ring", """
                version: 1
                items { id: "test_fit:torso_ring" container {
                  title: "背带" model: "test_fit:torso_ring"
                  inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                  mounts: TORSO_BACK
                  waist_fit: WAIST_FIT_RING
                } }
                """));
        var unknownFit = ContainerItem.newBuilder()
                .setTitle("袋")
                .setModel("test_fit:unknown")
                .setInside(Volumes.UNIT)
                .setOutside(Volumes.UNIT)
                .addMounts(Mount.WAIST_RIGHT_FRONT)
                .setWaistFitValue(UNKNOWN_WAIST_FIT);
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:unknown_fit",
                registry(ItemEntry.newBuilder().setId("test_fit:unknown").setContainer(unknownFit).build())));
        // Java 注册入口直接构造类型时走同一条约束。
        assertThrows(IllegalArgumentException.class, () -> new ContainerItems.Definition(
                Identifier.parse("test_fit:java_ring"), "背带", "test_fit:java_ring", Volumes.UNIT, Volumes.UNIT,
                List.of(Mount.TORSO_BACK), WaistFit.WAIST_FIT_RING));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse("test_fit:torso_ring")));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse("test_fit:unknown")));
    }

    @Test
    void slingFitOnlyOnChestMountAndDefaultsToFlat() {
        // 省略 torso_fit 的躯干件仍贴背；斜挎只能声明胸前一个挂点，其余组合什么都不注册。
        ItemRegistrations.registerText("test:sling", """
                version: 1
                items { id: "test_sling:satchel" container {
                  title: "挎包" model: "test_sling:satchel"
                  inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                  mounts: TORSO_FRONT
                  torso_fit: TORSO_FIT_SLING
                } }
                items { id: "test_sling:pack" container {
                  title: "背囊" model: "test_sling:pack"
                  inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                  mounts: TORSO_BACK
                } }
                """);
        TestRegistries.bindComponents();
        var satchel = ContainerItems.definition(ContainerItems.create(Identifier.parse("test_sling:satchel")));
        var pack = ContainerItems.definition(ContainerItems.create(Identifier.parse("test_sling:pack")));
        assertTrue(satchel.sling());
        assertFalse(satchel.waist());
        assertFalse(pack.sling());
        assertEquals(TorsoFit.TORSO_FIT_FLAT, pack.torsoFit());
        for (String mounts : List.of("mounts: TORSO_BACK", "mounts: TORSO_FRONT mounts: TORSO_BACK",
                "mounts: WAIST_RIGHT_FRONT", "")) {
            String id = "test_sling:bad" + Math.abs(mounts.hashCode());
            assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("test:bad_sling", """
                    version: 1
                    items { id: "%s" container {
                      title: "挎包" model: "%s"
                      inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                      %s
                      torso_fit: TORSO_FIT_SLING
                    } }
                    """.formatted(id, id, mounts)), mounts);
            assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse(id)), mounts);
        }
        assertThrows(IllegalArgumentException.class, () -> new ContainerItems.Definition(
                Identifier.parse("test_sling:java"), "挎包", "test_sling:java", Volumes.UNIT, Volumes.UNIT,
                List.of(Mount.TORSO_BACK), WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING));
    }

    @Test
    void slingSideOnlyGoesWithASlingAndDefaultsToNone() {
        String text = """
                version: 1
                items { id: "test_side:%s" container {
                  title: "挎包" model: "test_side:bag"
                  inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                  mounts: TORSO_FRONT
                  %s
                } }
                """;
        ItemRegistrations.registerText("test:side", text.formatted("right", "torso_fit: TORSO_FIT_SLING sling_side: SLING_SIDE_RIGHT"));
        ItemRegistrations.registerText("test:none", text.formatted("none", "torso_fit: TORSO_FIT_SLING"));
        TestRegistries.bindComponents();
        assertEquals(SlingSide.SLING_SIDE_RIGHT, ContainerItems.definition(
                ContainerItems.create(Identifier.parse("test_side:right"))).slingSide());
        assertEquals(SlingSide.SLING_SIDE_NONE, ContainerItems.definition(
                ContainerItems.create(Identifier.parse("test_side:none"))).slingSide());
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("test:flat",
                text.formatted("flat", "sling_side: SLING_SIDE_LEFT")));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse("test_side:flat")));
        assertThrows(IllegalArgumentException.class, () -> new ContainerItems.Definition(
                Identifier.parse("test_side:java"), "胸挂", "test_side:java", Volumes.UNIT, Volumes.UNIT,
                List.of(Mount.TORSO_FRONT), WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_LEFT));
    }

    @Test
    void binaryRegistryUsesDefaultStackSize() {
        var registry = ItemRegistry.newBuilder()
                .setVersion(ItemRegistrations.FORMAT_VERSION)
                .addItems(ItemEntry.newBuilder()
                        .setId("test_binary:end_soil")
                        .setPlain(PlainItem.getDefaultInstance()))
                .build();
        ItemRegistrations.registerBinary("test:binary", registry.toByteArray());
        TestRegistries.bindComponents();
        var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("test_binary", "end_soil")));
        assertEquals(ItemRegistrations.MAX_STACK_COUNT, stack.getMaxStackSize());
        assertEquals("", ItemMetadata.of(stack).descriptionTranslationKey());
    }

    @Test
    void invalidEntryRegistersNothing() {
        // 第二个条目非法时，第一个合法条目也不能进入注册表。
        var registry = ItemRegistry.newBuilder()
                .setVersion(ItemRegistrations.FORMAT_VERSION)
                .addItems(plain("test_atomic:valid"))
                .addItems(ItemEntry.newBuilder()
                        .setId("test_atomic:broken")
                        .setContainer(ContainerItem.newBuilder()
                                .setTitle("坏容器")
                                .setModel("test_atomic:broken")
                                .setInside(Volumes.size(0, 1, 1))
                                .setOutside(Volumes.UNIT)))
                .build();
        var error = assertThrows(IllegalArgumentException.class,
                () -> ItemRegistrations.register("test:atomic", registry));
        assertTrue(error.getMessage().contains("items[1]"));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.fromNamespaceAndPath("test_atomic", "valid")));
    }

    @Test
    void rejectsVersionDuplicatesAndExistingIds() {
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:version",
                ItemRegistry.newBuilder().addItems(plain("test_version:item")).build()));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:duplicate",
                registry(plain("test_duplicate:item"), plain("test_duplicate:item"))));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:existing",
                registry(plain("bs3d:herb_pouch"))));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:vanilla",
                registry(plain("minecraft:end_seed"))));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:short",
                registry(plain("end_seed"))));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.register("test:kind",
                registry(ItemEntry.newBuilder().setId("test_kind:item").build())));
    }

    @Test
    void omittedCreativeTabDefaultsToContainersTab() {
        // 省略 creative_tab 的条目进 bs3d 专属物品栏；显式写别的栏时只进那个栏。
        var prepared = ItemRegistrations.prepare("test:tab", registry(
                plain("test_tab:default"),
                plain("test_tab:natural").toBuilder().setCreativeTab("minecraft:natural").build()), null);
        assertEquals(Identifier.fromNamespaceAndPath("bs3d", "containers"), prepared.get(0).tab());
        assertEquals(Identifier.fromNamespaceAndPath("minecraft", "natural"), prepared.get(1).tab());
    }

    @Test
    void hiddenFromCreativeEntriesJoinNoTab() {
        // 只由附属放到身上的类型不进任何创造栏；同时写栏名属于写错，拒绝。
        var prepared = ItemRegistrations.prepare("test:hidden", registry(
                plain("test_hidden:worn").toBuilder().setHiddenFromCreative(true).build()), null);
        assertNull(prepared.get(0).tab());
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.prepare("test:hidden_tab", registry(
                plain("test_hidden_tab:worn").toBuilder().setHiddenFromCreative(true)
                        .setCreativeTab("minecraft:natural").build()), null));
    }

    @Test
    void rejectsUnknownFieldsInvalidJsonAndMounts() {
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText(
                "test:unknown_text", "version: 1\nitems { id: \"test_unknown:a\" plain { size: 2 } }"));
        var unknown = ItemRegistry.newBuilder()
                .setVersion(ItemRegistrations.FORMAT_VERSION)
                .addItems(plain("test_unknown:b").toBuilder().setUnknownFields(UnknownFieldSet.newBuilder()
                        .mergeVarintField(99, 1).build()))
                .build();
        assertThrows(IllegalArgumentException.class,
                () -> ItemRegistrations.registerBinary("test:unknown_binary", unknown.toByteArray()));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("test:json", """
                version: 1
                items { id: "test_json:a" optional_fields { id: "x:y" json: "[1]" } plain {} }
                """));
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("test:mount", """
                version: 1
                items {
                  id: "test_mount:a"
                  container {
                    title: "袋" model: "test_mount:a"
                    inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }
                    mounts: MOUNT_DEFAULT
                  }
                }
                """));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.fromNamespaceAndPath("test_json", "a")));
    }

    @Test
    void manifestInZipBundlesModelAssetRelativeToManifest() throws Exception {
        // 生产环境的模组清单位于 JAR 文件系统内，路径必须按该文件系统解析。
        Path jar = directory.resolve("addon.jar");
        try (var zip = FileSystems.newFileSystem(jar, Map.of("create", "true"))) {
            Files.createDirectories(zip.getPath("bs3d/models"));
            Files.createDirectories(zip.getPath("bs3d/sounds"));
            Files.writeString(zip.getPath("bs3d/models/pouch.bbmodel"), "{}");
            Files.writeString(zip.getPath("bs3d/sounds/open.ogg"), "ogg");
            Files.writeString(zip.getPath("bs3d/items.txtpb"), containerManifest(
                    "test_zip:pouch", "file: \"models/pouch.bbmodel\" close_animation: \"\""
                            + " sounds { open: \"sounds/open.ogg\" }"));
            ItemRegistrations.registerManifest("test:zip", zip.getPath("bs3d/items.txtpb"));
        }
        var bundled = ItemRegistrations.bundledModels().stream()
                .filter(model -> model.model().equals(Identifier.fromNamespaceAndPath("test_zip", "pouch")))
                .findFirst()
                .orElseThrow();
        assertEquals("/bs3d/models/pouch.bbmodel", bundled.file().toString());
        assertNull(bundled.openAnimation());
        assertEquals("", bundled.closeAnimation());
        assertEquals("/bs3d/sounds/open.ogg", bundled.sounds().get(ContainerSounds.Action.OPEN).toString());
        assertTrue(BuiltInRegistries.ITEM.containsKey(Identifier.fromNamespaceAndPath("test_zip", "pouch")));
    }

    @Test
    void invalidModelAssetsRegisterNothing() throws Exception {
        Path manifest = directory.resolve("bs3d/items.txtpb");
        Files.createDirectories(manifest.getParent());
        Files.writeString(directory.resolve("outside.bbmodel"), "{}");
        for (String asset : new String[] {
                "file: \"models/missing.bbmodel\"",
                "file: \"../outside.bbmodel\"",
                "file: \"/tmp/x.bbmodel\"",
                "file: \"models/pouch.json\""}) {
            Files.writeString(manifest, containerManifest("test_asset:bad", asset));
            assertThrows(IllegalArgumentException.class,
                    () -> ItemRegistrations.registerManifest("test:asset", manifest));
        }
        // 不带清单目录的 Java 消息入口不能声明资产。
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText(
                "test:asset_text", containerManifest("test_asset:bad", "file: \"a.bbmodel\"")));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.fromNamespaceAndPath("test_asset", "bad")));
    }

    @Test
    void sameModelAssetCannotBeBundledTwice() throws Exception {
        Path manifest = directory.resolve("twice/items.txtpb");
        Files.createDirectories(manifest.getParent());
        Files.writeString(manifest.resolveSibling("m.bbmodel"), "{}");
        Files.writeString(manifest, containerManifest("test_twice:a", "file: \"m.bbmodel\"", "test_twice:shared"));
        ItemRegistrations.registerManifest("test:twice_a", manifest);
        Files.writeString(manifest, containerManifest("test_twice:b", "file: \"m.bbmodel\"", "test_twice:shared"));
        assertThrows(IllegalArgumentException.class,
                () -> ItemRegistrations.registerManifest("test:twice_b", manifest));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.fromNamespaceAndPath("test_twice", "b")));
    }

    private static String containerManifest(String id, String asset) {
        return containerManifest(id, asset, id);
    }

    private static String containerManifest(String id, String asset, String model) {
        return "version: 1\nitems { id: \"" + id + "\" container { title: \"袋\" model: \"" + model + "\""
                + " inside { width: 1 height: 1 depth: 1 } outside { width: 1 height: 1 depth: 1 }"
                + " asset { " + asset + " } } }";
    }

    private static ItemEntry plain(String id) {
        return ItemEntry.newBuilder().setId(id).setPlain(PlainItem.getDefaultInstance()).build();
    }

    private static ItemRegistry registry(ItemEntry... entries) {
        return ItemRegistry.newBuilder()
                .setVersion(ItemRegistrations.FORMAT_VERSION)
                .addAllItems(List.of(entries))
                .build();
    }
}
