package dev.kizuna.backpack3d.clienttest;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Container;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.client.ClientModule;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;

/**
 * 身上的包跟着界面开合的实拍（V012-BS3D-WORLD-LID）：每刻存一张图，拼 mp4 用。
 * 一、本人第三人称：布挎包、牛皮背囊、竹背篓各穿一件，镜头按 opus-medical 的机位（挎包从挂包侧斜前方、背囊从背后斜侧，包约占半高），
 * 合着 → 走正式的 bs3d:lid 请求开盖 → 停住 → 全部合上。竹背篓主线模型没有开合片段，应当一直不动。
 * 二、两名玩家：服务端放进一名不带客户端的玩家甲，穿布挎包；甲的开合直接写服务端记录（他没有界面可开），
 * 本人（乙）第一人称看过去，画面里的盖子是乙的客户端按服务端发来的外观画的。
 */
public final class LidShot implements FabricClientGameTest {
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int SETTLE_TICKS = 20;
    // 合着、开着停住、合上之后各拍多少刻。
    private static final int BEFORE_TICKS = 12;
    private static final int HELD_TICKS = 30;
    private static final int AFTER_TICKS = 20;
    private static final float FACING = 0;
    private static final int CLOSE_FOV = 40;
    private static final int VIEWER_FOV = 50;
    private static final List<Shot> SHOTS = List.of(
            // 布挎包斜挎垂在人物左胯前：从左前斜看。
            new Shot("bu_kua_bao", Mount.TORSO_FRONT, 0.22, 0.8, 0.12, 1.4, 1.25, 1.3),
            // 背囊从背后左斜侧。
            new Shot("niu_pi_bei_nang", Mount.TORSO_BACK, 0, 1.3, -0.25, 1.45, 1.75, -2.2),
            new Shot("zhu_bei_lou", Mount.TORSO_BACK, 0, 1.2, -0.3, 1.25, 1.5, -2.0),
            // 竹书箱顶篷高过头顶，镜头退远：开盖时篷的前沿抬起、整片往后掀，灯竖直垂着。山货背篓敞口，没有开合片段，应当一直不动。
            new Shot("zhu_shu_xiang", Mount.TORSO_BACK, 0, 1.75, -0.2, 2.5, 2.2, -3.5),
            new Shot("bei_lou", Mount.TORSO_BACK, 0, 1.2, -0.3, 1.25, 1.5, -2.0));
    /** 点了名就只拍这几件，两名玩家那段也不拍；空着全拍。 */
    private static final List<String> ONLY =
            Stream.of(System.getProperty("bs3d.lidshots", "").split(",")).filter(id -> !id.isBlank()).toList();
    // 甲站在乙正前方，脸朝乙偏一点，让左胯前的挎包露出来。
    private static final double JIA_AHEAD = 2.6;
    private static final double JIA_ASIDE = 0.3;
    private static final float JIA_YAW = 205;
    private static final double JIA_WAIST = 0.9;
    private static final double EYE = 1.62;

