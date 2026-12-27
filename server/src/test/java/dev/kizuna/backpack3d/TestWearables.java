package dev.kizuna.backpack3d;

import dev.kizuna.backpack3d.item.ItemRegistrations;
import net.minecraft.resources.Identifier;

/** 以附属公开清单登记非容器装备，覆盖叠穿、多部位和甲层规则。 */
public final class TestWearables {
    public static final Identifier HEAD = id("head");
    public static final Identifier EYES = id("eyes");
    public static final Identifier FACE = id("face");
    public static final Identifier CAPE = id("cape");
    public static final Identifier WRISTS = id("wrists");
    public static final Identifier LEFT_WRIST = id("left_wrist");
    public static final Identifier SHOULDER = id("shoulder");
    public static final Identifier ARMOR = id("armor");
    public static final Identifier ARM_ARMOR = id("arm_armor");
    /** 主人附属接管的两件：夹板挡臂甲和身甲，取下换回一根木棍；缠布取下什么也不回。 */
    public static final Identifier SPLINT = id("splint");
    public static final Identifier WRAP = id("wrap");
    /** 挂在腰上的三件器具：前两件首选同一处，小炉另有点着的模型。 */
    public static final Identifier BENCH = id("bench");
    public static final Identifier ANVIL = id("anvil");
    public static final Identifier STOVE = id("stove");
    private static boolean registered;

    private TestWearables() {}

    public static void register() {
        // 与生产附属一样先校验整份 protobuf，再绑定真实物品的默认组件。
        if (registered) {
            return;
        }
        registered = true;
        ItemRegistrations.registerText("wearable-fixture", """
                version: 1
                items { id: "bs3d_test_wear:head" wearable {
                  title: "头巾" model: "bs3d_test_wear:head" slots { layer: "head" bone: "head" }
                } }
                items { id: "bs3d_test_wear:eyes" wearable {
                  title: "护目" model: "bs3d_test_wear:eyes" slots { layer: "eyes" bone: "head" }
                } }
                items { id: "bs3d_test_wear:face" wearable {
                  title: "面巾" model: "bs3d_test_wear:face" slots { layer: "face" bone: "head" }
                } }
                items { id: "bs3d_test_wear:cape" wearable {
                  title: "披风" model: "bs3d_test_wear:cape"
                  slots { layer: "cape" bone: "head" segment: "hood" }
                  slots { layer: "cape" bone: "chest" segment: "back" }
                } }
                items { id: "bs3d_test_wear:wrists" wearable {
                  title: "双腕" model: "bs3d_test_wear:wrists"
                  slots { layer: "left_wrist" bone: "l_forearm" }
                  slots { layer: "right_wrist" bone: "r_forearm" }
                } }
                items { id: "bs3d_test_wear:left_wrist" wearable {
                  title: "左腕" model: "bs3d_test_wear:left_wrist"
                  slots { layer: "left_wrist" bone: "l_forearm" }
                } }
                items { id: "bs3d_test_wear:shoulder" wearable {
                  title: "肩甲" model: "bs3d_test_wear:shoulder"
                  slots { layer: "left_shoulder" bone: "l_upper_arm" }
                } }
                items { id: "bs3d_test_wear:armor" wearable {
                  title: "身甲" model: "bs3d_test_wear:armor" slots { layer: "armor_body" bone: "chest" }
                } }
                items { id: "bs3d_test_wear:arm_armor" wearable {
                  title: "臂甲" model: "bs3d_test_wear:arm_armor" slots { layer: "armor_arms" bone: "l_forearm" }
                } }
                items { id: "bs3d_test_wear:splint" wearable {
                  title: "左前臂夹板" model: "bs3d_test_wear:splint"
                  slots { layer: "test_medical:splint/left_forearm" bone: "l_forearm" }
                  excludes: "armor_arms" excludes: "armor_body"
                } }
                items { id: "bs3d_test_wear:wrap" wearable {
                  title: "左前臂缠布" model: "bs3d_test_wear:wrap"
                  slots { layer: "test_medical:wrap/left_forearm" bone: "l_forearm" }
                } }
                items { id: "bs3d_test_wear:bench" wearable {
                  title: "木案" model: "bs3d_test_wear:bench" slots { layer: "test_tool:bench" bone: "pelvis" }
                  waist_hang { angle: 180 alternate_angle: 270 }
                } }
                items { id: "bs3d_test_wear:anvil" wearable {
                  title: "手砧" model: "bs3d_test_wear:anvil" slots { layer: "test_tool:anvil" bone: "pelvis" }
                  waist_hang { angle: 180 alternate_angle: 270 }
                } }
                items { id: "bs3d_test_wear:stove" wearable {
                  title: "小炉" model: "bs3d_test_wear:stove" slots { layer: "test_tool:stove" bone: "pelvis" }
                  waist_hang { angle: 90 alternate_angle: 270 }
                  variants { model: "bs3d_test_wear:stove_lit" }
                } }
                """);
        TestRegistries.bindComponents();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("bs3d_test_wear", path);
    }
}
