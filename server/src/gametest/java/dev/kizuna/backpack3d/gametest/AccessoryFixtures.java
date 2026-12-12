package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.server.PlayerAccount;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.service.TransferService;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 挂件两组验收共用的夹具：生存玩家、正式转移入口、读挂件格。 */
final class AccessoryFixtures {
    static final Identifier TOOL_ROLL = Identifier.fromNamespaceAndPath("bs3d_gametest", "tool_roll");
    static final Identifier FOOD_POUCH = Identifier.fromNamespaceAndPath("bs3d_gametest", "food_pouch");
    static final Identifier SWORD_CASE = Identifier.fromNamespaceAndPath("bs3d_gametest", "sword_case");
    static final String TOOL_LAYER = "acc_right_thigh";
    static final String FOOD_LAYER = "acc_left_hip";
    static final String SWORD_LAYER = "acc_back_right";
    static final String BOW_LAYER = "acc_back_left";
    static final int PICKAXE_SLOT = 0;
    static final int AXE_SLOT = 1;
    static final int SHOVEL_SLOT = 2;
    static final int HOE_SLOT = 3;
    static final int SHEARS_SLOT = 4;
    // 往原版背包里放来源物品的槽，避开快捷栏选中格 0。
    static final int SOURCE_SLOT = 9;
    private static final int FLOOR_SIDE = 8;
    static final BlockPos STAND = new BlockPos(3, 1, 3);

    private AccessoryFixtures() {}

    static ServerPlayer player(GameTestHelper context) {
        // 原版测试玩家是创造模式，创造模式挖掘不掉耐久、拉弓不耗箭；这里一律改成生存。
        for (int x = 0; x < FLOOR_SIDE; x++) {
            for (int z = 0; z < FLOOR_SIDE; z++) {
                context.setBlock(x, 0, z, Blocks.STONE);
            }
        }
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        player.setGameMode(GameType.SURVIVAL);
        Vec3 feet = context.absoluteVec(Vec3.atBottomCenterOf(STAND));
        player.snapTo(feet.x, feet.y, feet.z, 0, 0);
        return player;
    }

    static PlayerStorage storage(ServerPlayer player) {
        return (PlayerStorage) player;
    }

    static SavedInventory data(ServerPlayer player) {
        return storage(player).bs3d$getInventory();
    }

    static ItemStack accessory(ServerPlayer player, Identifier type, List<ItemStack> contents) {
        ItemStack stack = AccessoryItems.create(type);
        AccessoryItems.setContents(stack, contents, player.registryAccess());
        return stack;
    }

    static TransferService service() {
        return new TransferService(stack -> VolumeServer.RULES.material(stack).size());
    }

    static void commit(ServerPlayer player, MoveRequest request) {
        try {
            service().commit(new PlayerAccount(player), request);
        } catch (IOException failure) {
            throw new IllegalStateException("BS3D 保存失败", failure);
        }
    }

    static MoveRequest.Builder request(ServerPlayer player) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(data(player).getRevision());
    }

    /** 工具套五格的内容，后三格空着。 */
    static List<ItemStack> tools(ItemStack pickaxe) {
        return tools(pickaxe, ItemStack.EMPTY);
    }

    static List<ItemStack> tools(ItemStack pickaxe, ItemStack axe) {
        return List.of(pickaxe, axe, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
    }

    /** 把原版槽里的物品穿到指定挂件层，走正式转移。 */
    static void wearFromSlot(ServerPlayer player, int slot, String layer) {
        ItemStack stack = player.getInventory().getItem(slot);
        commit(player, request(player)
                .setPlayerSlot(slot)
                .setStackFingerprint(StackCodec.fingerprint(stack, player.registryAccess()))
                .setTarget(Volumes.WORN)
                .setWornTarget(Placement.newBuilder().setWearableLayer(layer))
                .build());
    }

    /** 把挂件放进原版槽再穿上；返回挂件实例 ID。 */
    static String wear(ServerPlayer player, ItemStack accessory, String layer) {
        player.getInventory().setItem(SOURCE_SLOT, accessory.copy());
        wearFromSlot(player, SOURCE_SLOT, layer);
        return worn(player, layer).getId();
    }

    static WornAccessory worn(ServerPlayer player, String layer) {
        return data(player).getWornAccessoriesList().stream()
                .filter(worn -> worn.getLayer().equals(layer))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("身上没有挂件层 " + layer));
    }

    static ItemStack wornStack(ServerPlayer player, String layer) {
        return StackCodec.decode(worn(player, layer).getStackNbt(), player.registryAccess());
    }

    /** 身上某件登记挂件某一格的真实内容。 */
    static ItemStack slot(ServerPlayer player, String layer, int slot) {
        return AccessoryItems.contents(wornStack(player, layer), player.registryAccess()).get(slot);
    }

    static QuickSlotRef ref(String accessory, int slot) {
        return QuickSlotRef.newBuilder().setAccessory(accessory).setSlot(slot).build();
    }

    static void remove(GameTestHelper context, ServerPlayer player) {
        context.getLevel().getServer().getPlayerList().remove(player);
    }
}
