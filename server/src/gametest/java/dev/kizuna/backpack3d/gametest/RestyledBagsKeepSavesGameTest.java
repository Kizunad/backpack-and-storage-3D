package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Cell;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.SlingSide;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.TorsoFit;
import dev.kizuna.backpack3d.server.PlayerStorage;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;

/**
 * 粮袋、皮挎包、竹背篓 12-21 换了外观（只换 bbmodel，物品 ID、格数、挂法不动）。存档里已有的这三件包要原样读回：
 * 格数若缩了，放在最里角的东西就落到格子外；挂法若改了，穿在身上的包就对不上挂点。
 *
 * <p>外观只在客户端，存档只记物品和格子。这里按换外观以前（0.1.x）的格数和挂法写死，换外观的人改了它们就会红。</p>
 */
public final class RestyledBagsKeepSavesGameTest {
    private record Old(String id, Size inside, Size outside, Mount mount, TorsoFit fit, SlingSide side) { }

    private static final List<Old> OLD = List.of(
            new Old("liang_dai", size(3, 3, 2), size(3, 3, 3), Mount.TORSO_BACK,
                    TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("pi_kua_bao", size(2, 2, 2), size(2, 2, 3), Mount.TORSO_FRONT,
                    TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_RIGHT),
            new Old("zhu_bei_lou", size(3, 3, 3), size(3, 3, 4), Mount.TORSO_BACK,
                    TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE));

    @GameTest
    public void restyledBagsKeepTheirOldSizeAndMount(GameTestHelper context) {
        for (Old old : OLD) {
            var definition = ContainerItems.definition(ContainerItems.create(id(old)));
            context.assertTrue(definition.inside().equals(old.inside()), old.id() + " 里面的格数变了：" + definition.inside());
            context.assertTrue(definition.outside().equals(old.outside()), old.id() + " 外面的占格变了：" + definition.outside());
            context.assertTrue(definition.mounts().equals(List.of(old.mount())), old.id() + " 挂法变了：" + definition.mounts());
            context.assertTrue(definition.torsoFit() == old.fit(), old.id() + " 贴身方式变了：" + definition.torsoFit());
            context.assertTrue(definition.slingSide() == old.side(), old.id() + " 斜挎那侧变了：" + definition.slingSide());
        }
        context.succeed();
    }

    @GameTest
    public void wornBagWithItemInTheFarCornerReadsBackAfterLogout(GameTestHelper context) throws IOException {
        // 照旧存档的样子：包穿在身上，最里角放一颗钻石；下线存盘后读回，包还是那件、钻石还在那格。一件一个玩家，挂点不打架。
        for (Old old : OLD) {
            ServerPlayer player = context.makeMockServerPlayerInLevel();
            var registries = player.registryAccess();
            ItemStack bag = ContainerItems.create(id(old));
            ContainerItems.setContents(bag, List.of(farCorner(old, bag, registries)));
            var worn = WornContainer.newBuilder()
                    .setStackNbt(StackCodec.encode(bag, registries))
                    .setMount(old.mount())
                    .setWaistAngleDegrees(ContainerTree.defaultAngle(old.mount()))
                    .build();
            PlayerStorage storage = (PlayerStorage) player;
            storage.bs3d$setInventory(storage.bs3d$getInventory().toBuilder().addWorn(worn).build());
            context.getLevel().getServer().getPlayerList().remove(player);

            var tag = NbtIo.readCompressed(context.getLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                    .resolve(player.getStringUUID() + ".dat"), NbtAccounter.unlimitedHeap());
            SavedInventory saved = SavedInventory.parseFrom(tag.getByteArray(PlayerStorage.NBT_KEY).orElseThrow());
            context.assertTrue(saved.getWornCount() == 1, old.id() + " 读回身上的包数不对：" + saved.getWornCount());
            WornContainer back = saved.getWorn(0);
            ItemStack read = StackCodec.decode(back.getStackNbt(), registries);
            context.assertTrue(read.getItem() == bag.getItem(), old.id() + " 读回成了 " + read);
            context.assertTrue(back.getMount() == old.mount(), old.id() + " 读回的挂法不对：" + back.getMount());
            var items = ContainerItems.contents(read).getItemsList();
            context.assertTrue(items.size() == 1, old.id() + " 里的东西数不对：" + items.size());
            Item diamond = items.get(0);
            context.assertTrue(diamond.getCell().equals(corner(old)), old.id() + " 里的钻石换了格：" + diamond.getCell());
            context.assertTrue(StackCodec.decode(diamond.getStackNbt(), registries).is(Items.DIAMOND),
                    old.id() + " 最里角的东西不是钻石了");
        }
        context.succeed();
    }

    private static Item farCorner(Old old, ItemStack bag, net.minecraft.core.HolderLookup.Provider registries) {
        Size one = size(1, 1, 1);
        return Item.newBuilder()
                .setId(UUID.randomUUID().toString())
                .setContainer(ContainerItems.identity(bag))
                .setCell(corner(old))
                .setSize(one)
                .setBaseSize(one)
                .setStackNbt(StackCodec.encode(new ItemStack(Items.DIAMOND), registries))
                .build();
    }

    private static Cell corner(Old old) {
        return Cell.newBuilder().setX(old.inside().getWidth() - 1).setY(old.inside().getHeight() - 1)
                .setZ(old.inside().getDepth() - 1).build();
    }

    private static Identifier id(Old old) {
        return Identifier.fromNamespaceAndPath("bs3d", old.id());
    }

    private static Size size(int width, int height, int depth) {
        return Size.newBuilder().setWidth(width).setHeight(height).setDepth(depth).build();
    }
}
