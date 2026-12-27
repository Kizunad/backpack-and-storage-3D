package dev.kizuna.backpack3d.gametest;

import com.google.protobuf.ByteString;
import dev.kizuna.backpack3d.api.NpcAppearance;
import dev.kizuna.backpack3d.api.NpcEquipment;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/** 生物穿背包、挂件和穿戴物：看得见的样子对不对、读档后还在不在、抢同一处时怎么拒绝、拿到手里时身上还画不画。 */
public final class NpcEquipmentGameTest {
    private static final Identifier CAPE = Identifier.fromNamespaceAndPath("bs3d_gametest", "death_cape");
    private static final Identifier PACK = Identifier.fromNamespaceAndPath("bs3d", "niu_pi_bei_nang");
    private static final Identifier BASKET = Identifier.fromNamespaceAndPath("bs3d", "zhu_bei_lou");
    /** 换主手由原版在下一刻的装备比对里发现，多等几刻。单位为刻。 */
    private static final int HAND_TICKS = 5;

    @GameTest
    public void wornPiecesShowAndSurviveReload(GameTestHelper context) {
        Mob npc = npc(context);
        context.assertTrue(NpcEquipment.appearance(npc) == null, "还没穿就有外观");
        dress(npc);
        var before = NpcEquipment.appearance(npc);
        context.assertValueEqual(types(before), List.of(PACK.toString(), CAPE.toString(),
                AccessoryFixtures.SWORD_CASE.toString()), "看得见的装备");
        context.assertValueEqual(before.withoutAccessories().size(), 2, "远处不画挂件，只剩背囊和披风");
        context.assertTrue(before.models().getFirst().getMount() == Mount.TORSO_BACK, "背囊没有挂在背后");

        CompoundTag saved = save(npc);
        npc.discard();
        var input = TagValueInput.create(ProblemReporter.DISCARDING, context.getLevel().registryAccess(), saved);
        var loaded = (Mob) EntityType.create(EntityTypes.VILLAGER, input, context.getLevel(), EntitySpawnReason.LOAD)
                .orElseThrow();
        context.assertTrue(NpcEquipment.appearance(loaded) == null, "外观不该写进存档，应在进世界时重算");
        context.getLevel().addFreshEntity(loaded);
        context.assertTrue(before.equals(NpcEquipment.appearance(loaded)), "读档后身上的样子变了");
        ItemStack swordCase = NpcEquipment.worn(loaded).getLast().stack();
        context.assertTrue(AccessoryItems.contents(swordCase, loaded.registryAccess()).getFirst().is(Items.IRON_SWORD),
                "读档后剑匣里的剑没了");
        loaded.discard();
        context.succeed();
    }

    @GameTest
    public void takenPlacesAreRefusedAndNothingChanges(GameTestHelper context) {
        Mob npc = npc(context);
        dress(npc);
        var before = NpcEquipment.appearance(npc);
        refused(context, () -> NpcEquipment.wear(npc, ContainerItems.create(BASKET)), "背后已有背囊，又背上了背篓");
        refused(context, () -> NpcEquipment.wear(npc, WearableItems.create(CAPE)), "同一层穿了两件披风");
        refused(context, () -> NpcEquipment.wear(npc, new ItemStack(Items.DIRT)), "泥土穿到了身上");
        context.assertTrue(before.equals(NpcEquipment.appearance(npc)), "被拒绝以后身上的样子变了");
        context.assertValueEqual(NpcEquipment.worn(npc).size(), 3, "被拒绝以后身上的件数");

        context.assertValueEqual(NpcEquipment.clear(npc).size(), 3, "脱下来的件数");
        context.assertTrue(NpcEquipment.appearance(npc) == null && NpcEquipment.worn(npc).isEmpty(), "脱光后身上还有东西");
        NpcEquipment.wear(npc, ContainerItems.create(BASKET));
        context.assertValueEqual(types(NpcEquipment.appearance(npc)), List.of(BASKET.toString()), "脱光后重新背上的");

        var player = AccessoryFixtures.player(context);
        refused(context, () -> NpcEquipment.wear(player, ContainerItems.create(BASKET)), "玩家走了生物的入口");
        AccessoryFixtures.remove(context, player);
        npc.discard();
        context.succeed();
    }

