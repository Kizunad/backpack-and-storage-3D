package dev.kizuna.backpack3d.service;

import dev.kizuna.backpack3d.api.WornPouches.PouchCell;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;

/** 腰上小袋的若干单位格连同原版格一起改写，只生成候选，不写真实库存。 */
public final class PouchRewrite {
    private PouchRewrite() {}

    public static Candidate prepare(Account account, List<ItemStack> inventory, List<PouchCell> cells,
                                    Function<ItemStack, Size> sizes) {
        SavedInventory previous = account.data();
        List<ItemStack> after = new ArrayList<>();
        for (ItemStack stack : inventory) {
            after.add(stack.copy());
        }
        var tree = new ContainerTree(account.registries(), previous, after);
        for (PouchCell cell : cells) {
            ItemStack stack = cell.stack();
            if (!stack.isEmpty() && !sizes.apply(stack).equals(Volumes.UNIT)) {
                throw new IllegalArgumentException("小袋的单位格放不下这件物品");
            }
            tree.setUnit(cell.container(), Volumes.cell(cell.x(), cell.y(), cell.z()), stack);
        }
        var next = CursorTransfer.saveCandidate(previous, tree);
        if (next.toBuilder().setRevision(previous.getRevision()).build().equals(previous)) {
            // 只动了原版格，随身容器原样：不推进修订号，正开着的背包界面不用重选物品。
            next = previous;
        }
        TransferService.validate(next, account.registries());
        requireConsistent(account.registries(), next, after);
        return new Candidate(next, List.copyOf(after));
    }

    /** 原版格和身体上的根合起来重建一次整树：身份不重复、容量够、甲层不与原版盔甲冲突。 */
    public static void requireConsistent(HolderLookup.Provider registries, SavedInventory data,
                                         List<ItemStack> inventory) {
        new ContainerTree(registries, data, new ArrayList<>(inventory));
    }

    /** 候选仅供同一服务器调用使用；其中的 ItemStack 都是副本。 */
    public record Candidate(SavedInventory data, List<ItemStack> inventory) {}
}
