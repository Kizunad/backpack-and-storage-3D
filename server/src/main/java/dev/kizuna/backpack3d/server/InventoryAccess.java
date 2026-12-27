package dev.kizuna.backpack3d.server;

import com.google.protobuf.ByteString;

import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.service.CursorTransfer;
import dev.kizuna.backpack3d.service.StoredRewrite;
import dev.kizuna.backpack3d.service.StoredTake;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.io.IOException;

/** 附属读取快照及与原版光标交换物品的边界，不允许直接覆写库存。 */
public final class InventoryAccess {
    private InventoryAccess() {}

    public static boolean tryStoreCarried(ServerPlayer player, ItemStack stack) throws IOException {
        // 登录整理只访问玩家已装备的容器，不要求客户端握手，也不授权地面库存。
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("随身容器整理必须在服务器主线程执行");
        }
        var account = new PlayerAccount(player);
        var request = CursorTransfer.Request.autoStore(account.data().getRevision(), Volumes.CARRIED, 0);
        CursorTransfer.Candidate candidate;
        try {
            candidate = CursorTransfer.prepare(account, stack, request,
                    value -> VolumeServer.RULES.material(value).size());
        } catch (IllegalArgumentException unavailable) {
            return false;
        }
        if (!candidate.cursor().isEmpty()) {
            // 这个入口只有整组收下和一个不收两种结果，补满同种物品以后还剩的也算放不下。
            return false;
        }
        account.commit(candidate.data(), candidate.inventory());
        stack.setCount(0);
        return true;
    }

    /**
     * 附属在服务端替玩家穿上一件穿戴物（比如治疗读条读满后缠上的绷带）：走和拖到人物模型同一套占层、互斥、
     * 原版甲槽校验，{@link dev.kizuna.backpack3d.item.WearableRemoval} 登记的类型也能穿。stack 不会被改动，
     * 成功后由调用方自己扣掉来源；失败抛出 {@link IllegalArgumentException}，库存不动。
     *
     * @param layer 这件类型声明的层之一，穿上时原子占用它的全部层
     * @return 身上这件的实例 UUID（同 {@code WornWearable.id}）
     */
    public static String wear(ServerPlayer player, ItemStack stack, String layer) throws IOException {
        var account = new PlayerAccount(player);
        var before = new java.util.HashSet<String>();
        account.data().getWornWearablesList().forEach(worn -> before.add(worn.getId()));
        var candidate = prepareWear(player, account, stack, layer);
        // 只写 BS3D 的穿戴存档，不回写原版槽：调用方常在物品用完的回调里代穿（比如读条读满），
        // 那时手里的栈还没扣，整份回写会把旧栈的副本放回手里，扣的是被换掉的那份。
        ((PlayerStorage) player).bs3d$setInventory(candidate.data());
        return candidate.data().getWornWearablesList().stream()
                .map(worn -> worn.getId())
                .filter(id -> !before.contains(id))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("代穿后找不到新穿上的那件"));
    }

    /**
     * 先问一声能不能穿：和 {@link #wear} 同一套校验，但不写任何东西。比如治疗读条开始前先查夹板会不会被臂甲挡住。
     *
     * @return 穿不上的原因（和失败时异常里的话一样）；穿得上时为空
     */
    public static java.util.Optional<String> wearRefusal(ServerPlayer player, ItemStack stack, String layer) {
        try {
            prepareWear(player, new PlayerAccount(player), stack, layer);
            return java.util.Optional.empty();
        } catch (IllegalArgumentException refused) {
            return java.util.Optional.of(refused.getMessage());
        }
    }

    private static CursorTransfer.Candidate prepareWear(
            ServerPlayer player, PlayerAccount account, ItemStack stack, String layer) {
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("代穿必须在服务器主线程执行");
        }
        if (!player.isAlive() || player.isSpectator()) {
            throw new IllegalArgumentException("玩家当前无法操作物品");
        }
        if (dev.kizuna.backpack3d.item.WearableItems.definition(stack) == null) {
            throw new IllegalArgumentException("不是登记过的穿戴物：" + stack);
        }
        var placement = dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement.newBuilder()
                .setWearableLayer(layer).build();
        var request = CursorTransfer.Request.wear(account.data().getRevision(), placement);
        return CursorTransfer.prepareOwnerWear(account, stack.copyWithCount(1), request,
                value -> VolumeServer.RULES.material(value).size());
    }

    /**
     * 改写身上一件穿戴物的内容（比如熔炉里的料和火候、铁砧的耐久），种类和实例身份必须不变；空栈表示这件用坏了、没了。
     * 只改内存里的玩家对象，随原版保存落盘。成功后发一次 {@link WearableEquipment#CHANGED}。
     *
     * @param item 身上那件的实例 UUID（{@code WornWearable.id}）
     * @param announce 是否涨修订号、重发玩家自己的背包状态。频繁写进度时传 false：涨了修订号，玩家正在做的拖放会被当成过期拒掉。
     *     空栈总是涨
     */
    public static void rewriteWorn(ServerPlayer player, String item, ItemStack next, boolean announce) {
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("改写穿戴物必须在服务器主线程执行");
        }
        var storage = (PlayerStorage) player;
        SavedInventory data = storage.bs3d$getInventory();
        int index = 0;
        while (index < data.getWornWearablesCount() && !data.getWornWearables(index).getId().equals(item)) {
            index++;
        }
        if (index == data.getWornWearablesCount()) {
            throw new IllegalArgumentException("这件穿戴物已不在身上");
        }
        var changed = data.toBuilder();
        if (next.isEmpty()) {
            changed.removeWornWearables(index);
        } else {
            var worn = data.getWornWearables(index);
            ItemStack previous = StackCodec.decode(worn.getStackNbt(), player.registryAccess());
            if (next.getCount() != 1 || !next.is(previous.getItem())
                    || !dev.kizuna.backpack3d.item.WearableItems.identity(next).equals(item)) {
                throw new IllegalArgumentException("改写穿戴物不能换种类、数量或身份");
            }
            changed.setWornWearables(index, worn.toBuilder()
                    .setStackNbt(StackCodec.encode(next, player.registryAccess())));
        }
        if (announce || next.isEmpty()) {
            changed.setRevision(Math.addExact(data.getRevision(), 1));
        }
        storage.bs3d$setInventory(changed.build());
    }

    public static CursorTransfer.Candidate previewCursor(
            ServerPlayer player, CursorTransfer.Request request, ByteString fingerprint) {
        // 调用者必须持有当前原版页面；所有检查在主线程读取真实栈，客户端不能传 NBT。
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("光标交换必须在服务器主线程执行");
        }
        if (!player.isAlive() || player.isSpectator()) {
            throw new IllegalArgumentException("玩家当前无法操作物品");
        }
        var handler = player.containerMenu;
        if (!handler.stillValid(player)) {
            throw new IllegalArgumentException("原版容器已不可用");
        }
        var cursor = handler.getCarried();
        if (!StackCodec.fingerprint(cursor, player.registryAccess()).equals(fingerprint)) {
            throw new IllegalArgumentException("光标物品已变化");
        }
        return CursorTransfer.prepare(
                cursorAccount(player),
                cursor,
                request,
                stack -> VolumeServer.RULES.material(stack).size());
    }

    public static void exchangeCursor(
            ServerPlayer player, CursorTransfer.Request request, ByteString fingerprint) {
        // 提交时重新生成候选，不能用旧副本覆盖当前库存。
        var candidate = previewCursor(player, request, fingerprint);
        if (!sameGround(candidate.ground(), snapshot(player).ground())) {
            throw new IllegalArgumentException("地面物品必须通过完整拖放选择最终落点");
        }
        applyCursor(player, candidate);
        player.containerMenu.sendAllDataToRemote();
        player.inventoryMenu.broadcastChanges();
    }

    private static void applyCursor(ServerPlayer player, CursorTransfer.Candidate candidate) {
        // 仅供同一服务器调用内组合原版点击；调用者完成整笔事务后才同步。
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("光标交换必须在服务器主线程执行");
        }
        ((PlayerStorage) player).bs3d$setInventory(candidate.data());
        for (int slot = 0; slot < candidate.inventory().size(); slot++) {
            player.getInventory().setItem(slot, candidate.inventory().get(slot));
        }
        player.containerMenu.setCarried(candidate.cursor());
        player.getInventory().setChanged();
        // 光标由原版关闭页面流程归还、丢弃及保存，不另建一份持久化物品。
    }

    /**
     * 按 {@link #snapshot} 的修订号改写随身树里的普通物品：换成同种物品的较少数量，或同一件改了内容的栈
     * （比如少了东西的潜影盒、收纳袋）；空栈表示整件取走。键是容器内 {@code Item.id}，物品格位、朝向和 UUID 不变。
     *
     * <p>整笔检查都通过才生效，否则抛出 {@link IllegalArgumentException}，库存不动。只改内存里的玩家对象，
     * 与原版背包、区块一起由原版自动保存；已打开的背包页面在下一 tick 按新修订号重发。
     * 组件内容是否只少不多由调用方保证。
     *
     * @return 新的修订号
     */
    public static long rewriteStored(ServerPlayer player, long revision, Map<String, ItemStack> replacements) {
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("随身容器改写必须在服务器主线程执行");
        }
        if (!player.isAlive() || player.isSpectator()) {
            throw new IllegalArgumentException("玩家当前无法操作物品");
        }
        var candidate = StoredRewrite.prepare(new PlayerAccount(player), revision, replacements);
        ((PlayerStorage) player).bs3d$setInventory(candidate.data());
        var inventory = player.getInventory();
        for (int slot = 0; slot < candidate.inventory().size(); slot++) {
            // 只换掉内容变了的槽：原版槽里 BS3D 容器的子树改写后，根容器栈随之更新。
            ItemStack next = candidate.inventory().get(slot);
            if (!ItemStack.matches(inventory.getItem(slot), next)) {
                inventory.setItem(slot, next);
            }
        }
        inventory.setChanged();
        return candidate.data().getRevision();
    }

    /**
     * 按 {@link #snapshot} 的修订号，从随身树里的一组普通物品中取出 count 个放进物品栏：先并进同种没满的栈，
     * 再占空格（先上面三排、再快捷栏）。剩下的留在原来的格位，朝向和 UUID 不变；count 等于这组的数量时整件取走。
     *
     * <p>物品栏放不下 count 个就整笔拒绝，不少取：抛出 {@link IllegalArgumentException}，原因写最多还放得下几个
     * （一个都放不下写「物品栏没有空位」），库存不动。修订号不符、物品已不在、数量不在 1 到这组的数量之间、
     * 取的是容器或穿戴物品时同样抛出。地面背包不在随身树里，不能经此取。只改内存里的玩家对象，
     * 与原版背包一起由原版自动保存；已打开的背包页面在下一 tick 按新修订号重发。
     *
     * @return 取出来的那一部分的副本（种类、组件和数量）；新的修订号从 {@link #snapshot} 读
     */
    public static ItemStack takeStored(ServerPlayer player, long revision, String item, int count) {
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("随身容器取出必须在服务器主线程执行");
        }
        if (!player.isAlive() || player.isSpectator()) {
            throw new IllegalArgumentException("玩家当前无法操作物品");
        }
        var candidate = StoredTake.prepare(new PlayerAccount(player), revision, item, count);
        ((PlayerStorage) player).bs3d$setInventory(candidate.data());
        var inventory = player.getInventory();
        for (int slot = 0; slot < candidate.inventory().size(); slot++) {
            ItemStack next = candidate.inventory().get(slot);
            if (!ItemStack.matches(inventory.getItem(slot), next)) {
                inventory.setItem(slot, next);
            }
        }
        inventory.setChanged();
        return candidate.moved().copy();
    }

    public static CursorTransaction cursorTransaction(ServerPlayer player) {
        // 地面候选只在完整原版点击成功后落盘，中途失败由调用方恢复玩家与菜单快照。
        return new CursorTransaction(player);
    }

    public static void openScene(ServerPlayer player) {
        // 原版页面也通过同一会话取得距离内地面容器的独占访问权。
        VolumeServer.session(player).openNearbyGround();
    }

    private static GroundAccount cursorAccount(ServerPlayer player) {
        // 只使用当前连接已授权的根，不能根据客户端提交的容器 UUID 扩大访问范围。
        var session = VolumeServer.session(player);
        return new GroundAccount(player, session.accessibleGround().keySet());
    }

    private static boolean sameGround(Map<String, ItemStack> left, Map<String, ItemStack> right) {
        // ItemStack 没有按内容实现 equals，比较时必须使用原版 NBT 与数量语义。
        return left.keySet().equals(right.keySet())
                && left.entrySet().stream().allMatch(entry -> ItemStack.matches(entry.getValue(),
                right.get(entry.getKey())));
    }

    public static final class CursorTransaction {
        private final ServerPlayer player;
        private final GroundAccount account;
        private final Map<String, ItemStack> originalGround;
        private final ItemStack originalCursor;
        private Map<String, ItemStack> ground;

        private CursorTransaction(ServerPlayer player) {
            // 租约在建立候选和最终提交时分别重新验证，不保存跨 tick 的事务。
            this.player = player;
            account = cursorAccount(player);
            originalGround = account.ground();
            ground = originalGround;
            originalCursor = player.containerMenu.getCarried().copy();
        }

        public ItemStack exchange(CursorTransfer.Request request) {
            // 每次交换使用前一步的地面候选，避免同一拖放跨容器时读回旧内容。
            var cursor = player.containerMenu.getCarried();
            var candidate = CursorTransfer.prepare(account, cursor, request,
                    stack -> VolumeServer.RULES.material(stack).size(), ground);
            applyCursor(player, candidate);
            ground = candidate.ground();
            return candidate.moved();
        }

        /**
         * 「脱掉」列表取下一件到光标，供在原版页面里放这个列表的附属用。主人附属接管的穿戴物
         * （{@link dev.kizuna.backpack3d.item.WearableRemoval}）光标上得到的是它给的东西，可能是空的；别的物品和 exchange 一样。
         *
         * @return 取下前的那件
         */
        public ItemStack takeOff(CursorTransfer.Request request) {
            var candidate = CursorTransfer.prepareTakeOff(account, player.containerMenu.getCarried(), request,
                    stack -> VolumeServer.RULES.material(stack).size(), ground);
            applyCursor(player, candidate);
            ground = candidate.ground();
            return candidate.moved();
        }

        /** 光标空了，或者只是原来光标上那组并掉一部分剩下的；从地面取到光标上的不算。 */
        private boolean leftOver(ItemStack cursor) {
            return cursor.isEmpty() || ItemStack.isSameItemSameComponents(cursor, originalCursor)
                    && cursor.getCount() <= originalCursor.getCount();
        }

        public void commit() {
            // 原版菜单先完成最终落点，再用现有地面日志同时提交玩家与地面库存。
            if (sameGround(ground, originalGround)) {
                return;
            }
            if (!leftOver(player.containerMenu.getCarried())) {
                throw new IllegalArgumentException("请为地面物品选择最终落点");
            }
            try {
                account.commit(account.data(), account.inventory(), ground);
            } catch (IOException failure) {
                throw new IllegalArgumentException("地面背包保存失败", failure);
            }
        }
    }

    public static Snapshot snapshot(ServerPlayer player) {
        // 所有栈都是本次读取的副本；附属修改副本不会影响玩家或地面权威库存。
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("库存快照必须在服务器主线程读取");
        }
        var personal = new PlayerAccount(player);
        var session = VolumeServer.findSession(player);
        var ground = session == null ? Map.<String, ItemStack>of() : session.accessibleGround();
        return new Snapshot(personal.data(), List.copyOf(personal.inventory()), Map.copyOf(ground));
    }

    public record Snapshot(
            // 不可变的穿戴容器存档，包含业务修订号。
            SavedInventory equipment,
            // 原版槽号顺序的栈副本，包含盔甲及副手。
            List<ItemStack> playerSlots,
            // 已打开且仍持有访问权的地面根容器；键为实例 UUID，不属于随身库存。
            Map<String, ItemStack> ground) {}
}
