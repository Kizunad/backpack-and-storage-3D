package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.TransferService;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 直挂物在身上画专用的物品定义：铁矛备了一份立体的 bs3d_worn，弓没备。
 * 背上的铁矛该是立体的，物品栏和旁边展示框里的铁矛仍是平面图标，弓照旧。
 */
public final class WornModelShot implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 20;
    private static final int SHOT_FOV = 50;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"worn-model".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamemode survival @a");
            host.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 0");
            // 人朝南站，展示框挂在他左前方，正对背后的镜头；物品栏第五格放一支同样的矛。
            host.runCommand("execute at @a run fill ~2 ~ ~2 ~2 ~1 ~2 minecraft:stone");
            host.runCommand("execute at @a run summon minecraft:item_frame ~2 ~1 ~1 {Facing:2b,Item:{id:\"minecraft:iron_spear\",count:1}}");
            host.runCommand("item replace entity @a hotbar.4 with minecraft:iron_spear");
            host.runOnServer(WornModelShot::wear);
            context.runOnClient(client -> {
                client.options.fov().set(SHOT_FOV);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            context.waitTicks(SETTLE_TICKS);
            AccessoryStripShot.shoot(context, 0, "worn-model-back");
            AccessoryStripShot.shoot(context, 45, "worn-model-left-rear");
            AccessoryStripShot.shoot(context, -45, "worn-model-right-rear");
            AccessoryStripShot.shoot(context, -90, "worn-model-right");
            context.waitTicks(SETTLE_TICKS);
        }
    }

    private static void wear(MinecraftServer server) {
        var player = server.getPlayerList().getPlayers().getFirst();
        var storage = (PlayerStorage) player;
        var data = storage.bs3d$getInventory();
        storage.bs3d$setInventory(data.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(data.getRevision() + 1)
                .addWornAccessories(AccessoryStripShot.sling(
                        new ItemStack(Items.IRON_SPEAR), AccessoryLayers.BACK_LONG, player.registryAccess()))
                .addWornAccessories(AccessoryStripShot.sling(
                        new ItemStack(Items.BOW), AccessoryLayers.BACK_LEFT, player.registryAccess()))
                .build());
    }
}
