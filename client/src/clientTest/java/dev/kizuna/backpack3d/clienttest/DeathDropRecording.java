package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.InventoryAccess;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.world.GroundBagBlockEntity;
import dev.kizuna.inventoryui.client.ClientModule;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 死亡掉落录像：穿着两件装了东西的容器死在离出生点一段路的地方，重生后走回死亡点，看到地上的背包，
 * 右键打开取出一摞钻石，再空手潜行收回整包。逐步截图，由外部拼成 GIF。
 */
public final class DeathDropRecording implements FabricClientGameTest {
    private static final Identifier SACK = Identifier.fromNamespaceAndPath("bs3d", "ore_sack");
    private static final Identifier FRAME = Identifier.fromNamespaceAndPath("bs3d", "za_pi_xing_nang");
    // 死亡点离出生点的东向距离，单位为方块；够远才看得出「走回去」。
    private static final int DEATH_EAST_BLOCKS = 14;
    private static final int WALK_STEPS = 12;
    private static final int STEP_TICKS = 4;
    private static final int SETTLE_TICKS = 20;
    private static final int HOLD_TICKS = 30;
    // 走到背包前停下的距离，单位为方块，在 5 格交互距离以内。
    private static final double STOP_SHORT_BLOCKS = 2.5;
    private static final float LOOK_DOWN_DEGREES = 35;
    private static final double BLOCK_CENTER = 0.5;
    private static final int DIAMONDS = 5;
    private static final int APPLES = 3;
    private static final int IRON = 7;
    private int frame;

    @Override
    public void runTest(ClientGameTestContext context) {
        // 同一测试模组里有几段录像，各自的运行任务用 bs3d.clienttest 选一段。
        if (!"death".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            int surface = host.computeOnServer(
                    server -> server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0));
            Vec3 spawn = new Vec3(BLOCK_CENTER, surface, BLOCK_CENTER);
            Vec3 death = spawn.add(DEATH_EAST_BLOCKS, 0, 0);
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("difficulty peaceful");
            host.runCommand("gamerule keep_inventory false");
            host.runCommand("gamerule immediate_respawn false");
            host.runCommand("kill @e[type=!player]");
            host.runCommand("gamemode survival @a");
            host.runCommand(String.format(Locale.ROOT, "setworldspawn %d %d %d", 0, surface, 0));
            context.waitFor(client -> module().ready());

            teleport(host, death, -90, 15);
            host.runOnServer(DeathDropRecording::equip);
            context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            context.waitTicks(SETTLE_TICKS);
            shot(context, "worn");

            host.runCommand("kill @a");
            context.waitForScreen(DeathScreen.class);
            context.waitTicks(SETTLE_TICKS);
            shot(context, "death-screen");
            BlockPos bag = host.computeOnServer(server -> bagOf(server, BlockPos.containing(death), SACK));

            context.runOnClient(client -> client.player.respawn());
            context.waitFor(client -> client.gui.screen() == null && client.player != null && client.player.isAlive());
            context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            teleport(host, spawn, -90, LOOK_DOWN_DEGREES);
            context.waitTicks(SETTLE_TICKS);
            shot(context, "respawned");

            // 从北边走到包前、面朝南：另一件包落在西侧，不挡视线。
            Vec3 target = Vec3.atBottomCenterOf(bag).add(0, 0, -STOP_SHORT_BLOCKS);
            for (int step = 1; step <= WALK_STEPS; step++) {
                double progress = (double) step / WALK_STEPS;
                Vec3 at = spawn.add(target.subtract(spawn).scale(progress));
                Vec3 facing = Vec3.atBottomCenterOf(bag).subtract(at);
                float yaw = (float) Math.toDegrees(Math.atan2(-facing.x, facing.z));
                teleport(host, new Vec3(at.x, surface, at.z), yaw, LOOK_DOWN_DEGREES);
                context.waitTicks(STEP_TICKS);
                shot(context, "walk");
            }
            context.waitTicks(SETTLE_TICKS);
            shot(context, "arrived");

            String id = context.computeOnClient(client -> ((GroundBagBlockEntity) client.level.getBlockEntity(bag)).container());
            String access = host.computeOnServer(server -> {
                try {
                    var player = server.getPlayerList().getPlayers().getFirst();
                    dev.kizuna.backpack3d.server.GroundInventory.get(server).requireAccess(player, id);
                    return "ok";
                } catch (IllegalArgumentException denied) {
                    return denied.getMessage();
                }
            });
            System.out.println("BS3D_DEATH_RECORDING access=" + access);
            context.runOnClient(client -> use(client, bag));
            context.waitTicks(SETTLE_TICKS);
            shot(context, "after-use");
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen screen
                    && screen.openContainers().contains(id)
                    && module().state().getItemsList().stream().anyMatch(item -> item.getContainer().equals(id)));
            context.waitTicks(SETTLE_TICKS);
            shot(context, "opened");
            shot(context, "opened");

