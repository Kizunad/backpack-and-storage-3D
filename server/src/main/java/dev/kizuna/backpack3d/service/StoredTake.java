package dev.kizuna.backpack3d.service;

import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * 从随身树里的一组普通物品中取出指定数量，放进原版物品栏；剩下的留在原来的格位，实例 UUID 不变。
 * 物品栏放不下所取的数量就整笔拒绝，原因里写最多还放得下几个，不少取。
 * 只生成候选，不写真实库存；容器、穿戴物品和地面背包里的物品不经这里取。
 */
public final class StoredTake {
    /** 原版物品栏：0 到 8 是快捷栏，9 到 35 是上面三排。 */
    private static final int HOTBAR_SLOTS = 9;
    private static final int STORAGE_SLOTS = 36;

    private StoredTake() {}

    public static Candidate prepare(Account account, long revision, String itemId, int count) {
        // 整笔检查都通过才返回候选；任何一项不合法就抛出，调用方的库存保持原样。
        SavedInventory previous = account.data();
        if (revision != previous.getRevision()) {
            throw new IllegalArgumentException("背包已变化，请重新选择物品");
        }
        List<ItemStack> inventory = new ArrayList<>();
        for (ItemStack stack : account.inventory()) {
            inventory.add(stack.copy());
        }
        var tree = new ContainerTree(account.registries(), previous, inventory);
        Item stored = tree.items().stream()
                .filter(item -> item.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("物品已不存在"));
        ItemStack stack = StackCodec.decode(stored.getStackNbt(), account.registries());
        if (count < 1 || count > stack.getCount()) {
            throw new IllegalArgumentException("取出数量应当在 1 到 " + stack.getCount() + " 之间");
        }
        int room = room(inventory, stack);
        if (room == 0) {
            throw new IllegalArgumentException("物品栏没有空位");
        }
        if (count > room) {
            throw new IllegalArgumentException("物品栏最多还能放 " + room + " 个");
        }
        ItemStack left = count == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - count);
        // 容器、穿戴物品在这里被拒绝；格位、朝向和实例 UUID 由改写保持不变。
        tree.replace(itemId, left);
        var next = CursorTransfer.saveCandidate(previous, tree);
        TransferService.validate(next, account.registries());
        // 重建整树，原版槽位里的容器根和身体上的根一起再校验一次身份、容量和嵌套。
        new ContainerTree(account.registries(), next, inventory);
        ItemStack moved = stack.copyWithCount(count);
        fill(inventory, moved.copy());
        return new Candidate(next, List.copyOf(inventory), moved);
    }

    /** 物品栏里放取出物品的格子顺序：先上面三排，再快捷栏，和原版 Shift 点击同一个顺序。 */
    private static int slot(int order) {
        int upperRows = STORAGE_SLOTS - HOTBAR_SLOTS;
        return order < upperRows ? order + HOTBAR_SLOTS : order - upperRows;
    }

    /** 物品栏还放得下多少个这种物品：没满的同种栈加上空格。 */
    private static int room(List<ItemStack> inventory, ItemStack stack) {
        int limit = stack.getMaxStackSize();
        long room = 0;
        for (int order = 0; order < STORAGE_SLOTS; order++) {
            ItemStack held = inventory.get(slot(order));
            if (held.isEmpty()) {
                room += limit;
            } else if (ItemStack.isSameItemSameComponents(held, stack) && held.getCount() < limit) {
                room += limit - held.getCount();
            }
        }
        return (int) Math.min(room, Integer.MAX_VALUE);
    }

    /** 先并进同种没满的栈，再占空格；调用前已经核过放得下。 */
    private static void fill(List<ItemStack> inventory, ItemStack moving) {
        int limit = moving.getMaxStackSize();
        for (int order = 0; order < STORAGE_SLOTS && !moving.isEmpty(); order++) {
            ItemStack held = inventory.get(slot(order));
            if (!held.isEmpty() && ItemStack.isSameItemSameComponents(held, moving) && held.getCount() < limit) {
                int added = Math.min(limit - held.getCount(), moving.getCount());
                held.grow(added);
                moving.shrink(added);
            }
        }
        for (int order = 0; order < STORAGE_SLOTS && !moving.isEmpty(); order++) {
            if (inventory.get(slot(order)).isEmpty()) {
                inventory.set(slot(order), moving.split(limit));
            }
        }
        if (!moving.isEmpty()) {
            throw new IllegalStateException("核过放得下的物品没有放完");
        }
    }

    /**
     * 候选仅供同一服务器调用使用；其中的 ItemStack 都是副本。
     *
     * @param moved 取出来的那一部分
     */
    public record Candidate(SavedInventory data, List<ItemStack> inventory, ItemStack moved) {}
}
