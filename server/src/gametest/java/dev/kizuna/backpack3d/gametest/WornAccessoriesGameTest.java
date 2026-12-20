package dev.kizuna.backpack3d.gametest;

import static dev.kizuna.backpack3d.gametest.AccessoryFixtures.*;

import dev.kizuna.backpack3d.api.AccessoryAppearance;
import dev.kizuna.backpack3d.api.WornAccessories;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.EquipmentAppearance;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.server.HeldRedirect;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 附属读写身上挂件格的公开入口（剑鞘给鞘里的剑掉耐久、断成断剑就靠它），
 * 以及按格内物品决定挂件模型画哪几段的可见段登记。
 */
public final class WornAccessoriesGameTest {
    private static final int WORN_DAMAGE = 10;
    private static final int CASE_SLOT = 0;
    private static final int EMPTY_SLOT = 1;
    private static final int NO_SUCH_SLOT = 5;
    // 与 data/bs3d_gametest/bs3d/slings/bow.json 的 offset、offset_with_pack 第三项一致，单位为方块。
    private static final float BOW_OFFSET_Z = 0.2f;
    private static final float BOW_PACK_OFFSET_X = -0.3f;
    private static final float BOW_PACK_OFFSET_Z = 0.35f;
    // 同一文件 binding.rotation 的 z，单位为度；换第二组偏移时旋转不变。
    private static final float BOW_ROTATION_Z = -79f;
    // 与 data/bs3d_gametest/bs3d/slings/trident.json 一致：背后长兵层，斜背 z 20 度，背着背包时竖起来（0 度）挪到背包侧面。
    private static final String LONG_LAYER = "acc_back_long";
    private static final float TRIDENT_ROTATION_Z = 20f;
    private static final float TRIDENT_PACK_OFFSET_X = -0.4f;
    // 与 bs3d/gametest_items.txtpb 食物囊夹具的 beside_sling 一致。
    private static final float BESIDE_OFFSET_X = 0.1f;
    private static final float BESIDE_OFFSET_Z = 0.2f;
    private static final float BESIDE_ROTATION_Y = 30f;
    private static final Identifier BASKET = Identifier.fromNamespaceAndPath("bs3d", "gu_jia_bei_lou");

