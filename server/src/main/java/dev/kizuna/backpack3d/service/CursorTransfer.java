package dev.kizuna.backpack3d.service;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableRemoval;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Cell;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.world.item.ItemStack;

/** 原版光标栈与已授权容器之间的候选变更；不读写世界方块或触发配方。 */
public final class CursorTransfer {
    private CursorTransfer() {}

    public static Candidate prepare(
            Account account, ItemStack cursor, Request request, Function<ItemStack, Size> sizes) {
        // 普通调用从账户重新读取地面租约，组合事务可以传入本次调用内的候选树。
        return prepare(account, cursor, request, sizes, account.ground());
    }

    public static Candidate prepare(Account account, ItemStack cursor, Request request,
                                    Function<ItemStack, Size> sizes, Map<String, ItemStack> ground) {
        return prepare(account, cursor, request, sizes, ground, false);
    }

    /** 附属在服务端替玩家穿上：允许 {@link WearableRemoval} 登记的类型，其余校验照旧。 */
    public static Candidate prepareOwnerWear(Account account, ItemStack stack, Request request,
                                             Function<ItemStack, Size> sizes) {
        if (request.wornTarget() == null) {
            throw new IllegalArgumentException("代穿必须指定穿戴层");
        }
        return prepare(account, stack, request, sizes, account.ground(), true);
    }

    /**
     * 「脱掉」列表取下一件，光标必须是空的。主人附属接管的穿戴物（{@link WearableRemoval}）到光标上的是它给的东西，
     * 给空栈时光标也是空的；别的物品和普通取出一样。返回的 moved 一直是取下前的那件。
     */
    public static Candidate prepareTakeOff(Account account, ItemStack cursor, Request request,
                                           Function<ItemStack, Size> sizes, Map<String, ItemStack> ground) {
        if (request.item().isEmpty()) {
            throw new IllegalArgumentException("取下必须指定物品");
        }
        return prepare(account, cursor, request, sizes, ground, true);
    }

    /** ownerRules：代穿和「脱掉」列表这两条路，允许动主人附属接管的穿戴物。 */
    private static Candidate prepare(Account account, ItemStack cursor, Request request,
                                     Function<ItemStack, Size> sizes, Map<String, ItemStack> ground,
                                     boolean ownerRules) {
        // 光标作为临时根参与整棵树的唯一身份、嵌套和占格校验，不能绕过容器规则。
        SavedInventory previous = account.data();
        validateRequest(request, previous);
        boolean taking = !request.item().isEmpty();
        List<ItemStack> inventory = new ArrayList<>();
        for (ItemStack stack : account.inventory()) {
            inventory.add(stack.copy());
        }
        int cursorIndex = inventory.size();
        inventory.add(cursor.copy());
        var candidateGround = new LinkedHashMap<String, ItemStack>();
        ground.forEach((id, stack) -> candidateGround.put(id, stack.copy()));
        var tree = new ContainerTree(account.registries(), previous, inventory, candidateGround);
        var context = new CursorContext(tree, inventory, cursorIndex, cursor);
        ItemStack moved;
        if (taking) {
            moved = takeCursor(context, request.item(), ownerRules);
        } else {
            if (request.wornTarget() != null && WearableRemoval.managed(cursor) && !ownerRules) {
                throw new IllegalArgumentException("这件不能自己穿上");
            }
            moved = storeCursor(context, request, sizes);
        }
        var next = saveCandidate(previous, tree);
        // 再解析候选，特别检查从光标存入的整个嵌套子树；失败不产生任何真实写入。
        TransferService.validate(next, account.registries());
        // 重建整树校验唯一身份、容量和嵌套；非法候选在此抛出，不写入真实库存。
        new ContainerTree(account.registries(), next, inventory, candidateGround);
        ItemStack nextCursor = inventory.remove(cursorIndex);
        return new Candidate(next, List.copyOf(inventory), nextCursor, moved, Map.copyOf(candidateGround));
    }

    private static void validateRequest(Request request, SavedInventory previous) {
        // 只接收唯一来源与对应的目标类型，不能把穿戴挂点混入收纳请求。
        if (request.revision() != previous.getRevision()) {
            throw new IllegalArgumentException("背包已变化，请重新选择物品");
        }
        boolean taking = !request.item().isEmpty();
        if (taking == !request.container().isEmpty()) {
            throw new IllegalArgumentException("必须只指定取出的物品或存入的容器");
        }
        if (request.container().equals(Volumes.WORN) != (request.wornTarget() != null)) {
            throw new IllegalArgumentException("穿戴目标与挂点必须同时指定");
        }
        if (request.anyOrientation() && request.placement() != Placement.AUTOMATIC) {
            throw new IllegalArgumentException("指定了格子的放置不能试遍朝向");
        }
        if (!request.preferred().isEmpty() && !request.container().equals(Volumes.CARRIED)) {
            throw new IllegalArgumentException("只有存进随身容器才能指定优先容器");
        }
    }

    static SavedInventory saveCandidate(SavedInventory previous, ContainerTree tree) {
        // 修订号加一，穿戴根和原版槽位根都从候选树写出；改写已存物品也用同一份写法。
        return tree.saved(previous).setRevision(Math.addExact(previous.getRevision(), 1)).build();
    }

