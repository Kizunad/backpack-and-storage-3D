package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 新背包当批的实拍：每种单独穿上，第三人称拍背面、左后 45°、右侧、正面、走路中、蹲下；小件再拉近拍一张特写
 * （玩家仍是镜头实体，第三人称；CloseCameraMixin 把镜头挪到给定位置对着那件东西）。
 * 再把它们放进物品栏拍 2D 图标（旧 10 种另拍一张物品栏），拿一件在手上拍第三人称正面和第一人称，最后扔在地上拍掉落物。
 * 只有穿在身上画 3D，其余都是 2D 图标（照原版盔甲）。
 */
public final class BagShot implements FabricClientGameTest {
    // 第五批 10 种（食盒、竹提箱不能穿：mount 为 null，只进物品栏、手持、掉落），加上 orch 12-17 让顺手改的三种
    // （铁箍背箱换深褐漆暗铜箍，竹背篓、背式药箱贴图纹路放粗放少）。
    // 特写镜头：看的点和镜头相对脚底的位置（米；x 正 = 人物左手边，z 正 = 人物前方）。
    private static final List<Bag> BAGS = List.of(
            new Bag("cao_bei_nang", Mount.TORSO_BACK), new Bag("zhai_bei_nang", Mount.TORSO_BACK),
            new Bag("liang_dai", Mount.TORSO_BACK), new Bag("pi_wei_qun", Mount.TORSO_FRONT),
            new Bag("po_bu_dai", Mount.TORSO_FRONT, new Close(0.36, 0.6, 0.02, 1.2, 0.85, 0.45)),
            new Bag("huo_lian_dai", Mount.WAIST_LEFT_FRONT, new Close(0.3, 0.6, 0.15, 1.0, 0.8, 0.85)),
            new Bag("zhen_xian_bao", Mount.WAIST_LEFT_BACK, new Close(0.3, 0.6, -0.15, 1.0, 0.8, -0.85)),
            new Bag("pi_yao_nang", Mount.WAIST_RIGHT_FRONT, new Close(-0.3, 0.6, 0.15, -1.0, 0.8, 0.85)),
            new Bag("shi_he", null), new Bag("ti_xiang", null),
            new Bag("tie_gu_bei_xiang", Mount.TORSO_BACK), new Bag("zhu_bei_lou", Mount.TORSO_BACK),
            new Bag("yao_xiang", Mount.TORSO_BACK));
    // 旧 10 种：物品栏里另拍一张，看换成 2D 图标后的样子。
    private static final List<String> OLD_ALL = List.of("gu_jia_bei_lou", "xiu_kuang_bei_jia", "za_pi_xing_nang",
            "pi_nang_xiong_gua", "herb_pouch", "ore_sack", "water_skin", "moisture_guard", "coin_box",
            "ku_teng_yao_dai");
    // 新旧同框：旧 10 种里位置相近的各一件，挂点和对应的新包一样，同镜头只拍背后、左后。
    private static final List<Bag> OLD = List.of(
            new Bag("gu_jia_bei_lou", Mount.TORSO_BACK), new Bag("xiu_kuang_bei_jia", Mount.TORSO_BACK),
            new Bag("za_pi_xing_nang", Mount.TORSO_BACK), new Bag("pi_nang_xiong_gua", Mount.TORSO_FRONT),
            new Bag("herb_pouch", Mount.WAIST_LEFT_FRONT), new Bag("water_skin", Mount.WAIST_LEFT_BACK),
            new Bag("ku_teng_yao_dai", Mount.WAIST_RIGHT_FRONT));
    private static final int SETTLE_TICKS = 20;
    private static final int WALK_TICKS = 8;
    private static final int SHOT_FOV = 40;
    // 第三人称镜头对着眼睛，压低 17° 才能把脚也框进画面中央。
    private static final float SHOT_PITCH = 17;
    private static final float DROP_PITCH = 28;
    private static final float FACING = 0;
    private static final float BACK = 0;
    private static final float LEFT_REAR = 45;
    private static final float RIGHT_SIDE = -90;
    private static final float LEFT_SIDE = 90;
    private static final int CLOSE_FOV = 30;