    @GameTest
    public void replaceSwapsOnlyWhenTheSlotStillHoldsTheExpectedStack(GameTestHelper context) {
        // 对不上、不合过滤、格不存在、挂件不在身上都不换；对得上才换，存档修订号加一。
        ServerPlayer player = player(context);
        try {
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            String sheath = wear(player, accessory(player, SWORD_CASE, List.of(sword, ItemStack.EMPTY)), SWORD_LAYER);
            var slots = WornAccessories.slots(player);
            context.assertTrue(slots.size() == 2, "剑匣应列出两格，实际 " + slots.size());
            var first = slots.get(CASE_SLOT);
            context.assertTrue(first.accessoryId().equals(sheath) && first.type().equals(SWORD_CASE)
                            && first.layer().equals(SWORD_LAYER) && first.index() == CASE_SLOT
                            && first.stack().is(Items.IRON_SWORD) && !first.held(),
                    "第一格列得不对：" + first);
            context.assertTrue(slots.get(EMPTY_SLOT).stack().isEmpty(), "第二格应为空");
            first.stack().setDamageValue(WORN_DAMAGE);
            context.assertTrue(slot(player, SWORD_LAYER, CASE_SLOT).getDamageValue() == 0, "列出的不是副本");

            ItemStack worn = sword.copy();
            worn.setDamageValue(WORN_DAMAGE);
            long revision = data(player).getRevision();
            context.assertTrue(!WornAccessories.replace(player, sheath, CASE_SLOT, new ItemStack(Items.DIAMOND_SWORD), worn),
                    "expected 对不上也换了");
            context.assertTrue(!WornAccessories.replace(player, sheath, CASE_SLOT, sword, new ItemStack(Items.APPLE)),
                    "剑匣收进了苹果");
            context.assertTrue(!WornAccessories.replace(player, sheath, NO_SUCH_SLOT, sword, worn), "不存在的格也换了");
            context.assertTrue(!WornAccessories.replace(player, UUID.randomUUID().toString(), CASE_SLOT, sword, worn),
                    "不在身上的挂件也换了");
            context.assertTrue(data(player).getRevision() == revision, "拒绝时存档变了");

            context.assertTrue(WornAccessories.replace(player, sheath, CASE_SLOT, sword, worn), "对得上却没换");
            ItemStack stored = slot(player, SWORD_LAYER, CASE_SLOT);
            context.assertTrue(stored.is(Items.IRON_SWORD) && stored.getDamageValue() == WORN_DAMAGE,
                    "换完挂件里不是掉了耐久的剑：" + stored.getDamageValue());
            context.assertTrue(data(player).getRevision() == revision + 1, "换了以后修订号没加一");
            context.assertTrue(WornAccessories.replace(player, sheath, CASE_SLOT, worn, ItemStack.EMPTY), "清不空这一格");
            context.assertTrue(slot(player, SWORD_LAYER, CASE_SLOT).isEmpty(), "清空以后格里还有东西");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void replacingTheHeldSlotChangesTheMainHand(GameTestHelper context) {
        // 这一格正被挂件栏当主手时，换完主手就是新的物品，原版背包里不多不少。
        ServerPlayer player = player(context);
        try {
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            String sheath = wear(player, accessory(player, SWORD_CASE, List.of(sword, ItemStack.EMPTY)), SWORD_LAYER);
            HeldRedirect.switchBar(player, true, ref(sheath, CASE_SLOT));
            context.assertTrue(WornAccessories.slots(player).get(CASE_SLOT).held(), "选中的格没标成主手");
            context.assertTrue(player.getMainHandItem().is(Items.IRON_SWORD), "主手不是剑匣里的剑");
            int vanilla = player.getInventory().countItem(Items.STONE_SWORD);
            context.assertTrue(WornAccessories.replace(player, sheath, CASE_SLOT, sword, new ItemStack(Items.STONE_SWORD)),
                    "主手那一格换不了");
            context.assertTrue(player.getMainHandItem().is(Items.STONE_SWORD), "主手没跟着换");
            context.assertTrue(slot(player, SWORD_LAYER, CASE_SLOT).is(Items.STONE_SWORD), "挂件里没换");
            context.assertTrue(player.getInventory().countItem(Items.STONE_SWORD) == vanilla
                            && player.getInventory().countItem(Items.IRON_SWORD) == 0,
                    "原版背包里多出或少了剑");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void visibleSegmentsFollowTheSlotContents(GameTestHelper context) throws ReflectiveOperationException {
        // 登记了可见段的挂件：外观里按格内物品给出组名；空匣只画匣身，有剑再加剑柄。没登记的不带组名。
        ServerPlayer player = player(context);
        Method forget = AccessoryAppearance.class.getDeclaredMethod("forget", Identifier.class);
        forget.setAccessible(true);
        AccessoryAppearance.register(SWORD_CASE,
                contents -> contents.get(CASE_SLOT).isEmpty() ? List.of("case") : List.of("case", "hilt"));
        try {
            String sheath = wear(player, accessory(player, SWORD_CASE, List.of(ItemStack.EMPTY, ItemStack.EMPTY)),
                    SWORD_LAYER);
            wear(player, accessory(player, FOOD_POUCH, List.of()), FOOD_LAYER);
            context.assertTrue(segments(player, SWORD_CASE).equals(List.of("case")),
                    "空匣的可见段不对：" + segments(player, SWORD_CASE));
            context.assertTrue(segments(player, FOOD_POUCH).isEmpty(), "没登记的挂件带了组名");
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            context.assertTrue(WornAccessories.replace(player, sheath, CASE_SLOT, ItemStack.EMPTY, sword), "放不进剑");
            context.assertTrue(segments(player, SWORD_CASE).equals(List.of("case", "hilt")),
                    "有剑以后可见段不对：" + segments(player, SWORD_CASE));
            boolean refused = false;
            try {
                AccessoryAppearance.register(SWORD_CASE, contents -> List.of());
            } catch (IllegalStateException expected) {
                refused = true;
            }
            context.assertTrue(refused, "同一种挂件登记了两次可见段");
        } finally {
            forget.invoke(null, SWORD_CASE);
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void backAccessoriesMoveOutwardWhenAPackIsOnTheBack(GameTestHelper context)
            throws ReflectiveOperationException {
        // 背上的弓：没背包时用 binding 的偏移，背上背篓以后改用 offset_with_pack，外观里跟着变。
        ServerPlayer player = player(context);
        try {
            wear(player, new ItemStack(Items.BOW), BOW_LAYER);
            context.assertTrue(bowOffsetZ(player) == BOW_OFFSET_Z, "没背包时弓的偏移不对：" + bowOffsetZ(player));
            context.assertTrue(bowRotationZ(player) == BOW_ROTATION_Z, "弓的旋转没进外观：" + bowRotationZ(player));
            var storage = storage(player);
            storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                    .addWorn(WornContainer.newBuilder()
                            .setStackNbt(StackCodec.encode(ContainerItems.create(BASKET), player.registryAccess()))
                            .setMount(Mount.TORSO_BACK)
                            .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK)))
                    .build());
            context.assertTrue(bowOffsetZ(player) == BOW_PACK_OFFSET_Z,
                    "背上背篓后弓没改用第二组偏移：" + bowOffsetZ(player));
            context.assertTrue(bowRotationZ(player) == BOW_ROTATION_Z,
                    "换第二组偏移时弓的旋转丢了：" + bowRotationZ(player));
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void longWeaponStandsUprightBesideAPackWhileOthersKeepTheirRotation(GameTestHelper context)
            throws ReflectiveOperationException {
        // 长兵写了 rotation_with_pack：背上背篓后旋转和偏移一起换；弓没写，外观里的槽和以前一字节不差（只换偏移）。
        ServerPlayer player = player(context);
        try {
            wear(player, new ItemStack(Items.BOW), BOW_LAYER);
            wear(player, new ItemStack(Items.TRIDENT), LONG_LAYER);
            WearableSlot bowAlone = bowSlot(player);
            context.assertTrue(modelSlot(player, "minecraft:trident").getRotation().getZ() == TRIDENT_ROTATION_Z,
                    "没背包时长兵不是斜背：" + modelSlot(player, "minecraft:trident").getRotation());
            var storage = storage(player);
            storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                    .addWorn(WornContainer.newBuilder()
                            .setStackNbt(StackCodec.encode(ContainerItems.create(BASKET), player.registryAccess()))
                            .setMount(Mount.TORSO_BACK)
                            .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK)))
                    .build());
            WearableSlot trident = modelSlot(player, "minecraft:trident");
            context.assertTrue(trident.hasRotation() && trident.getRotation().getX() == 0
                            && trident.getRotation().getY() == 0 && trident.getRotation().getZ() == 0,
                    "背上背篓后长兵没竖起来：" + trident.getRotation());
            context.assertTrue(trident.getOffset().getX() == TRIDENT_PACK_OFFSET_X,
                    "长兵没挪到背包侧面：" + trident.getOffset());
            var expected = bowAlone.toBuilder().setOffset(bowAlone.getOffset().toBuilder()
                    .setX(BOW_PACK_OFFSET_X).setZ(BOW_PACK_OFFSET_Z)).build();
            context.assertTrue(java.util.Arrays.equals(bowSlot(player).toByteArray(), expected.toByteArray()),
                    "没写 rotation_with_pack 的弓，外观字节变了：" + bowSlot(player));
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void onlyAccessoriesThatAskMoveAwayFromASatchelOnTheirSide(GameTestHelper context)
            throws ReflectiveOperationException {
        // 食物囊夹具写了 beside_sling（左）：只有左侧垂着挎包才让开；工具套夹具没写，背哪种挎包外观都一字节不差。
        ServerPlayer player = player(context);
        try {
            wear(player, accessory(player, FOOD_POUCH, List.of()), FOOD_LAYER);
            wear(player, accessory(player, TOOL_ROLL, List.of()), TOOL_LAYER);
            byte[] pouch = modelSlot(player, FOOD_POUCH.toString()).toByteArray();
            byte[] tools = modelSlot(player, TOOL_ROLL.toString()).toByteArray();
            var none = data(player);
            // 右侧的皮挎包、搭肩的褡裢都不碍着左胯；背后背包走 offset_with_pack，另有用例。
            for (String bag : List.of("pi_kua_bao", "da_lian", "bu_kua_bao")) {
                storage(player).bs3d$setInventory(none.toBuilder()
                        .addWorn(WornContainer.newBuilder()
                                .setStackNbt(StackCodec.encode(ContainerItems.create(
                                        Identifier.fromNamespaceAndPath("bs3d", bag)), player.registryAccess()))
                                .setMount(Mount.TORSO_FRONT)
                                .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_FRONT)))
                        .build());
                context.assertTrue(java.util.Arrays.equals(
                        modelSlot(player, TOOL_ROLL.toString()).toByteArray(), tools), bag + "：没写让位的工具套外观变了");
                WearableSlot now = modelSlot(player, FOOD_POUCH.toString());
                if (bag.equals("bu_kua_bao")) {
                    context.assertTrue(now.getOffset().getX() == BESIDE_OFFSET_X && now.getOffset().getZ() == BESIDE_OFFSET_Z
                            && now.getRotation().getY() == BESIDE_ROTATION_Y, "同侧有挎包，食物囊没让开：" + now);
                } else {
                    context.assertTrue(java.util.Arrays.equals(now.toByteArray(), pouch), bag + "：不同侧也让开了：" + now);
                }
            }
            storage(player).bs3d$setInventory(none);
            context.assertTrue(java.util.Arrays.equals(
                    modelSlot(player, FOOD_POUCH.toString()).toByteArray(), pouch), "摘下挎包后食物囊没回原位");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void savesFromBeforeTheLongLayerReadBackUnchanged(GameTestHelper context) throws Exception {
        // 0.1.1 的存档只有五个旧层：读回来层不变，外观和读之前一字节不差；新层不会凭空冒出来。
        ServerPlayer player = player(context);
        try {
            wear(player, accessory(player, SWORD_CASE, List.of(new ItemStack(Items.IRON_SWORD), ItemStack.EMPTY)),
                    SWORD_LAYER);
            wear(player, new ItemStack(Items.BOW), BOW_LAYER);
            byte[] before = appearance(player).toByteArray();
            byte[] saved = data(player).toByteArray();
            var storage = storage(player);
            storage.bs3d$setInventory(SavedInventory.parseFrom(saved));
            var layers = data(player).getWornAccessoriesList().stream().map(worn -> worn.getLayer()).toList();
            context.assertTrue(layers.equals(List.of(SWORD_LAYER, BOW_LAYER)), "读回来的挂件层变了：" + layers);
            context.assertTrue(java.util.Arrays.equals(appearance(player).toByteArray(), before),
                    "旧存档读回来，外观字节变了");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    @GameTest
    public void heldItemLeavesTheBody(GameTestHelper context) throws ReflectiveOperationException {
        // 拿到手里的弓背上不再画一份；切回原版栏又回到背上。
        ServerPlayer player = player(context);
        try {
            player.getInventory().setItem(SOURCE_SLOT, new ItemStack(Items.BOW));
            wearFromSlot(player, SOURCE_SLOT, BOW_LAYER);
            context.assertTrue(drawsBow(player), "挂上以后外观里没有弓");
            HeldRedirect.switchBar(player, true, ref(worn(player, BOW_LAYER).getId(), 0));
            context.assertTrue(!drawsBow(player), "弓在手里，背上还画着一把");
            HeldRedirect.switchBar(player, false, null);
            context.assertTrue(drawsBow(player), "切回原版栏，弓没回到背上");
        } finally {
            remove(context, player);
        }
        context.succeed();
    }

    private static boolean drawsBow(ServerPlayer player) throws ReflectiveOperationException {
        return appearance(player).getModelsList().stream()
                .anyMatch(model -> model.getItemType().equals("minecraft:bow"));
    }

    private static float bowOffsetZ(ServerPlayer player) throws ReflectiveOperationException {
        return bowSlot(player).getOffset().getZ();
    }

    private static float bowRotationZ(ServerPlayer player) throws ReflectiveOperationException {
        return bowSlot(player).getRotation().getZ();
    }

    private static WearableSlot bowSlot(ServerPlayer player) throws ReflectiveOperationException {
        return modelSlot(player, "minecraft:bow");
    }

    private static WearableSlot modelSlot(ServerPlayer player, String itemType) throws ReflectiveOperationException {
        return appearance(player).getModelsList().stream()
                .filter(model -> model.getItemType().equals(itemType))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("外观里没有背上的 " + itemType))
                .getWearableSlot();
    }

    private static EquipmentAppearance appearance(ServerPlayer player) throws ReflectiveOperationException {
        Class<?> sync = Class.forName("dev.kizuna.backpack3d.server.WornEquipmentSync");
        Method build = sync.getDeclaredMethod("appearance", UUID.class, int.class, String.class,
                SavedInventory.class, QuickSlotRef.class, HolderLookup.Provider.class);
        build.setAccessible(true);
        var bar = data(player).getBar();
        return (EquipmentAppearance) build.invoke(null, player.getUUID(), player.getId(), "test",
                data(player), bar.getAccessory() ? bar.getSelected() : null, player.registryAccess());
    }

    private static List<String> segments(ServerPlayer player, Identifier type) throws ReflectiveOperationException {
        return appearance(player).getModelsList().stream()
                .filter(model -> model.getItemType().equals(type.toString()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("外观里没有 " + type))
                .getVisibleSegmentsList();
    }
}