    private record CursorContext(ContainerTree tree, List<ItemStack> inventory,
                                 int cursorIndex, ItemStack cursor) {}

    private static ItemStack takeCursor(CursorContext context, String item, boolean ownerRules) {
        // 取出只生成唯一光标候选，原库存保持不变。
        var cursor = context.cursor();
        var tree = context.tree();
        var inventory = context.inventory();
        int cursorIndex = context.cursorIndex();
        if (!cursor.isEmpty()) {
            throw new IllegalArgumentException("请先放下光标中的物品");
        }
        var entry = tree.take(item);
        ItemStack moved = tree.stack(entry);
        var removal = entry.item().getContainer().equals(Volumes.WORN) ? WearableRemoval.handler(moved) : null;
        if (removal != null) {
            if (!ownerRules) {
                throw new IllegalArgumentException("这件只能从「脱掉」列表取下");
            }
            // 来源节点不再放回树里，等于从身上卸掉；光标上只有主人附属给的东西。
            inventory.set(cursorIndex, TransferService.takenOff(removal, moved));
            return moved;
        }
        inventory.set(cursorIndex, moved.copy());
        tree.putPlayer(entry, cursorIndex);
        return moved;
    }

    private static ItemStack storeCursor(CursorContext context, Request request,
                                        Function<ItemStack, Size> sizes) {
        // 手动格位和模型自动寻位共用身份与容量验证。
        var cursor = context.cursor();
        var tree = context.tree();
        int cursorIndex = context.cursorIndex();
        if (cursor.isEmpty()) {
            throw new IllegalArgumentException("光标没有物品");
        }
        var type = ContainerItems.definition(cursor);
        Size size;
        if (type == null) {
            size = sizes.apply(cursor);
        } else {
            size = type.outside();
        }
        var entry = tree.takePlayer(cursorIndex, cursor, UUID.randomUUID().toString(), size);
        ItemStack moved = tree.stack(entry);
        var wornTarget = request.wornTarget();
        if (wornTarget != null) {
            tree.wear(entry, wornTarget);
            return moved;
        }
        placeStored(tree, entry, request);
        return moved;
    }

    private static void placeStored(ContainerTree tree, ContainerTree.Entry entry, Request request) {
        var destination =
                MoveRequest.newBuilder()
                        .setTarget(request.container())
                        .setCell(request.cell())
                        .setOrientation(request.orientation())
                        .setAutoPlace(request.placement() == Placement.AUTOMATIC)
                        .setAnyOrientation(request.anyOrientation())
                        .setPreferred(request.preferred())
                        .build();
        if (request.container().equals(Volumes.CARRIED)) {
            tree.placeCarried(entry, destination);
        } else {
            tree.place(entry, destination);
        }
    }

    public record Request(
            // BS3D 保存修订号，与原版菜单 syncId 无关。
            long revision,
            // 取出来源实例 UUID；存入时为空。
            String item,
            // 存入目标容器 UUID；取出时为空。
            String container,
            // 目标格坐标，X/宽、Y/自底向上高度、Z/深度。
            Cell cell,
            // 正交朝向的稳定索引 0..23。
            int orientation,
            Placement placement,
            // 穿戴只提交声明层或挂点，类型与全部占层仍从服务端真实栈读取。
            VolumeProtocol.Placement wornTarget,
            // 自动寻位时 orientation 放不下就依次试其余朝向。
            boolean anyOrientation,
            // 存进随身容器时先试的容器实例 UUID；没有就是空串。
            String preferred) {
        public static Request take(long revision, String item) {
            return new Request(revision, item, "", Cell.getDefaultInstance(), 0, Placement.MANUAL, null,
                    false /* anyOrientation */, "");
        }

        public static Request store(long revision, String container, Cell cell, int orientation) {
            return new Request(revision, "", container, cell, orientation, Placement.MANUAL, null,
                    false /* anyOrientation */, "");
        }

        public static Request autoStore(long revision, String container, int orientation) {
            // 模型落点不带格坐标，服务端在完整容量里确定最终位置。
            return new Request(revision, "", container, Cell.getDefaultInstance(),
                    orientation, Placement.AUTOMATIC, null, false /* anyOrientation */, "");
        }

        /**
         * 自动寻位并试遍朝向：简化视图里玩家不自己转物品，朝向交给服务器挑。
         *
         * @param preferred 只在 container 是随身容器时有意义：先试这件；没有就传空串
         */
        public static Request autoStoreAnyOrientation(long revision, String container, int orientation,
                                                      String preferred) {
            return new Request(revision, "", container, Cell.getDefaultInstance(),
                    orientation, Placement.AUTOMATIC, null, true /* anyOrientation */, preferred);
        }

        public static Request wear(long revision, VolumeProtocol.Placement target) {
            return new Request(revision, "", Volumes.WORN, Cell.getDefaultInstance(), 0, Placement.MANUAL, target,
                    false /* anyOrientation */, "");
        }
    }

    public enum Placement { MANUAL, AUTOMATIC }

    /** 候选仅供同一服务器调用使用；其中的 ItemStack 都是副本。 */
    public record Candidate(
            SavedInventory data, List<ItemStack> inventory, ItemStack cursor,
            ItemStack moved, Map<String, ItemStack> ground) {}
}
