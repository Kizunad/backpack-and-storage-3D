package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.ImmediateTransfer;
import dev.kizuna.backpack3d.server.PlayerAccount;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.server.VolumeServer;
import dev.kizuna.backpack3d.service.TransferService;
import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/**
 * 胸前、背上各一位（12-26 用户在游戏里问网兜为什么和别的包冲突）：斜挎包占胸前，和背负件随便配；和胸挂、别的斜挎二选一，
 * 被拒时说出占着位置的是哪件。种类从注册表里取，以后加的包自动算进来。走三维页穿戴用的同一个入口。
 */
public final class WearPositionGameTest {
    /** 布挎包、书袋、褡裢、皮挎包、网兜、挎篮、破布袋。 */
    private static final int SLINGS = 7;

    @GameTest
    public void everySlingIsWornWithEveryBackPackInEitherOrder(GameTestHelper context) throws IOException {
        var slings = types(ContainerItems.Definition::sling);
        var packs = types(type -> type.mounts().contains(Mount.TORSO_BACK));
        context.assertTrue(slings.size() == SLINGS, "斜挎包应当有七种：" + slings.size());
        context.assertTrue(!packs.isEmpty(), "没有找到背负件");
        ServerPlayer player = player(context);
        try {
            for (var sling : slings) {
                for (var pack : packs) {
                    for (boolean slingFirst : new boolean[] {true, false}) {
                        strip(player);
                        wear(player, slingFirst ? sling : pack);
                        wear(player, slingFirst ? pack : sling);
                        Set<Mount> mounts = EnumSet.noneOf(Mount.class);
                        data(player).getWornList().stream().map(WornContainer::getMount).forEach(mounts::add);
                        context.assertTrue(data(player).getWornCount() == 2
                                && mounts.equals(EnumSet.of(Mount.TORSO_FRONT, Mount.TORSO_BACK)),
                                sling.title() + "和" + pack.title() + "应当一前一后都穿上：" + mounts);
                    }
                }
            }
        } finally {
            context.getLevel().getServer().getPlayerList().remove(player);
        }
        context.succeed();
    }

    @GameTest
    public void chestHoldsOneBagAndTheRefusalNamesIt(GameTestHelper context) throws IOException {
        var fronts = types(type -> type.mounts().contains(Mount.TORSO_FRONT));
        ServerPlayer player = player(context);
        try {
            for (var held : fronts) {
                String expected = "胸前已经" + (held.sling() ? "斜挎着" : "挂着") + held.title() + "，要先脱下";
                strip(player);
                wear(player, held);
                for (var next : fronts) {
                    refused(context, player, next, expected);
                }
            }
        } finally {
            context.getLevel().getServer().getPlayerList().remove(player);
        }
        context.succeed();
    }

    @GameTest
    public void backHoldsOnePackAndTheRefusalNamesIt(GameTestHelper context) throws IOException {
        var packs = types(type -> type.mounts().equals(List.of(Mount.TORSO_BACK)));
        ServerPlayer player = player(context);
        try {
            for (var held : packs) {
                strip(player);
                wear(player, held);
                refused(context, player, packs.getFirst(), "背上已经背着" + held.title() + "，要先脱下");
            }
        } finally {
            context.getLevel().getServer().getPlayerList().remove(player);
        }
        context.succeed();
    }

    // ---------------------------------------------------------------- 夹具

    private static List<ContainerItems.Definition> types(Predicate<ContainerItems.Definition> filter) {
        return ContainerItems.types().values().stream()
                .filter(type -> type.id().getNamespace().equals("bs3d"))
                .filter(filter)
                .toList();
    }

    private static ServerPlayer player(GameTestHelper context) {
        ServerPlayer player = context.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void strip(ServerPlayer player) {
        var storage = (PlayerStorage) player;
        storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder().clearWorn().clearReceipts().build());
        player.getInventory().clearContent();
    }

    private static SavedInventory data(ServerPlayer player) {
        return ((PlayerStorage) player).bs3d$getInventory();
    }

    /** 从手里穿上这一件，和三维页把它拖到人物身上发的请求一样。 */
    private static void wear(ServerPlayer player, ContainerItems.Definition type) throws IOException {
        player.getInventory().setItem(0, ContainerItems.create(type.id()));
        var request = MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(data(player).getRevision())
                .setPlayerSlot(0)
                .setStackFingerprint(StackCodec.fingerprint(player.getInventory().getItem(0), player.registryAccess()))
                .setTarget(Volumes.WORN)
                .setWornTarget(Placement.newBuilder().setMount(type.mounts().getFirst()))
                .build();
        var service = new TransferService(stack -> VolumeServer.RULES.material(stack).size());
        new ImmediateTransfer(service, VolumeServer.RULES).execute(new PlayerAccount(player), request);
    }

    private static void refused(GameTestHelper context, ServerPlayer player, ContainerItems.Definition type,
            String expected) throws IOException {
        SavedInventory before = data(player);
        String reason = "";
        try {
            wear(player, type);
        } catch (IllegalArgumentException refusal) {
            reason = refusal.getMessage();
        }
        context.assertTrue(expected.equals(reason), "再穿" + type.title() + "应当被拒并说「" + expected + "」：" + reason);
        ItemStack hand = player.getInventory().getItem(0);
        context.assertTrue(data(player).equals(before) && ContainerItems.definition(hand) == type,
                "被拒以后身上和手里应当原样：" + type.title());
    }
}