    /** 特写：看的点 (x, y, z) 和镜头位置 (cx, cy, cz)，都相对脚底、按人物朝向算。 */
    private record Close(double x, double y, double z, double cx, double cy, double cz) {
    }

    private record Bag(String id, Mount mount, Close close) {
        Bag(String id, Mount mount) {
            this(id, mount, null);
        }

        Identifier type() {
            return Identifier.fromNamespaceAndPath("bs3d", id);
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"bags".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamerule doDaylightCycle false");
            host.runCommand("gamemode survival @a");
            host.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 0");
            int[] previousFov = new int[1];
            context.runOnClient(client -> {
                previousFov[0] = client.options.fov().get();
                client.options.fov().set(SHOT_FOV);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                // 关掉 HUD，快捷栏会挡住腰挂和腿。
                hud(client, false);
            });
            for (Bag bag : BAGS) {
                if (bag.mount() == null) {
                    continue;
                }
                host.runOnServer(server -> wearOnly(server, bag));
                context.waitTicks(SETTLE_TICKS);
                shoot(context, BACK, "bag-" + bag.id() + "-back");
                shoot(context, LEFT_REAR, "bag-" + bag.id() + "-left-rear");
                shoot(context, LEFT_SIDE, "bag-" + bag.id() + "-left");
                shoot(context, RIGHT_SIDE, "bag-" + bag.id() + "-right");
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
                shoot(context, BACK, "bag-" + bag.id() + "-front");
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                // 走路中：朝南走几刻，从左后方拍，看包随躯干晃、腿手不穿包。
                pose(context);
                context.runOnClient(client -> client.options.keyUp.setDown(true));
                context.waitTicks(WALK_TICKS);
                shoot(context, LEFT_SIDE, "bag-" + bag.id() + "-walk");
                context.runOnClient(client -> client.options.keyUp.setDown(false));
                context.waitTicks(SETTLE_TICKS);
                host.runCommand("execute as @a at @s run tp @s ~ ~ ~-1 0 0");
                context.runOnClient(client -> {
                    client.options.keyShift.setDown(true);
                    client.player.setShiftKeyDown(true);
                });
                context.waitTicks(SETTLE_TICKS);
                shoot(context, LEFT_SIDE, "bag-" + bag.id() + "-crouch");
                context.runOnClient(client -> {
                    client.options.keyShift.setDown(false);
                    client.player.setShiftKeyDown(false);
                });
                context.waitTicks(SETTLE_TICKS);
                if (bag.close() != null) {
                    closeUp(context, host, bag);
                }
            }
            for (Bag bag : OLD) {
                host.runOnServer(server -> wearOnly(server, bag));
                pose(context);
                context.waitTicks(SETTLE_TICKS);
                shoot(context, BACK, "old-" + bag.id() + "-back");
                shoot(context, LEFT_REAR, "old-" + bag.id() + "-left-rear");
            }
            host.runOnServer(BagShot::strip);

            // 物品栏：十三种放进前十三格（快捷栏九格、物品栏四格），打开原版物品栏，图标全是 2D。
            host.runOnServer(BagShot::giveAll);
            context.waitFor(client -> !client.player.getInventory().getItem(1).isEmpty());
            context.runOnClient(client -> {
                hud(client, true);
                client.gui.setScreen(new InventoryScreen(client.player));
            });
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("bags-inventory");
            context.runOnClient(client -> {
                client.gui.setScreen(null);
            });
            context.waitTicks(SETTLE_TICKS);
            // 旧 10 种的 2D 图标：先收起新的，放旧的拍一张，再放回新的。
            host.runOnServer(server -> give(server, OLD_ALL));
            context.waitTicks(SETTLE_TICKS);
            context.runOnClient(client -> client.gui.setScreen(new InventoryScreen(client.player)));
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("bags-inventory-old");
            context.runOnClient(client -> client.gui.setScreen(null));
            host.runOnServer(BagShot::giveAll);
            context.waitTicks(SETTLE_TICKS);

            // 手持：食盒（第 9 格，不能穿的那种）在手上，第三人称正面、第一人称。
            context.runOnClient(client -> client.player.getInventory().setSelectedSlot(8));
            context.waitTicks(SETTLE_TICKS);
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            shoot(context, BACK, "bags-held-third");
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("bags-held-first");

            // 掉落图不要快捷栏。
            context.runOnClient(client -> hud(client, false));
            // 掉落：十三种分三排扔在正前方三到五格的地上，低头 28° 看过去。
            host.runOnServer(BagShot::dropAll);
            context.runOnClient(client -> {
                client.player.setYRot(FACING);
                client.player.yRotO = FACING;
                client.player.setXRot(DROP_PITCH);
                client.player.xRotO = DROP_PITCH;
            });
            context.waitTicks(SETTLE_TICKS * 2);
            context.takeScreenshot("bags-dropped");
            context.runOnClient(client -> {
                client.options.fov().set(previousFov[0]);
                hud(client, true);
            });
        }
        System.out.println("BS3D_BAG_SHOTS_OK");
    }

