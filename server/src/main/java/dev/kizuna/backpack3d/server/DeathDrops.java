package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.item.WearableRemoval;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornWearable;
import dev.kizuna.backpack3d.service.TransferService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.gamerules.GameRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 死亡时身上的 BS3D 装备：遵守 keepInventory；关着时身体容器整件落成地面背包，落不下的整件掉成物品，
 * 非容器装备照原版掉成物品。原版槽位仍由原版随后掉落。
 */
public final class DeathDrops {
    /** 落点搜索的半径，单位为方块，以死亡方块为中心的立方体，水平和竖直相同。 */
    public static final int SEARCH_RADIUS_BLOCKS = 8;
    private static final Logger LOGGER = LoggerFactory.getLogger("backpack_storage_3d");
    // 落点自身和这些相邻格都不能有流体：流体漫进来会冲掉矮的腰挂标记。
    private static final List<Direction> FLUID_NEIGHBORS =
            List.of(Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);

    private DeathDrops() {}

    /** 在原版掉落背包之前调用；和原版掉落一样只改内存，随下一次保存落盘。 */
    public static void drop(ServerPlayer player, ServerLevel level) {
        cancelPending(player, level);
        SavedInventory data = ((PlayerStorage) player).bs3d$getInventory();
        if (level.getGameRules().get(GameRules.KEEP_INVENTORY)
                || (data.getWornCount() == 0 && data.getWornWearablesCount() == 0
                        && data.getWornAccessoriesCount() == 0 && !data.hasBar())) {
            return;
        }
        var registries = player.registryAccess();
        List<ItemStack> containers = new ArrayList<>();
        for (WornContainer worn : data.getWornList()) {
            containers.add(StackCodec.decode(worn.getStackNbt(), registries));
        }
        List<ItemStack> wearables = new ArrayList<>();
        for (WornWearable worn : data.getWornWearablesList()) {
            ItemStack stack = StackCodec.decode(worn.getStackNbt(), registries);
            // 主人附属接管的穿戴物照「取下」处理：掉的是它给的东西，空栈就什么也不掉。
            var removal = WearableRemoval.handler(stack);
            wearables.add(removal == null ? stack : removal.takenOff(stack.copy()));
        }
        // 挂件整件掉成物品，格内物品留在挂件物品里；直挂物品掉的就是它自己。
        for (WornAccessory worn : data.getWornAccessoriesList()) {
            wearables.add(StackCodec.decode(worn.getStackNbt(), registries));
        }
        SavedInventory next = data.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(Math.addExact(data.getRevision(), 1))
                .clearWorn()
                .clearWornWearables()
                .clearWornAccessories()
                .clearBar()
                .build();
        List<GroundInventory.Entry> placed = new ArrayList<>();
        List<ItemStack> loose = new ArrayList<>();
        plan(player, level, containers, placed, loose);
        if (placed.isEmpty()) {
            ((PlayerStorage) player).bs3d$setInventory(next);
        } else {
            var ground = GroundInventory.get(level.getServer());
            try {
                ground.dropOnDeath(player, next, placed);
                announcePlaced(player, placed);
            } catch (IllegalArgumentException failure) {
                // 落地只改内存，失败时地面和身上都没变：整件改为掉落物，不吞物品。
                LOGGER.warn("死亡背包落地失败，改为掉落物", failure);
                placed.forEach(entry -> loose.add(entry.stack()));
                ((PlayerStorage) player).bs3d$setInventory(next);
            }
        }
        for (ItemStack stack : loose) {
            announceLoose(player, stack);
            player.drop(stack, true /* randomly */, false /* thrownFromHand */);
        }
        for (ItemStack stack : wearables) {
            if (stack.isEmpty()) {
                continue;
            }
            // 与原版装备相同：消失诅咒在死亡时销毁，其余散在死亡地点。
            if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) {
                continue;
            }
            player.drop(stack, true /* randomly */, false /* thrownFromHand */);
        }
    }

    private static void cancelPending(ServerPlayer player, ServerLevel level) {
        // BS3D 转移都在一次服务器调用内提交，死亡时没有半笔事务；还在手上的只有原版页面的光标栈、
        // 合成格和地面访问权。按原版关页面把前两样放回背包（放不下的掉在脚边），再随原版背包一起掉落。
        player.closeContainer();
        VolumeServer.died(player);
        try {
            GroundInventory.get(level.getServer()).releaseAll(player.getUUID());
        } catch (IllegalStateException unavailable) {
            // 地面库存恢复中时没有可释放的访问权。
        }
    }

    private static void plan(
            ServerPlayer player,
            ServerLevel level,
            List<ItemStack> containers,
            List<GroundInventory.Entry> placed,
            List<ItemStack> loose) {
        // 地面库存不可用时（恢复中）一律掉成物品；同一次死亡的几件包各占一格。
        GroundInventory ground;
        try {
            ground = GroundInventory.get(level.getServer());
        } catch (IllegalStateException unavailable) {
            loose.addAll(containers);
            return;
        }
        String dimension = level.dimension().identifier().toString();
        BlockPos origin = player.blockPosition();
        for (ItemStack stack : containers) {
            Predicate<BlockPos> taken = pos -> ground.occupied(dimension, pos)
                    || placed.stream().anyMatch(entry -> entry.pos().equals(pos));
            Optional<BlockPos> site = site(level, origin, taken);
            if (site.isEmpty()) {
                loose.add(stack);
                continue;
            }
            try {
                placed.add(GroundInventory.Entry.dropped(stack, dimension, site.get(), player.getYRot()));
            } catch (IllegalArgumentException invalid) {
                // 身份损坏的容器不能进地面目录，原样掉成物品留给管理员处理。
                loose.add(stack);
            }
        }
    }

    /** 离死亡方块最近、能放地面背包的格子；掉出世界、出了世界边界或附近都放不下时为空。 */
    static Optional<BlockPos> site(ServerLevel level, BlockPos origin, Predicate<BlockPos> taken) {
        if (origin.getY() < level.getMinY() || !level.getWorldBorder().isWithinBounds(origin)) {
            return Optional.empty();
        }
        BlockPos best = null;
        long bestDistance = Long.MAX_VALUE;
        // 按距离取最近；同距离按遍历顺序（先低后高）固定取第一个，结果可复现。
        for (int dy = -SEARCH_RADIUS_BLOCKS; dy <= SEARCH_RADIUS_BLOCKS; dy++) {
            for (int dx = -SEARCH_RADIUS_BLOCKS; dx <= SEARCH_RADIUS_BLOCKS; dx++) {
                for (int dz = -SEARCH_RADIUS_BLOCKS; dz <= SEARCH_RADIUS_BLOCKS; dz++) {
                    long distance = (long) dx * dx + (long) dy * dy + (long) dz * dz;
                    if (distance >= bestDistance) {
                        continue;
                    }
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (usable(level, pos) && !taken.test(pos)) {
                        best = pos;
                        bestDistance = distance;
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private static boolean usable(ServerLevel level, BlockPos pos) {
        // 与手动放置同一条件：可替换的空位、下面有完整上表面；另外不进流体、不强制加载区块。
        BlockPos below = pos.below();
        if (level.isOutsideBuildHeight(pos)
                || level.isOutsideBuildHeight(below)
                || !level.getWorldBorder().isWithinBounds(pos)
                || !level.hasChunkAt(pos)
                || !level.hasChunkAt(below)) {
            return false;
        }
        var state = level.getBlockState(pos);
        if (!state.canBeReplaced()
                || !state.getFluidState().isEmpty()
                || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
            return false;
        }
        for (Direction side : FLUID_NEIGHBORS) {
            BlockPos neighbor = pos.relative(side);
            if (level.hasChunkAt(neighbor) && !level.getFluidState(neighbor).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void announcePlaced(ServerPlayer player, List<GroundInventory.Entry> placed) {
        for (var entry : placed) {
            BlockPos pos = entry.pos();
            player.sendSystemMessage(Component.empty()
                    .append(entry.stack().getHoverName())
                    .append(Component.literal(" 落在 %d %d %d".formatted(pos.getX(), pos.getY(), pos.getZ()))));
        }
    }

    private static void announceLoose(ServerPlayer player, ItemStack stack) {
        BlockPos pos = player.blockPosition();
        player.sendSystemMessage(Component.empty()
                .append(stack.getHoverName())
                .append(Component.literal(" 附近没处落地，掉在 %d %d %d".formatted(pos.getX(), pos.getY(), pos.getZ()))));
    }
}
