package dev.kizuna.backpack3d.clienttest;

import dev.kizuna.backpack3d.client.VolumeModule;
import dev.kizuna.backpack3d.client.VolumeScreen;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import dev.kizuna.inventoryui.client.ClientModule;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/**
 * B 页「按住 B 点物品先进挂件」专门冒烟（用户 12-16 定：先进挂件，满了或不收再进随身容器）。
 *
 * <p>身上挂工具套（第一格收镐、第二格收斧，斧格已占）和一只背包。按住背包键、在三维页人物手上点主手物品，
 * 走真实键盘状态和界面自己的点击分派：
 * <ol>
 *   <li>铁镐：工具套第一格空着，进工具套，不进背包；</li>
 *   <li>金镐：工具套镐格已满，进背包；</li>
 *   <li>泥土：工具套不收，进背包。</li>
 * </ol>
 * 每步截一张三维页，最后松开键界面不关。
 */
public final class QuickAccessoryFirst implements FabricClientGameTest {
    private static final Identifier TOOL_ROLL = Identifier.fromNamespaceAndPath("bs3d_client_test", "tool_roll");
    private static final Identifier BAG = Identifier.fromNamespaceAndPath("bs3d", "za_pi_xing_nang");
    private static final int SETTLE_TICKS = 20;
    private static final int DIRT = 16;
    private static final int HAND = 0;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"accessory".equals(System.getProperty("bs3d.clienttest"))) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var host = world.getServer();
            host.runCommand("time set noon");
            host.runCommand("weather clear");
            host.runCommand("gamemode survival @a");
            context.waitFor(client -> module().ready());
            context.runOnClient(client -> client.player.getInventory().setSelectedSlot(HAND));
            host.runOnServer(QuickAccessoryFirst::wear);
            hand(context, host, new ItemStack(Items.IRON_PICKAXE));
            context.runOnClient(client -> module().open());
            context.waitFor(client -> client.gui.screen() instanceof VolumeScreen
                    && module().state().getAccessoriesCount() == 1 && !bagId().isEmpty());
            context.waitTicks(SETTLE_TICKS);
            context.takeScreenshot("quick-accessory-first-before");

            // 1. 铁镐 → 工具套第一格。
            quickClick(context);
            check(context, () -> roll(0).is(Items.IRON_PICKAXE) && !inBag(Items.IRON_PICKAXE),
                    "按住 B 点铁镐：应进工具套第一格，不进背包");
            context.takeScreenshot("quick-accessory-first-pickaxe");

            // 2. 金镐 → 工具套镐格满了，进背包。
            hand(context, host, new ItemStack(Items.GOLDEN_PICKAXE));
            quickClick(context);
            check(context, () -> inBag(Items.GOLDEN_PICKAXE) && roll(0).is(Items.IRON_PICKAXE),
                    "按住 B 点金镐：工具套镐格已满，应进背包");
            context.takeScreenshot("quick-accessory-first-full");

            // 3. 泥土 → 工具套不收，进背包；工具套两格不动。
            hand(context, host, new ItemStack(Items.DIRT, DIRT));
            quickClick(context);
            check(context, () -> inBag(Items.DIRT) && roll(0).is(Items.IRON_PICKAXE) && roll(1).is(Items.STONE_AXE),
                    "按住 B 点泥土：工具套不收，应进背包");
            context.takeScreenshot("quick-accessory-first-refused");

            context.waitTicks(SETTLE_TICKS);
            boolean open = context.computeOnClient(client -> client.gui.screen() instanceof VolumeScreen);
            if (!open) {
                throw new AssertionError("按住 B 点过物品再松开，三维页不该关");
            }
            context.runOnClient(client -> ((VolumeScreen) client.gui.screen()).onClose());
            context.waitFor(client -> client.gui.screen() == null);
        }
        System.out.println("BS3D_QUICK_ACCESSORY_FIRST_OK");
    }

    /** 服务端把主手（快捷栏第一格）换成这一栈，等客户端快照看到它。 */
    private static void hand(ClientGameTestContext context, TestServerContext host, ItemStack stack) {
        Item item = stack.getItem();
        host.runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().setItem(HAND, stack.copy());
            player.inventoryMenu.broadcastChanges();
        });
        context.waitFor(client -> client.player.getInventory().getItem(HAND).is(item)
                && module().playerSlot(HAND) != null && !module().playerSlot(HAND).getStackNbt().isEmpty()
                && !module().busy());
        context.waitTicks(SETTLE_TICKS);
    }

    /** 按住背包键，在人物手上那一格点一下（按下、原地松开），等服务端回执，再松键。 */
    private static void quickClick(ClientGameTestContext context) {
        long revision = context.computeOnClient(client -> module().state().getRevision());
        context.getInput().holdKey(module().openKey());
        context.waitFor(client -> module().openKeyDown());
        context.waitFor(client -> clickHand(client));
        context.waitFor(client -> module().state().getRevision() > revision && !module().busy());
        context.getInput().releaseKey(module().openKey());
        context.waitFor(client -> !module().openKeyDown());
        context.waitTicks(SETTLE_TICKS);
    }

    private static boolean clickHand(Minecraft client) {
        var screen = (VolumeScreen) client.gui.screen();
        int[] at = visibleSlot(screen, HAND);
        if (at == null) {
            // 手转到背面看不见：右键拖一下转人物，下一 tick 再找。
            screen.mouseClicked(mouse(20, 40, GLFW.GLFW_MOUSE_BUTTON_RIGHT), false);
            screen.mouseDragged(mouse(60, 40, GLFW.GLFW_MOUSE_BUTTON_RIGHT), 40, 0);
            screen.mouseReleased(mouse(60, 40, GLFW.GLFW_MOUSE_BUTTON_RIGHT));
            return false;
        }
        screen.mouseClicked(mouse(at[0], at[1], GLFW.GLFW_MOUSE_BUTTON_LEFT), false);
        screen.mouseReleased(mouse(at[0], at[1], GLFW.GLFW_MOUSE_BUTTON_LEFT));
        return true;
    }

    private static int[] visibleSlot(VolumeScreen screen, int slot) {
        var bounds = screen.playerSlotBounds(slot);
        if (bounds != null) {
            for (int y = (int) Math.ceil(bounds[1]); y < bounds[3]; y++) {
                for (int x = (int) Math.ceil(bounds[0]); x < bounds[2]; x++) {
                    if (screen.playerSlotAt(x, y) == slot) {
                        return new int[] {x, y};
                    }
                }
            }
        }
        return null;
    }

    private static MouseButtonEvent mouse(double x, double y, int button) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0));
    }

    private static void check(ClientGameTestContext context, java.util.function.BooleanSupplier ok, String message) {
        boolean passed = context.computeOnClient(client -> ok.getAsBoolean());
        if (!passed) {
            throw new AssertionError(message);
        }
    }

    /** 工具套第 index 格里的物品（空格为空栈）。 */
    private static ItemStack roll(int index) {
        var registries = Minecraft.getInstance().getConnection().registryAccess();
        return module().state().getAccessoriesList().stream()
                .filter(accessory -> accessory.getItemType().equals(TOOL_ROLL.toString()))
                .findFirst().orElseThrow()
                .getSlotsList().stream()
                .filter(slot -> slot.getIndex() == index)
                .findFirst()
                .map(slot -> slot.getStackNbt().isEmpty() ? ItemStack.EMPTY
                        : StackCodec.decode(slot.getStackNbt(), registries))
                .orElse(ItemStack.EMPTY);
    }

    private static boolean inBag(Item item) {
        String bag = bagId();
        return module().state().getItemsList().stream()
                .anyMatch(value -> value.getContainer().equals(bag) && module().stack(value.getId()).is(item));
    }

    private static String bagId() {
        return module().state().getContainersList().stream()
                .filter(container -> container.getWorn() && container.getItemType().equals(BAG.toString()))
                .map(container -> container.getId())
                .findFirst().orElse("");
    }

    private static VolumeModule module() {
        return FabricLoader.getInstance().getEntrypoints("kizuna_inventory_ui", ClientModule.class).stream()
                .filter(value -> value instanceof VolumeModule)
                .map(VolumeModule.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static void wear(MinecraftServer server) {
        // 穿戴是前置状态，直接写存档；存取走正式请求。
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        var registries = player.registryAccess();
        ItemStack tools = AccessoryItems.create(TOOL_ROLL);
        AccessoryItems.setContents(tools, List.of(ItemStack.EMPTY, new ItemStack(Items.STONE_AXE)), registries);
        var roll = WornAccessory.newBuilder()
                .setId(AccessoryItems.identity(tools))
                .setStackNbt(StackCodec.encode(tools, registries))
                .setLayer(AccessoryLayers.RIGHT_THIGH)
                .setBaseSize(Volumes.UNIT)
                .build();
        var bag = WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(BAG), registries))
                .setMount(Mount.TORSO_BACK)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(Mount.TORSO_BACK))
                .build();
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(storage.bs3d$getInventory().getRevision() + 1)
                .clearWorn()
                .addWorn(bag)
                .addWornAccessories(roll)
                .build());
    }
}