    private static void hud(net.minecraft.client.Minecraft client, boolean shown) {
        // 26.2 起 F1 的开关在 Hud 上；隐藏时第一人称的手也不画，所以手持那两张要开着。
        if (client.gui.hud.isHidden() == shown) {
            client.gui.hud.toggle();
        }
    }

    private static void shoot(ClientGameTestContext context, float cameraYaw, String name) {
        // 镜头转到 cameraYaw，人物躯干和头仍朝 FACING；设完立刻截。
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

    private static void closeUp(ClientGameTestContext context, TestServerContext host, Bag bag) {
        // 第三人称镜头总对着眼睛，拉不近腰间；换别的实体当镜头又画不出本地玩家（LevelExtractor 跳过非镜头的 LocalPlayer）。
        // 所以镜头实体仍是玩家，由 CloseCameraMixin 把镜头位置和朝向改到包跟前。
        Close c = bag.close();
        double dx = c.x() - c.cx();
        double dy = c.y() - c.cy();
        double dz = c.z() - c.cz();
        // 人物朝南（+Z），左手边是 +X。
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        context.runOnClient(client -> {
            var player = client.player;
            player.setYRot(FACING);
            player.yRotO = FACING;
            player.setYHeadRot(FACING);
            player.yHeadRotO = FACING;
            player.setYBodyRot(FACING);
            player.yBodyRotO = FACING;
            player.setXRot(0);
            client.options.fov().set(CLOSE_FOV);
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            CloseCamera.pose = new CloseCamera.Pose(
                    player.getX() + c.cx(), player.getY() + c.cy(), player.getZ() + c.cz(), yaw, pitch);
        });
        context.waitTicks(2);
        context.takeScreenshot("bag-" + bag.id() + "-close");
        context.runOnClient(client -> {
            CloseCamera.pose = null;
            client.options.fov().set(SHOT_FOV);
        });
    }

    private static void pose(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.player.setYRot(FACING);
            client.player.yRotO = FACING;
            client.player.setXRot(0);
        });
    }

    private static void wearOnly(MinecraftServer server, Bag bag) {
        // 穿戴是前置状态，直接写存档：每次只穿这一件。
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var storage = (PlayerStorage) player;
        var worn = WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(bag.type()), player.registryAccess()))
                .setMount(bag.mount())
                .setWaistAngleDegrees(ContainerTree.defaultAngle(bag.mount()))
                .build();
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn()
                .addWorn(worn)
                .build());
    }

    private static void strip(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn()
                .build());
    }

    private static void giveAll(MinecraftServer server) {
        give(server, BAGS.stream().map(Bag::id).toList());
    }

    private static void give(MinecraftServer server, List<String> ids) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.getInventory().clearContent();
        for (int slot = 0; slot < ids.size(); slot++) {
            player.getInventory().setItem(slot,
                    ContainerItems.create(Identifier.fromNamespaceAndPath("bs3d", ids.get(slot))));
        }
    }

    private static void dropAll(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var level = player.level();
        for (int slot = 0; slot < BAGS.size(); slot++) {
            ItemStack stack = player.getInventory().removeItemNoUpdate(slot);
            // 五个一排，正前方三格起往远排。
            double x = player.getX() - 1.6 + (slot % 5) * 0.8;
            double z = player.getZ() + 3 + slot / 5;
            var entity = new ItemEntity(level, x, player.getY(), z, stack, 0, 0, 0);
            entity.setPickUpDelay(32767);
            level.addFreshEntity(entity);
        }
    }
}