    /** 看的点 (x, y, z) 与镜头 (cx, cy, cz)，都相对脚底、人物朝南（x 正 = 人物左手边，z 正 = 前方）。 */
    private record Shot(String id, Mount mount, double x, double y, double z, double cx, double cy, double cz) {
        Identifier type() {
            return Identifier.fromNamespaceAndPath("bs3d", id);
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"lid".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        Path shots = FabricLoader.getInstance().getGameDir().resolve("screenshots");
        try {
            Files.createDirectories(shots);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        int frames = 0;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamerule doDaylightCycle false");
            host.runCommand("gamemode survival @a");
            host.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 0");
            context.runOnClient(client -> hud(client, false));
            context.waitFor(client -> module().ready());
            for (Shot shot : SHOTS) {
                if (!ONLY.isEmpty() && !ONLY.contains(shot.id())) {
                    continue;
                }
                host.runOnServer(server -> wearOnly(server, shot));
                context.waitFor(client -> worn(shot) != null);
                context.runOnClient(client -> frame(client, shot));
                context.waitTicks(SETTLE_TICKS);
                String name = "self-" + shot.id();
                frames += film(context, shots, name, BEFORE_TICKS);
                context.runOnClient(client -> module().lid(worn(shot).getId(), true));
                frames += film(context, shots, name, HELD_TICKS, BEFORE_TICKS);
                context.runOnClient(client -> module().lid("", false));
                frames += film(context, shots, name, AFTER_TICKS, BEFORE_TICKS + HELD_TICKS);
                context.runOnClient(client -> CloseCamera.pose = null);
            }
            host.runOnServer(LidShot::strip);
            if (!ONLY.isEmpty()) {
                // 点名补拍：末尾把这几件放进快捷栏，拍一张看图标，不拍两名玩家那段。
                host.runOnServer(LidShot::hotbar);
                context.runOnClient(client -> {
                    client.options.setCameraType(CameraType.FIRST_PERSON);
                    hud(client, true);
                });
                context.waitFor(client -> !client.player.getInventory().getItem(ONLY.size() - 1).isEmpty());
                context.waitTicks(SETTLE_TICKS);
                frames += film(context, shots, "icons", 1);
                Path icons = shots.resolve("icons-000.png");
                context.waitFor(client -> Files.exists(icons));
                watchdog();
                System.out.println("BS3D_LID_SHOTS_OK frames=" + frames);
                return;
            }

            // 两名玩家：乙（本机）第一人称看甲开包。
            UUID jia = host.computeOnServer(LidShot::placeJia);
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.options.fov().set(VIEWER_FOV);
                var player = client.player;
                float yaw = (float) Math.toDegrees(Math.atan2(-JIA_ASIDE, JIA_AHEAD));
                float pitch = (float) Math.toDegrees(Math.atan2(EYE - JIA_WAIST, Math.hypot(JIA_AHEAD, JIA_ASIDE)));
                player.setYRot(yaw);
                player.yRotO = yaw;
                player.setYHeadRot(yaw);
                player.yHeadRotO = yaw;
                player.setXRot(pitch);
                player.xRotO = pitch;
            });
            context.waitFor(client -> client.level.getPlayerByUUID(jia) != null);
            context.waitTicks(SETTLE_TICKS);
            frames += film(context, shots, "pair", BEFORE_TICKS);
            host.runOnServer(server -> jiaLid(server, jia, true));
            frames += film(context, shots, "pair", HELD_TICKS, BEFORE_TICKS);
            host.runOnServer(server -> jiaLid(server, jia, false));
            frames += film(context, shots, "pair", AFTER_TICKS, BEFORE_TICKS + HELD_TICKS);
            // 甲走正式断线（广播离开、移出名单），不只从名单里摘掉；再等客户端看不见他、最后几张图落盘。
            host.runOnServer(server -> server.getPlayerList().getPlayer(jia).connection.disconnect(Component.literal("Jia")));
            context.waitFor(client -> client.level.getPlayerByUUID(jia) == null);
            Path last = shots.resolve(String.format(Locale.ROOT, "pair-%03d.png", BEFORE_TICKS + HELD_TICKS + AFTER_TICKS - 1));
            context.waitFor(client -> Files.exists(last));
            context.runOnClient(client -> hud(client, true));
            watchdog();
        }
        System.out.println("BS3D_LID_SHOTS_OK frames=" + frames);
    }

    /** 关世界卡住时（12-22 那次卡了一小时）把各线程的栈打进日志再退出，别占着队列槽。 */
    private static void watchdog() {
        Thread dog = new Thread(() -> {
            try {
                Thread.sleep(120_000);
            } catch (InterruptedException error) {
                return;
            }
            System.out.println("BS3D_LID_SHOTS_HANG 关世界两分钟没结束，各线程：");
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                System.out.println("-- " + thread.getName() + " " + thread.getState());
                for (StackTraceElement frame : stack) {
                    System.out.println("    at " + frame);
                }
            });
            System.out.flush();
            Runtime.getRuntime().halt(3);
        }, "bs3d-lid-shots-watchdog");
        dog.setDaemon(true);
        dog.start();
    }

    private static int film(ClientGameTestContext context, Path shots, String name, int ticks) {
        return film(context, shots, name, ticks, 0);
    }

    /** 每刻一张：先走一刻，再在客户端线程按固定尺寸重画存图，相邻两张就是相邻两刻。 */
    private static int film(ClientGameTestContext context, Path shots, String name, int ticks, int first) {
        for (int index = 0; index < ticks; index++) {
            context.waitTicks(1);
            Path path = shots.resolve(String.format(Locale.ROOT, "%s-%03d.png", name, first + index));
            context.runOnClient(client -> capture(client, path));
        }
        return ticks;
    }

    private static void capture(Minecraft client, Path path) {
        var renderer = client.gameRenderer;
        var window = client.getWindow();
        int shownWidth = window.getWidth();
        int shownHeight = window.getHeight();
        var target = renderer.mainRenderTarget();
        try {
            window.setWidth(WIDTH);
            window.setHeight(HEIGHT);
            target.resize(WIDTH, HEIGHT);
            renderer.update(DeltaTracker.ONE);
            renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
            renderer.render(DeltaTracker.ONE, true /* renderLevel */);
            RenderSystem.getDevice().createCommandEncoder().submit();
            Screenshot.takeScreenshot(target, image -> {
                try (image) {
                    image.writeToFile(path);
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        } finally {
            window.setWidth(shownWidth);
            window.setHeight(shownHeight);
            target.resize(shownWidth, shownHeight);
        }
    }

    /** 人物朝南站定，镜头由 CloseCameraMixin 摆到 shot 给的位置对着包。 */
    private static void frame(Minecraft client, Shot shot) {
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
        double dx = shot.x() - shot.cx();
        double dy = shot.y() - shot.cy();
        double dz = shot.z() - shot.cz();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        CloseCamera.pose = new CloseCamera.Pose(
                player.getX() + shot.cx(), player.getY() + shot.cy(), player.getZ() + shot.cz(), yaw, pitch);
    }

    private static Container worn(Shot shot) {
        return module().state().getContainersList().stream()
                .filter(container -> container.getWorn() && container.getItemType().equals(shot.type().toString()))
                .findFirst()
                .orElse(null);
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static void hud(Minecraft client, boolean shown) {
        if (client.gui.hud.isHidden() == shown) {
            client.gui.hud.toggle();
        }
    }

    private static WornContainer wornContainer(ItemStack stack, Mount mount, ServerPlayer player) {
        return WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(stack, player.registryAccess()))
                .setMount(mount)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(mount))
                .build();
    }

    private static void wearOnly(MinecraftServer server, Shot shot) {
        // 穿戴是前置状态，直接写存档：每次只穿这一件。开盖走正式请求。
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn()
                .addWorn(wornContainer(ContainerItems.create(shot.type()), shot.mount(), player))
                .build());
    }

    private static void hotbar(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        for (int slot = 0; slot < ONLY.size(); slot++) {
            player.getInventory().setItem(slot, ContainerItems.create(Identifier.fromNamespaceAndPath("bs3d", ONLY.get(slot))));
        }
    }

    private static void strip(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn()
                .build());
    }

    /** 放进一名没有客户端的玩家甲，站在乙前方、穿布挎包；返回他的 UUID。 */
    private static UUID placeJia(MinecraftServer server) {
        ServerPlayer yi = server.getPlayerList().getPlayers().getFirst();
        var level = yi.level();
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "Jia"), false);
        var jia = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, jia, cookie);
        double x = yi.getX() + JIA_ASIDE;
        double z = yi.getZ() + JIA_AHEAD;
        jia.snapTo(x, yi.getY(), z, JIA_YAW, 0);
        jia.setYHeadRot(JIA_YAW);
        jia.setYBodyRot(JIA_YAW);
        var storage = (PlayerStorage) jia;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .addWorn(wornContainer(ContainerItems.create(SHOTS.getFirst().type()), Mount.TORSO_FRONT, jia))
                .build());
        return jia.getUUID();
    }

    /** 甲没有界面可开，直接写服务端的开盖记录（和 bs3d:lid 请求写的是同一处）。 */
    private static void jiaLid(MinecraftServer server, UUID id, boolean open) {
        ServerPlayer jia = server.getPlayerList().getPlayer(id);
        var worn = ((PlayerStorage) jia).bs3d$getInventory().getWorn(0);
        String container = ContainerItems.identity(StackCodec.decode(worn.getStackNbt(), jia.registryAccess()));
        try {
            Class<?> lids = Class.forName("dev.kizuna.backpack3d.server.OpenLids");
            Method apply = lids.getDeclaredMethod("apply", UUID.class, String.class, boolean.class, Set.class);
            apply.setAccessible(true);
            apply.invoke(null, id, open ? container : "", open, Set.of(container));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("写不进甲的开盖记录", error);
        }
    }
}
