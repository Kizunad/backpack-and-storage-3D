package dev.kizuna.backpack3d.gametest;

import dev.kizuna.backpack3d.server.GroundInventory;
import dev.kizuna.backpack3d.world.GroundBags;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;

/**
 * 地面背包的区块标记：库存在地面目录里，标记只是外观，但标记被毁后那格可能被放上别的方块。
 * 流体、凋灵、末影龙都不能毁掉它；区块重载重新显示时也不能盖掉那格已有的实心方块。
 */
public final class GroundMarkerGameTest {
    private static final BlockPos BAG = new BlockPos(1, 1, 1);
    private static final BlockPos WATER = BAG.east();
    private static final BlockPos LAVA = BAG.west();
    // 正上方隔一格放水源（包高 18 像素，伸进上一格）：从上往下流的水不受侧面挡。
    private static final BlockPos ABOVE = BAG.above(2);
    // 水每 5 tick、岩浆在主世界每 30 tick 流一格；等够两轮。
    private static final int FLOW_TICKS = 70;

    @GameTest(maxTicks = FLOW_TICKS + 10)
    public void fluidsDoNotWashAwayMarker(GameTestHelper context) {
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                context.setBlock(x, 0, z, Blocks.STONE);
            }
        }
        context.setBlock(BAG, GroundBags.BLOCK);
        // 原版流体能不能占这一格，先看 FlowingFluid.canHoldAnyFluid 里的 blocksMotion：不挡运动的方块会被冲掉。
        context.assertTrue(GroundBags.BLOCK.defaultBlockState().blocksMotion(), "流体能流进地面背包标记那一格");
        context.setBlock(WATER, Blocks.WATER);
        context.setBlock(LAVA, Blocks.LAVA);
        context.setBlock(ABOVE, Blocks.WATER);
        context.runAfterDelay(FLOW_TICKS, () -> {
            context.assertBlockPresent(GroundBags.BLOCK, BAG);
            context.succeed();
        });
    }

    @GameTest
    public void witherAndDragonCannotBreakMarker(GameTestHelper context) {
        var state = GroundBags.BLOCK.defaultBlockState();
        context.assertTrue(state.is(BlockTags.WITHER_IMMUNE), "凋灵能撞碎地面背包标记");
        context.assertTrue(state.is(BlockTags.DRAGON_IMMUNE), "末影龙能撞碎地面背包标记");
        context.succeed();
    }

    @GameTest
    public void redisplayKeepsBlockPlacedInMarkerCell(GameTestHelper context) {
        // 标记没了、那格放了箱子：重载区块时不能把箱子连同里面的东西盖掉；空气、流体、草照常让位。
        context.assertTrue(!GroundInventory.canShowOver(Blocks.CHEST.defaultBlockState()), "会盖掉那格的箱子");
        context.assertTrue(GroundInventory.canShowOver(Blocks.AIR.defaultBlockState()), "空气里不显示标记");
        context.assertTrue(GroundInventory.canShowOver(Blocks.WATER.defaultBlockState()), "水里不显示标记");
        context.assertTrue(GroundInventory.canShowOver(GroundBags.BLOCK.defaultBlockState()), "原有标记不能刷新");
        context.succeed();
    }
}