            String diamonds = context.computeOnClient(client -> module().state().getItemsList().stream()
                    .filter(item -> item.getContainer().equals(id) && module().stack(item.getId()).is(Items.DIAMOND))
                    .findFirst()
                    .map(item -> item.getId())
                    .orElse(""));
            if (!diamonds.isEmpty()) {
                long revision = context.computeOnClient(client -> module().state().getRevision());
                context.runOnClient(client -> module().withdraw(diamonds, Inventory.SLOT_OFFHAND));
                context.waitFor(client -> module().state().getRevision() > revision && !module().busy());
                context.waitTicks(SETTLE_TICKS);
                shot(context, "took-diamonds");
                shot(context, "took-diamonds");
            }
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).onClose());
            // 关页面后服务端才释放地面访问权；占着时收回会被拒绝。
            context.waitFor(client -> client.gui.screen() == null && module().state().getGroundRevisionsCount() == 0);
            context.waitTicks(SETTLE_TICKS);

            // 原版潜行右键时任一只手有东西就不交互方块：先把副手的钻石收进背包格，空着两手去收包。
            host.runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                ItemStack offhand = player.getOffhandItem().copy();
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.getInventory().add(offhand);
            });
            context.waitTicks(SETTLE_TICKS);
            context.runOnClient(client -> {
                sneak(client, true);
                use(client, bag);
            });
            context.waitFor(client -> !(client.level.getBlockEntity(bag) instanceof GroundBagBlockEntity)
                    && !client.player.getMainHandItem().isEmpty());
            context.runOnClient(client -> sneak(client, false));
            context.waitTicks(SETTLE_TICKS);
            shot(context, "picked-up");
            shot(context, "picked-up");
            ItemStack held = context.computeOnClient(client -> client.player.getMainHandItem().copy());
            if (ContainerItems.definition(held) == null || !ContainerItems.identity(held).equals(id)) {
                throw new AssertionError("收回的不是死亡时落下的背包：" + held);
            }
            for (int hold = 0; hold < 2; hold++) {
                context.waitTicks(HOLD_TICKS);
                shot(context, "end");
            }
        }
        System.out.println("BS3D_DEATH_RECORDING_OK frames=" + frame);
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static void equip(net.minecraft.server.MinecraftServer server) {
        // 穿戴是前置状态，直接写存档；放东西走正式的随身收纳接口。
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var registries = player.registryAccess();
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .addWorn(worn(SACK, Mount.WAIST_RIGHT_FRONT, registries))
                .addWorn(worn(FRAME, Mount.TORSO_BACK, registries))
                .build());
        try {
            for (ItemStack stack : new ItemStack[] {
                    new ItemStack(Items.DIAMOND, DIAMONDS), new ItemStack(Items.APPLE, APPLES),
                    new ItemStack(Items.IRON_INGOT, IRON)}) {
                if (!InventoryAccess.tryStoreCarried(player, stack)) {
                    throw new IllegalStateException("BS3D 收不下 " + stack);
                }
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static WornContainer worn(Identifier type, Mount mount, net.minecraft.core.HolderLookup.Provider registries) {
        return WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(type), registries))
                .setMount(mount)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(mount))
                .build();
    }

    private static BlockPos bagOf(net.minecraft.server.MinecraftServer server, BlockPos origin, Identifier type) {
        // 随身收纳腰挂优先，东西都在矿石袋里；录像打开的就是它。
        var level = server.overworld();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-2, -2, -2), origin.offset(2, 2, 2))) {
            if (level.getBlockEntity(pos) instanceof GroundBagBlockEntity bag && bag.itemType().equals(type.toString())) {
                return pos.immutable();
            }
        }
        throw new AssertionError("死亡点附近没有落下的 " + type);
    }

    private static void teleport(TestServerContext host, Vec3 feet, float yaw, float pitch) {
        host.runCommand(String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f %.2f %.2f", feet.x, feet.y, feet.z, yaw, pitch));
    }

    private static void use(Minecraft client, BlockPos pos) {
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static void sneak(Minecraft client, boolean pressed) {
        client.options.keyShift.setDown(pressed);
        client.player.setShiftKeyDown(pressed);
        // 26.2 的潜行随整组移动输入上报；立即补发一次，不等下一 tick 的输入比较。
        client.getConnection().send(new ServerboundPlayerInputPacket(
                new Input(false, false, false, false, false, pressed, false)));
    }

    private void shot(ClientGameTestContext context, String name) {
        frame++;
        context.takeScreenshot(String.format(Locale.ROOT, "death-%03d-%s", frame, name));
    }
}
