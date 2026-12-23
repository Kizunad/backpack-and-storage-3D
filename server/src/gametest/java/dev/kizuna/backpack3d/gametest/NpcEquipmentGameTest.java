package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.api.NpcAppearance;
import dev.kizuna.backpack3d.api.NpcEquipment;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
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

        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, npc.registryAccess());
        npc.saveWithoutId(output);
        npc.discard();
        var input = TagValueInput.create(ProblemReporter.DISCARDING, context.getLevel().registryAccess(),
                output.buildResult());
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
