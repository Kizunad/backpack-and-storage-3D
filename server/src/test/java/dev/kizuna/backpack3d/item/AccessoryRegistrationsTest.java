package dev.kizuna.backpack3d.item;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.kizuna.backpack3d.TestRegistries;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.SlingSide;
import dev.kizuna.backpack3d.server.SlingRuleLoader;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 清单里的 accessory 种类：合法的登记成真实挂件；层、格、过滤、颜色、动作任一不合法，整份清单一件都不登记。 */
class AccessoryRegistrationsTest {
    private static final String VALID_ID = "test_accessory:must_not_register";
    private static final String PREFIX = "version: 1 items { id: '" + VALID_ID + "' plain {} } ";

    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
    }

    private static String accessory(String id, String layer, String slots, String extra) {
        return "items { id: '" + id + "' accessory { title: '挂件' model: 'test_accessory:model' "
                + "binding { layer: '" + layer + "' bone: 'chest' } " + slots
                + " color: '#D2504B' icon: 'test_accessory:icon' draw_ticks: 8 "
                + "draw_animation: 'test_accessory:draw' draw_muscles: 'right_arm' " + extra + " } }";
    }

    @Test
    void registersAccessoryWithSlotsAndKeepsContentsInItsOwnData() {
        var items = ItemRegistrations.registerText("test:accessory", "version: 1 " + accessory(
                "test_accessory:sword_case", AccessoryLayers.BACK_RIGHT,
                "slots { filter { item: 'minecraft:iron_sword' } max_count: 1 } "
                        + "slots { filter { component: 'minecraft:food' } }",
                "offset_with_pack { x: -0.25 }").replace("bone: 'chest'", "bone: 'chest' rotation { z: 34 }"));
        TestRegistries.bindComponents();
        assertEquals(1, items.size());
        ItemStack stack = AccessoryItems.create(Identifier.parse("test_accessory:sword_case"));
        AccessoryType type = AccessoryItems.definition(stack);
        assertEquals(1, stack.getMaxStackSize());
        assertEquals(AccessoryLayers.BACK_RIGHT, type.layer());
        assertEquals(0xD2504B, type.color());
        assertEquals(-0.25f, type.offsetWithPack().getX());
        // 斜背靠 binding.rotation；身上有背包只换偏移，旋转照旧。
        assertEquals(34f, type.binding().getRotation().getZ());
        assertEquals(2, type.slots().size());
        assertNull(WearableItems.definition(stack));
        assertNull(ContainerItems.definition(stack));

        var registries = TestRegistries.VANILLA;
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        ItemStack bread = new ItemStack(Items.BREAD, 5);
        assertTrue(QuickSlots.accepts(type.slots().get(0), sword));
        assertFalse(QuickSlots.accepts(type.slots().get(0), bread));
        assertTrue(QuickSlots.accepts(type.slots().get(1), bread));
        assertFalse(QuickSlots.accepts(type.slots().get(1), sword));
        // 挂件本身放不进别的挂件格。
        assertFalse(QuickSlots.accepts(type.slots().get(1), stack));
        assertFalse(QuickSlots.fits(type.slots().get(0), sword, new ItemStack(Items.IRON_SWORD)));

        String identity = AccessoryItems.identity(stack);
        AccessoryItems.setContents(stack, List.of(sword, bread), registries);
        var contents = AccessoryItems.contents(stack, registries);
        assertTrue(ItemStack.matches(sword, contents.get(0)));
        assertTrue(ItemStack.matches(bread, contents.get(1)));
        assertEquals(identity, AccessoryItems.identity(stack));
        // 不合过滤的内容读出时拒绝，不静默丢掉。
        AccessoryItems.setContents(stack, List.of(bread, ItemStack.EMPTY), registries);
        assertThrows(IllegalArgumentException.class, () -> AccessoryItems.contents(stack, registries));
    }

    @Test
    void anyInvalidAccessoryRejectsTheWholeManifest() {
        String slot = "slots { filter { tag: 'minecraft:swords' } }";
        String layer = AccessoryLayers.BACK_RIGHT;
        List<String> invalid = List.of(
                accessory("test_accessory:no_filter", layer, "slots { max_count: 1 }", ""),
                accessory("test_accessory:bad_component", layer,
                        "slots { filter { component: 'test_accessory:no_such_component' } }", ""),
                accessory("test_accessory:bad_tag", layer, "slots { filter { tag: 'swords' } }", ""),
                accessory("test_accessory:too_many", layer, slot.repeat(QuickSlots.MAX_SLOTS + 1), ""),
                accessory("test_accessory:no_slots", layer, "", ""),
                accessory("test_accessory:over_count", layer,
                        "slots { filter { tag: 'minecraft:swords' } max_count: 65 }", ""),
                accessory("test_accessory:wearable_layer", "cape", slot, ""),
                accessory("test_accessory:armor_layer", "armor_body", slot, ""),
                accessory("test_accessory:segment", layer, slot, "").replace("bone: 'chest'", "bone: 'chest' segment: 'x'"),
                // 骨名必须是挂件骨表里的；body 是原版部件名，不是骨名。
                accessory("test_accessory:unknown_bone", layer, slot, "").replace("bone: 'chest'", "bone: 'body'"),
                accessory("test_accessory:bad_rotation", layer, slot, "")
                        .replace("bone: 'chest'", "bone: 'chest' rotation { y: nan }"),
                accessory("test_accessory:bad_color", layer, slot, "").replace("#D2504B", "red"),
                accessory("test_accessory:no_ticks", layer, slot, "").replace("draw_ticks: 8", ""),
                accessory("test_accessory:no_animation", layer, slot, "")
                        .replace("draw_animation: 'test_accessory:draw'", ""),
                accessory("test_accessory:same_muscle", layer, slot, "draw_muscles: 'right_arm'"),
                accessory("test_accessory:no_muscle", layer, slot, "").replace("draw_muscles: 'right_arm'", ""),
                // 穿戴物也不能占挂件层。
                "items { id: 'test_accessory:wearable_on_accessory_layer' wearable { title: '饰物' "
                        + "model: 'test_accessory:model' slots { layer: '" + layer + "' bone: 'chest' } } }",
                // 穿戴物由 Gear 刚性绑定画，不读旋转，写了就拒绝，免得不生效还看不出来。
                "items { id: 'test_accessory:wearable_rotation' wearable { title: '饰物' "
                        + "model: 'test_accessory:model' slots { layer: 'cape' bone: 'chest' rotation { z: 10 } } } }");
        for (String entry : invalid) {
            assertThrows(IllegalArgumentException.class,
                    () -> ItemRegistrations.registerText("invalid", PREFIX + entry), entry);
            assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse(VALID_ID)), entry);
            if (entry.contains(" accessory {")) {
                // 附属单测用的只解析入口，对同一份坏挂件给出同样的拒绝。
                assertThrows(IllegalArgumentException.class,
                        () -> ItemRegistrations.accessoryTypes("invalid", PREFIX + entry), entry);
            }
        }
    }

    @Test
    void accessoryTypesParsesWithoutRegistering() {
        String id = "test_accessory:parsed_only";
        var types = ItemRegistrations.accessoryTypes("parse-only", PREFIX + accessory(
                id, AccessoryLayers.LEFT_HIP, "slots { filter { component: 'minecraft:food' } }", ""));
        AccessoryType type = types.get(Identifier.parse(id));
        assertEquals(1, types.size());
        assertEquals(AccessoryLayers.LEFT_HIP, type.layer());
        assertEquals(1, type.slots().size());
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse(id)));
        assertFalse(BuiltInRegistries.ITEM.containsKey(Identifier.parse(VALID_ID)));
    }

    @Test
    void slingRuleReadsBindingRotationInDegrees() {
        Identifier file = Identifier.fromNamespaceAndPath("test_accessory", "bs3d/slings/bow.json");
        String json = "{\"item\": \"minecraft:bow\", \"binding\": {\"layer\": \"acc_back_left\", \"bone\": \"chest\", "
                + "\"offset\": [0, -0.125, 0.344], \"rotation\": %s}, \"offset_with_pack\": [0, -0.125, 0.7], "
                + "\"color\": \"#4FA3D9\", \"icon\": \"test_accessory:bow\", \"draw_ticks\": 10, "
                + "\"draw_animation\": \"test_accessory:draw_bow\", \"draw_muscles\": [\"left_arm\"]}";
        var type = SlingRuleLoader.parse(file, JsonParser.parseString(json.formatted("[14, -14, -79]"))
                .getAsJsonObject()).type();
        var rotation = type.binding().getRotation();
        assertEquals(14f, rotation.getX());
        assertEquals(-14f, rotation.getY());
        assertEquals(-79f, rotation.getZ());
        assertEquals(0.7f, type.offsetWithPack().getZ());
        // 不写旋转就是不转；写错个数整份拒绝。
        String plain = json.replace(", \"rotation\": %s", "");
        assertFalse(SlingRuleLoader.parse(file, JsonParser.parseString(plain).getAsJsonObject())
                .type().binding().hasRotation());
        assertThrows(IllegalArgumentException.class, () -> SlingRuleLoader.parse(file,
                JsonParser.parseString(json.formatted("[0, 30]")).getAsJsonObject()));
    }

    @Test
    void longLayerAndRotationWithPackAreOptionalAdditions() {
        // 背后长兵是第六层、排在最后；rotation_with_pack 写了才有，不写照旧为空（外观里旋转一字节不动）。
        assertEquals(AccessoryLayers.ORDER.size() - 1, AccessoryLayers.order(AccessoryLayers.BACK_LONG));
        assertEquals(0, AccessoryLayers.order(AccessoryLayers.BACK_RIGHT));
        assertEquals("背后长兵", AccessoryLayers.label(AccessoryLayers.BACK_LONG));
        String slot = "slots { filter { tag: 'minecraft:spears' } max_count: 1 }";
        String strap = "test_accessory:spear_strap";
        var types = ItemRegistrations.accessoryTypes("long", PREFIX + accessory(strap, AccessoryLayers.BACK_LONG, slot,
                "offset_with_pack { x: -0.4 } rotation_with_pack { z: 0 }")
                .replace("bone: 'chest'", "bone: 'chest' rotation { z: 20 }"));
        AccessoryType type = types.get(Identifier.parse(strap));
        assertEquals(AccessoryLayers.BACK_LONG, type.layer());
        assertNotNull(type.rotationWithPack());
        assertEquals(0f, type.rotationWithPack().getZ());
        assertEquals(20f, type.binding().getRotation().getZ());

        String plainId = "test_accessory:plain_case";
        var plain = ItemRegistrations.accessoryTypes("plain", PREFIX + accessory(plainId, AccessoryLayers.BACK_RIGHT,
                "slots { filter { tag: 'minecraft:swords' } }", "offset_with_pack { x: -0.25 }"));
        assertNull(plain.get(Identifier.parse(plainId)).rotationWithPack());

        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.accessoryTypes("bad", PREFIX
                + accessory("test_accessory:bad_strap", AccessoryLayers.BACK_LONG, slot, "rotation_with_pack { z: inf }")));
    }

    @Test
    void besideSlingIsOptionalAndNeedsASideAndAnOffset() {
        String slot = "slots { filter { component: 'minecraft:food' } }";
        String id = "test_accessory:hip_pouch";
        var type = ItemRegistrations.accessoryTypes("beside", PREFIX + accessory(id, AccessoryLayers.LEFT_HIP, slot,
                "beside_sling { side: SLING_SIDE_LEFT offset { z: 0.2 } }")).get(Identifier.parse(id));
        assertEquals(SlingSide.SLING_SIDE_LEFT, type.besideSling().getSide());
        assertEquals(0.2f, type.besideSling().getOffset().getZ());
        assertFalse(type.besideSling().hasRotation());
        // 不写让位剪辑：让不让位都是原来那份声明。
        var left = java.util.Set.of(SlingSide.SLING_SIDE_LEFT);
        assertSame(type, type.drawnBeside(left));
        var redrawn = ItemRegistrations.accessoryTypes("redrawn", PREFIX + accessory(id, AccessoryLayers.LEFT_HIP, slot,
                "beside_sling { side: SLING_SIDE_LEFT offset { z: 0.2 } draw_animation: 'test_accessory:draw_beside' draw_ticks: 11 }"))
                .get(Identifier.parse(id));
        assertSame(redrawn, redrawn.drawnBeside(java.util.Set.of(SlingSide.SLING_SIDE_RIGHT, SlingSide.SLING_SIDE_NONE)));
        assertEquals(11, redrawn.drawnBeside(left).drawTicks());
        assertEquals("test_accessory:draw_beside", redrawn.drawnBeside(left).drawAnimation());
        assertEquals(redrawn.drawMuscles(), redrawn.drawnBeside(left).drawMuscles());
        assertNull(ItemRegistrations.accessoryTypes("plain", PREFIX + accessory(id, AccessoryLayers.LEFT_HIP, slot, ""))
                .get(Identifier.parse(id)).besideSling());
        for (String bad : List.of("beside_sling { offset { z: 0.2 } }", "beside_sling { side: SLING_SIDE_LEFT }",
                "beside_sling { side: SLING_SIDE_LEFT offset { z: nan } }",
                "beside_sling { side: SLING_SIDE_LEFT offset { z: 0.2 } rotation { y: inf } }",
                "beside_sling { side: SLING_SIDE_LEFT offset { z: 0.2 } draw_ticks: 8 }",
                "beside_sling { side: SLING_SIDE_LEFT offset { z: 0.2 } draw_animation: 'test_accessory:draw_beside' }",
                "beside_sling { side: SLING_SIDE_LEFT offset { z: 0.2 } draw_animation: 'bare' draw_ticks: 8 }")) {
            assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.accessoryTypes("bad", PREFIX
                    + accessory(id, AccessoryLayers.LEFT_HIP, slot, bad)), bad);
        }
    }

    @Test
    void slingRuleReadsRotationWithPack() {
        Identifier file = Identifier.fromNamespaceAndPath("test_accessory", "bs3d/slings/trident.json");
        String json = "{\"item\": \"minecraft:trident\", \"binding\": {\"layer\": \"acc_back_long\", "
                + "\"bone\": \"chest\", \"offset\": [0, 0, 0.45], \"rotation\": [0, 0, 20]}, "
                + "\"offset_with_pack\": [-0.4, 0, 0.5]%s, \"color\": \"#8FB4A8\", \"icon\": \"test_accessory:trident\", "
                + "\"draw_ticks\": 12, \"draw_animation\": \"test_accessory:draw_trident\", \"draw_muscles\": [\"right_arm\"]}";
        var type = SlingRuleLoader.parse(file, JsonParser.parseString(
                json.formatted(", \"rotation_with_pack\": [0, 5, 0]")).getAsJsonObject()).type();
        assertEquals(AccessoryLayers.BACK_LONG, type.layer());
        assertEquals(5f, type.rotationWithPack().getY());
        assertNull(SlingRuleLoader.parse(file, JsonParser.parseString(json.formatted("")).getAsJsonObject())
                .type().rotationWithPack());
        assertThrows(IllegalArgumentException.class, () -> SlingRuleLoader.parse(file, JsonParser.parseString(
                json.formatted(", \"rotation_with_pack\": [0, 5]")).getAsJsonObject()));
    }
}
