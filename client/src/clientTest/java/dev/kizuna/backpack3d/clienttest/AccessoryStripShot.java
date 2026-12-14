package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.api.AccessoryAppearance;
import dev.kizuna.backpack3d.api.WornAccessories;
import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.client.ClientModule;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;

/**
 * 三维页人物脚下的挂件条：身上挂着剑匣、背上的弓、工具套和食物囊，截一张收起的、一张展开工具套的、
 * 一张展开食物囊的。再从工具套取回一格到物品栏，确认快照跟着变，切回工具套截取回后的一张。
 * 最后关掉界面，第三人称截身上挂件的背面、左后 45°、右侧面、正面、走路中、蹲下，
 * 再把剑匣换空截一张背面，看剑柄随可见段消失。
 */
public final class AccessoryStripShot implements FabricClientGameTest {
    private static final Identifier SWORD_CASE = Identifier.fromNamespaceAndPath("bs3d_client_test", "sword_case");
    private static final Identifier TOOL_ROLL = Identifier.fromNamespaceAndPath("bs3d_client_test", "tool_roll");
    private static final Identifier FOOD_POUCH = Identifier.fromNamespaceAndPath("bs3d_client_test", "food_pouch");
    private static final int SETTLE_TICKS = 20;
    private static final int BREAD = 5;
    private static final int APPLES = 3;
    private static final int WALK_TICKS = 8;
    // 缩小视角让人物占满画面高度的六成左右，看得清挂件。
    private static final int SHOT_FOV = 40;
    private static final float SHOT_PITCH = 8;
    // 人朝南（偏航 0）。第三人称背后镜头在视线反方向，所以镜头偏航就是「从哪一侧看」：
    // 0 从正后方，45 从左后方（人物左侧是东），-90 从右侧。
    private static final float FACING = 0;
    private static final float BACK = 0;
    private static final float LEFT_REAR = 45;
    private static final float RIGHT_SIDE = -90;
    private final int[] previousFov = new int[1];

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"accessory".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        // 剑匣夹具的可见段：第一格有剑才画剑柄。真实挂件由各自附属在服务端登记。
        AccessoryAppearance.register(SWORD_CASE,
                contents -> contents.getFirst().isEmpty() ? List.of("case") : List.of("case", "hilt"));
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamemode survival @a");
            context.waitFor(client -> module().ready());
            // 先空身打开一次三维页，留一张人物预览作对照；穿上挂件后预览里要多出挂件的像素。
            // 药水先拿到手上：对照和穿上后手里是同一件，人物区域只差挂件。
            host.runOnServer(AccessoryStripShot::givePotion);
            context.waitFor(client -> !client.player.getMainHandItem().isEmpty());
            context.runOnClient(client -> module().open());
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen);
            context.waitTicks(SETTLE_TICKS);
            Path bare = context.takeScreenshot("volume-preview-bare");
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).onClose());
            context.waitFor(client -> client.gui.screen() == null);
            host.runOnServer(AccessoryStripShot::wear);
            context.runOnClient(client -> module().open());
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen
                    && module().state().getAccessoriesCount() == 4);
            context.waitTicks(SETTLE_TICKS);
            Path worn = context.takeScreenshot("volume-accessory-strip-closed");
            int changed = PreviewPixels.changedInFigure(bare, worn);
            if (changed < PreviewPixels.MIN_ACCESSORY_PIXELS) {
                throw new AssertionError("三维页人物预览穿上挂件前后人物区域只变了 " + changed + " 个像素，预览没有画挂件");
            }
            System.out.println("BS3D_PREVIEW_ACCESSORY_PIXELS " + changed);

            String roll = accessoryId(context, TOOL_ROLL);
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).openAccessory(roll));
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("volume-accessory-strip");

            String pouch = accessoryId(context, FOOD_POUCH);
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).openAccessory(pouch));
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("volume-accessory-strip-pouch");

            // 取回物品栏走正式的快捷格来源请求，服务端判定后快照里的那一格变空。
            long revision = context.computeOnClient(client -> module().state().getRevision());
            context.runOnClient(client -> module().takeQuick(
                    dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef.newBuilder()
                            .setAccessory(roll).setSlot(0).build()));
            context.waitFor(client -> module().state().getRevision() > revision && !module().busy());
            boolean emptied = context.computeOnClient(client -> module().state().getAccessoriesList().stream()
                    .filter(accessory -> accessory.getId().equals(roll))
                    .findFirst().orElseThrow()
                    .getSlots(0).getStackNbt().isEmpty()
                    && client.player.getInventory().contains(new ItemStack(Items.IRON_PICKAXE)));
            if (!emptied) {
                throw new AssertionError("从挂件条取回物品栏后，工具套第一格没有变空或物品栏里没有镐");
            }
            // 截图前切回工具套，画面上才看得到空出来的第一格。
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).openAccessory(roll));
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("volume-accessory-strip-taken");
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).onClose());
            context.waitFor(client -> client.gui.screen() == null);

            // 身上的挂件：人朝南站定，第三人称镜头绕着拍正背面、左后 45°、右侧面，再拍走路中和蹲下。
            // 剑匣右肩斜到左腰、弓左肩斜到右腰，交叉成 X；剑匣里有剑时右肩后露出剑柄。
            host.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 0");
            context.runOnClient(client -> {
                previousFov[0] = client.options.fov().get();
                client.options.fov().set(SHOT_FOV);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            context.waitTicks(SETTLE_TICKS);
            shoot(context, BACK, "worn-accessories-back");
            shoot(context, LEFT_REAR, "worn-accessories-left-rear");
            shoot(context, RIGHT_SIDE, "worn-accessories-right");
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            shoot(context, BACK, "worn-accessories-front");
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));

            // 走路中：朝南往前走几刻，挂件跟着躯干晃；从左后方拍。
            pose(context, FACING);
            context.runOnClient(client -> client.options.keyUp.setDown(true));
            context.waitTicks(WALK_TICKS);
            shoot(context, LEFT_REAR, "worn-accessories-walk");
            context.runOnClient(client -> client.options.keyUp.setDown(false));
            context.waitTicks(SETTLE_TICKS);

            // 蹲下：躯干前倾，挂件跟着骨一起倾。
            context.runOnClient(client -> {
                client.options.keyShift.setDown(true);
                client.player.setShiftKeyDown(true);
            });
            context.waitTicks(SETTLE_TICKS);
            shoot(context, LEFT_REAR, "worn-accessories-crouch");
            context.runOnClient(client -> {
                client.options.keyShift.setDown(false);
                client.player.setShiftKeyDown(false);
            });
            context.waitTicks(SETTLE_TICKS);

            // 把剑匣两把剑都换走：服务端可见段只剩匣身，旁观者那边剑柄跟着消失。
            String swords = accessoryId(context, SWORD_CASE);
            host.runOnServer(server -> emptySwordCase(server, swords));
            context.waitFor(client -> module().state().getAccessoriesList().stream()
                    .filter(accessory -> accessory.getId().equals(swords))
                    .allMatch(accessory -> accessory.getSlotsList().stream()
                            .allMatch(slot -> slot.getStackNbt().isEmpty())));
            context.waitTicks(SETTLE_TICKS);
            shoot(context, BACK, "worn-accessories-empty-case");
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.options.fov().set(previousFov[0]);
            });
        }
        System.out.println("BS3D_ACCESSORY_STRIP_OK");
    }

    /**
     * 镜头转到 cameraYaw 截一张，人物的头和躯干仍朝 FACING：第三人称镜头跟视线偏航走，躯干和头另设，
     * 原版站立时躯干最多落后视线 75°，不另设就拍不到正侧面。设完立刻截，中间不过刻。
     */
    private static void shoot(ClientGameTestContext context, float cameraYaw, String name) {
        context.runOnClient(client -> {
            var player = client.player;
            player.setYRot(cameraYaw);
            player.yRotO = cameraYaw;
            player.setXRot(SHOT_PITCH);
            player.xRotO = SHOT_PITCH;
            player.setYHeadRot(FACING);
            player.yHeadRotO = FACING;
            player.setYBodyRot(FACING);
            player.yBodyRotO = FACING;
        });
        context.takeScreenshot(name);
    }

    private static void pose(ClientGameTestContext context, float yaw) {
        context.runOnClient(client -> {
            client.player.setYRot(yaw);
            client.player.yRotO = yaw;
            client.player.setXRot(0);
        });
    }

    private static String accessoryId(ClientGameTestContext context, Identifier type) {
        return context.computeOnClient(client -> module().state().getAccessoriesList().stream()
                .filter(accessory -> accessory.getItemType().equals(type.toString()))
                .findFirst()
                .orElseThrow()
                .getId());
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static void wear(MinecraftServer server) {
        // 穿戴是前置状态，直接写存档；取回走正式请求。
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        HolderLookup.Provider registries = player.registryAccess();
        ItemStack swords = AccessoryItems.create(SWORD_CASE);
        AccessoryItems.setContents(swords, List.of(new ItemStack(Items.IRON_SWORD), new ItemStack(Items.DIAMOND_SWORD)),
                registries);
        ItemStack tools = AccessoryItems.create(TOOL_ROLL);
        AccessoryItems.setContents(tools, List.of(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.STONE_AXE),
                ItemStack.EMPTY, new ItemStack(Items.WOODEN_HOE), new ItemStack(Items.SHEARS)), registries);
        ItemStack food = AccessoryItems.create(FOOD_POUCH);
        AccessoryItems.setContents(food, List.of(new ItemStack(Items.BREAD, BREAD), new ItemStack(Items.APPLE, APPLES),
                ItemStack.EMPTY), registries);
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .addWornAccessories(worn(swords, AccessoryLayers.BACK_RIGHT, registries))
                .addWornAccessories(sling(new ItemStack(Items.BOW), AccessoryLayers.BACK_LEFT, registries))
                .addWornAccessories(worn(tools, AccessoryLayers.RIGHT_THIGH, registries))
                .addWornAccessories(worn(food, AccessoryLayers.LEFT_HIP, registries))
                .build());
        // 药匣不挂：截图里只有四件，另一件的位置空着。
    }

    private static void givePotion(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.getInventory().add(PotionContents.createItemStack(Items.POTION, Potions.HEALING));
    }

    private static void emptySwordCase(MinecraftServer server, String swords) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        for (var slot : WornAccessories.slots(player)) {
            if (slot.accessoryId().equals(swords) && !slot.stack().isEmpty()
                    && !WornAccessories.replace(player, swords, slot.index(), slot.stack(), ItemStack.EMPTY)) {
                throw new AssertionError("剑匣第 " + slot.index() + " 格换不空");
            }
        }
    }

    private static WornAccessory worn(ItemStack stack, String layer, HolderLookup.Provider registries) {
        return WornAccessory.newBuilder()
                .setId(AccessoryItems.identity(stack))
                .setStackNbt(StackCodec.encode(stack, registries))
                .setLayer(layer)
                .setBaseSize(Volumes.UNIT)
                .build();
    }

    private static WornAccessory sling(ItemStack stack, String layer, HolderLookup.Provider registries) {
        return WornAccessory.newBuilder()
                .setId(UUID.randomUUID().toString())
                .setStackNbt(StackCodec.encode(stack, registries))
                .setLayer(layer)
                .setBaseSize(Volumes.UNIT)
                .build();
    }
}