    @GameTest
    public void pieceOfARemovedAddonIsSkippedButKeptInTheSave(GameTestHelper context) throws IOException {
        // 穿着的披风所属附属被卸掉。
        var gone = new CompoundTag();
        gone.putString("id", "removed_addon:cape");
        gone.putInt("count", 1);
        var bytes = new ByteArrayOutputStream();
        NbtIo.write(gone, new DataOutputStream(bytes));
        unreadablePieceIsSkippedButKept(context, ByteString.copyFrom(bytes.toByteArray()));
    }

    @GameTest
    public void pieceWithTruncatedDataIsSkippedButKeptInTheSave(GameTestHelper context) throws IOException {
        // 存档坏了，物品数据只剩前半截。
        ByteString whole = StackCodec.encode(WearableItems.create(CAPE), context.getLevel().registryAccess());
        unreadablePieceIsSkippedButKept(context, whole.substring(0, whole.size() / 2));
    }

    /** 披风的数据换成读不出来的：读身上装备不抛异常、别的照列，存档里那件原样留着，换别的件也不会把它冲掉。 */
    private static void unreadablePieceIsSkippedButKept(GameTestHelper context, ByteString unknown) throws IOException {
        Mob npc = npc(context);
        dress(npc);
        CompoundTag saved = save(npc);
        npc.discard();
        var attachments = saved.getCompoundOrEmpty("fabric:attachments");
        var worn = SavedInventory.parseFrom(attachments.getByteArray("bs3d:npc_worn").orElseThrow()).toBuilder();
        worn.getWornWearablesBuilder(0).setStackNbt(unknown);
        attachments.putByteArray("bs3d:npc_worn", worn.build().toByteArray());

        var input = TagValueInput.create(ProblemReporter.DISCARDING, context.getLevel().registryAccess(), saved);
        var loaded = (Mob) EntityType.create(EntityTypes.VILLAGER, input, context.getLevel(), EntitySpawnReason.LOAD)
                .orElseThrow();
        context.getLevel().addFreshEntity(loaded);
        var pieces = NpcEquipment.worn(loaded);
        context.assertValueEqual(pieces.size(), 2, "读得出来的件数");
        NpcEquipment.replaceWearables(loaded, Map.of(pieces.getFirst().id(), ItemStack.EMPTY));
        var kept = SavedInventory.parseFrom(save(loaded).getCompoundOrEmpty("fabric:attachments")
                .getByteArray("bs3d:npc_worn").orElseThrow());
        context.assertTrue(kept.getWornWearables(0).getStackNbt().equals(unknown), "读不出来的那件从存档里丢了");
        loaded.discard();
        context.succeed();
    }

    @GameTest(maxTicks = HAND_TICKS * 4)
    public void weaponInHandLeavesItsCase(GameTestHelper context) {
        Mob npc = npc(context);
        dress(npc);
        context.assertValueEqual(shownSword(npc), "minecraft:iron_sword", "剑在匣里时");
        npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        context.runAfterDelay(HAND_TICKS, () -> {
            context.assertValueEqual(shownSword(npc), "", "剑拿在手里时，匣里还画着");
            npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BREAD));
        });
        context.runAfterDelay(HAND_TICKS * 2, () -> {
            context.assertValueEqual(shownSword(npc), "minecraft:iron_sword", "手里换成面包后");
            npc.discard();
            context.succeed();
        });
    }

    private static Mob npc(GameTestHelper context) {
        Mob npc = context.spawn(EntityTypes.VILLAGER, 2, 1, 2);
        npc.setNoAi(true /* noAi */);
        npc.setNoGravity(true /* noGravity */);
        return npc;
    }

    private static CompoundTag save(LivingEntity npc) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, npc.registryAccess());
        npc.saveWithoutId(output);
        return output.buildResult();
    }

    private static void dress(LivingEntity npc) {
        NpcEquipment.wear(npc, ContainerItems.create(PACK));
        NpcEquipment.wear(npc, WearableItems.create(CAPE));
        ItemStack swordCase = AccessoryItems.create(AccessoryFixtures.SWORD_CASE);
        AccessoryItems.setContents(swordCase, List.of(new ItemStack(Items.IRON_SWORD), ItemStack.EMPTY),
                npc.registryAccess());
        NpcEquipment.wear(npc, swordCase);
    }

    private static List<String> types(NpcAppearance appearance) {
        return appearance.models().stream().map(WornModel::getItemType).toList();
    }

    private static String shownSword(LivingEntity npc) {
        return NpcEquipment.appearance(npc).models().getLast().getShownItems(0);
    }

    private static void refused(GameTestHelper context, Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        context.fail(message);
    }
}
