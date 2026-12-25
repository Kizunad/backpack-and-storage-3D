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
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.WaistFit;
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
 * 粮袋、皮挎包、竹背篓 12-21 换了外观，之后照同一做法铺开第 1–3 批（软布、腰挂、皮）先进 21 件，再进 11 件：只换 bbmodel 和图标，
 * 物品 ID、格数、挂法不动。存档里已有的这些包要原样读回：
 * 格数若缩了，放在最里角的东西就落到格子外；挂法若改了，穿在身上的包就对不上挂点。
 * 布挎包、褡裢、牛皮背囊的新外观带自己的开合动画，12-22 和第 4 批（竹、藤、草编 8 件）同一批进；第 5、6 批 15 件 12-24 进。
 *
 * <p>外观只在客户端，存档只记物品和格子。这里按换外观以前（0.1.x）的格数和挂法写死，换外观的人改了它们就会红。</p>
 */
public final class RestyledBagsKeepSavesGameTest {
    private record Old(String id, Size inside, Size outside, List<Mount> mounts, WaistFit waist, TorsoFit fit,
            SlingSide side) { }

    /** 腰挂件四个挂点都能挂，顺序照 items.txtpb。 */
    private static final List<Mount> WAIST = List.of(Mount.WAIST_RIGHT_FRONT, Mount.WAIST_LEFT_FRONT,
            Mount.WAIST_LEFT_BACK, Mount.WAIST_RIGHT_BACK);

    private static final List<Old> OLD = List.of(
            // 样板（12-21）
            new Old("liang_dai", size(3, 3, 2), size(3, 3, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("pi_kua_bao", size(2, 2, 2), size(2, 2, 3), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_RIGHT),
            new Old("zhu_bei_lou", size(3, 3, 3), size(3, 3, 4), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            // 第 1 批：软布，背负、胸前
            new Old("bao_fu", size(3, 2, 2), size(3, 2, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("you_bu_xing_nang", size(2, 4, 2), size(2, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("zhan_juan", size(4, 2, 2), size(4, 2, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("xing_jun_bei_nang", size(3, 4, 2), size(3, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("zhai_bei_nang", size(2, 4, 1), size(2, 4, 2), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("xiong_dou", size(2, 2, 1), size(2, 2, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("shu_dai", size(3, 2, 1), size(3, 2, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_LEFT),
            // 第 2 批：软布，腰间、搭肩
            new Old("po_bu_dai", size(2, 2, 1), size(2, 2, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_LEFT),
            new Old("he_bao", size(1, 1, 1), size(1, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("qian_dai", size(1, 1, 2), size(1, 1, 3), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("huo_lian_dai", size(1, 1, 1), size(1, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("zhen_xian_bao", size(1, 1, 1), size(1, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("chan_yao", size(2, 1, 1), size(2, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_RING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("herb_pouch", size(1, 2, 2), size(2, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            // 第 3 批：皮
            new Old("pi_wei_qun", size(3, 2, 1), size(3, 2, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("pi_yao_nang", size(2, 2, 1), size(2, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("mao_pi_dai", size(2, 2, 1), size(2, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("duo_dai_yao_dai", size(4, 1, 1), size(4, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_RING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("ping_tao_yao_dai", size(3, 1, 1), size(3, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_RING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("za_pi_xing_nang", size(3, 4, 2), size(3, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("pi_nang_xiong_gua", size(4, 2, 1), size(4, 3, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            // 布挎包、褡裢、牛皮背囊：新外观带各自的开合动画，单独一批进（12-22）
            new Old("bu_kua_bao", size(2, 2, 1), size(2, 2, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_LEFT),
            new Old("da_lian", size(2, 3, 1), size(2, 3, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_NONE),
            new Old("niu_pi_bei_nang", size(3, 4, 3), size(3, 4, 4), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            // 第 4 批：竹、藤、草编（12-22）
            new Old("shu_ji", size(3, 4, 2), size(3, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("teng_xiang", size(3, 3, 2), size(3, 3, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("kua_lan", size(2, 2, 2), size(2, 2, 3), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_LEFT),
            new Old("wang_dou", size(3, 2, 2), size(3, 2, 3), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING, SlingSide.SLING_SIDE_LEFT),
            new Old("yu_lou", size(2, 2, 2), size(2, 2, 3), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("zhu_tong", size(1, 2, 1), size(1, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("cao_bei_nang", size(3, 3, 1), size(3, 3, 2), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("ti_xiang", size(3, 2, 2), size(3, 2, 3), List.of(),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            // 第 5 批：木箱、铁箍、葫芦、牛角（12-24）
            new Old("mu_bei_xiang", size(3, 4, 2), size(3, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("lie_hu_bei_jia", size(3, 4, 2), size(3, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("yao_xiang", size(3, 3, 2), size(3, 3, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("tie_gu_bei_xiang", size(4, 3, 3), size(4, 3, 4), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("an_qi_xiong_gua", size(4, 2, 1), size(4, 2, 2), List.of(Mount.TORSO_FRONT),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("yao_hu_lu", size(1, 2, 1), size(1, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("niu_jiao_tong", size(1, 2, 1), size(1, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("shi_he", size(2, 3, 2), size(2, 3, 3), List.of(),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            // 第 6 批：最早那几件（12-24）
            new Old("gu_jia_bei_lou", size(3, 4, 3), size(3, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("xiu_kuang_bei_jia", size(4, 4, 2), size(4, 4, 3), List.of(Mount.TORSO_BACK),
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("ore_sack", size(2, 2, 2), size(2, 3, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("water_skin", size(1, 2, 1), size(1, 3, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("moisture_guard", size(2, 1, 2), size(2, 2, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("coin_box", size(2, 1, 1), size(2, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE),
            new Old("ku_teng_yao_dai", size(2, 1, 1), size(2, 1, 2), WAIST,
                    WaistFit.WAIST_FIT_RING, TorsoFit.TORSO_FIT_FLAT, SlingSide.SLING_SIDE_NONE));


    @GameTest
    public void restyledBagsKeepTheirOldSizeAndMount(GameTestHelper context) {
        for (Old old : OLD) {
            var definition = ContainerItems.definition(ContainerItems.create(id(old)));
            context.assertTrue(definition.inside().equals(old.inside()), old.id() + " 里面的格数变了：" + definition.inside());
            context.assertTrue(definition.outside().equals(old.outside()), old.id() + " 外面的占格变了：" + definition.outside());
            context.assertTrue(definition.mounts().equals(old.mounts()), old.id() + " 挂法变了：" + definition.mounts());
            context.assertTrue(definition.waistFit() == old.waist(), old.id() + " 腰挂方式变了：" + definition.waistFit());
            context.assertTrue(definition.torsoFit() == old.fit(), old.id() + " 贴身方式变了：" + definition.torsoFit());
            context.assertTrue(definition.slingSide() == old.side(), old.id() + " 斜挎那侧变了：" + definition.slingSide());
        }
        context.succeed();
    }

    @GameTest
    public void wornBagWithItemInTheFarCornerReadsBackAfterLogout(GameTestHelper context) throws IOException {
        // 照旧存档的样子：包穿在身上，最里角放一颗钻石；下线存盘后读回，包还是那件、钻石还在那格。一件一个玩家，挂点不打架。
        for (Old old : OLD) {
            if (old.mounts().isEmpty()) {
                continue; // 竹提箱、食盒没有挂点、穿不上身，只核上面的格数
            }
            ServerPlayer player = context.makeMockServerPlayerInLevel();
            var registries = player.registryAccess();
            ItemStack bag = ContainerItems.create(id(old));
            ContainerItems.setContents(bag, List.of(farCorner(old, bag, registries)));
            var worn = WornContainer.newBuilder()
                    .setStackNbt(StackCodec.encode(bag, registries))
                    .setMount(old.mounts().get(0))
                    .setWaistAngleDegrees(ContainerTree.defaultAngle(old.mounts().get(0)))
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
            context.assertTrue(back.getMount() == old.mounts().get(0), old.id() + " 读回的挂法不对：" + back.getMount());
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
