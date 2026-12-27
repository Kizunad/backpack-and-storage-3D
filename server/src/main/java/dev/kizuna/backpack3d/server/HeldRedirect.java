package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.api.AccessoryDraw;
import dev.kizuna.backpack3d.api.HandUse;
import dev.kizuna.backpack3d.hand.HeldHands;
import dev.kizuna.backpack3d.hand.SelectedAccessory;
import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.item.QuickSlots;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickBar;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotSpec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.service.ContainerTree;
import dev.kizuna.backpack3d.service.TransferService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

/**
 * 服务端主手重定向：挂件栏激活时，主手就是当前挂件格里那件真实物品。
 *
 * <p>物品始终留在挂件里。读出时给出一份「活栈」，原版对它的就地修改（掉耐久、吃掉一个、拉弓、用坏）
 * 在本 tick 末、或任何人读 BS3D 存档之前写回挂件，只改内存里的玩家存档，随原版玩家数据一起保存。
 */
public final class HeldRedirect {
    private HeldRedirect() {}

    public static void register() {
        HeldHands.register((player, which) ->
                player instanceof ServerPlayer server && heldBy(server) == which ? hand(server) : null);
    }

    public static boolean active(ServerPlayer player) {
        return storage(player).bs3d$storedInventory().getBar().getAccessory();
    }

    /** 拿着挂件里东西的那只手；原版栏时为 null。 */
    public static InteractionHand heldBy(ServerPlayer player) {
        QuickBar bar = storage(player).bs3d$storedInventory().getBar();
        if (!bar.getAccessory()) {
            return null;
        }
        return bar.getOffHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    /** 挂件栏激活时拿着挂件格的那只手；原版栏时为 null。 */
    static HeldHands.Hand hand(ServerPlayer player) {
        Live live = live(player);
        if (live == null) {
            return null;
        }
        return new HeldHands.Hand() {
            @Override
            public ItemStack held() {
                // 取用还没完成：东西仍在挂件里，手是空的。
                return AccessoryDraws.drawing(player) ? ItemStack.EMPTY : live(player).stack;
            }

            @Override
            public ItemStack set(ItemStack stack) {
                return HeldRedirect.set(player, stack);
            }

            @Override
            public ItemStack remove(boolean all) {
                return HeldRedirect.remove(player, all);
            }
        };
    }

    private static Live live(ServerPlayer player) {
        // 存档是不可变消息：引用没变就沿用活栈；变了且这一格内容一样，仍沿用同一个对象，
        // 原版「正在使用的物品」按对象比较，换了对象会打断拉弓和进食。
        PlayerStorage storage = storage(player);
        SavedInventory data = storage.bs3d$storedInventory();
        QuickBar bar = data.getBar();
        if (!bar.getAccessory()) {
            storage.bs3d$setHand(null);
            return null;
        }
        Live live = (Live) storage.bs3d$hand();
        if (live != null && live.source == data) {
            return live;
        }
        if (live != null && !ItemStack.matches(live.stack, live.original)) {
            // 别人在活栈改动之后、写回之前换了存档：先把这次改动接进新存档，再往下对。
            flush(player);
            data = storage.bs3d$storedInventory();
            bar = data.getBar();
            live = (Live) storage.bs3d$hand();
            if (!bar.getAccessory()) {
                storage.bs3d$setHand(null);
                return null;
            }
            if (live != null && live.source == data) {
                return live;
            }
        }
        QuickSlotRef ref = bar.getSelected();
        Slot slot = slot(player.registryAccess(), data, ref);
        if (live != null && live.ref.equals(ref) && ItemStack.matches(live.stack, slot.content())) {
            live.source = data;
            live.original = slot.content().copy();
            live.spec = slot.spec();
            live.type = slot.type();
            return live;
        }
        live = new Live(ref, slot.content(), slot.content().copy(), slot.spec(), slot.type(), data);
        storage.bs3d$setHand(live);
        return live;
    }

    private static ItemStack set(ServerPlayer player, ItemStack stack) {
        // 取用途中主手是空的：塞过来的东西进原版背包，不顶掉还在挂件里的那件。
        if (AccessoryDraws.drawing(player)) {
            give(player, stack);
            return ItemStack.EMPTY;
        }
        // 原版 setItemInHand：吃完留下的碗、装满的桶、换手。放不进这一格的东西进原版背包，满了掉在脚边。
        Live live = live(player);
        ItemStack previous = live.stack;
        if (fits(live.spec, stack)) {
            live.stack = stack;
        } else {
            live.stack = ItemStack.EMPTY;
            give(player, stack);
        }
        flush(player);
        return previous;
    }

    private static ItemStack remove(ServerPlayer player, boolean all) {
        Live live = live(player);
        if (live.stack.isEmpty() || AccessoryDraws.drawing(player)) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = live.stack.split(all ? live.stack.getCount() : 1);
        flush(player);
        return removed;
    }

    private static boolean fits(QuickSlotSpec spec, ItemStack stack) {
        return stack.isEmpty()
                || QuickSlots.accepts(spec, stack) && stack.getCount() <= QuickSlots.capacity(spec, stack);
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty() && !player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    /** 把活栈的变化写回挂件。读 BS3D 存档、保存玩家、每 tick 末都会先调它。 */
    public static void flush(ServerPlayer player) {
        PlayerStorage storage = storage(player);
        Live live = (Live) storage.bs3d$hand();
        SavedInventory data = storage.bs3d$storedInventory();
        if (live == null || ItemStack.matches(live.stack, live.original)) {
            return;
        }
        if (live.source != data && !untouched(player, data, live)) {
            // 这一格在新存档里也被别人改过：以存档为准，活栈的改动作废，下次读手时按新存档重建。
            storage.bs3d$setHand(null);
            return;
        }
        SavedInventory next;
        try {
            next = withSlot(player.registryAccess(), data, live.ref, live.stack);
        } catch (IllegalArgumentException invalid) {
            // 就地改成了这一格不收的东西：拿出来放进原版背包，格变空，不吞物品。
            ItemStack moved = live.stack;
            next = withSlot(player.registryAccess(), data, live.ref, ItemStack.EMPTY);
            live.stack = ItemStack.EMPTY;
            give(player, moved);
        }
        live.original = live.stack.copy();
        if (next.getBar().getSelected().equals(live.ref)) {
            live.source = next;
        } else {
            storage.bs3d$setHand(null);
        }
        storage.bs3d$setInventory(next);
    }

    /**
     * 附属按格替换挂件里的物品（例如剑鞘里的剑掉耐久、断成断剑）。先把活栈写回，再比对 expected；
     * 对不上、挂件不在身上、格序不存在或 replacement 不合这一格都返回 false，存档不变。
     * 这一格正被挂件栏当主手时主手跟着换。
     */
    public static boolean replace(ServerPlayer player, String accessoryId, int index,
                                  ItemStack expected, ItemStack replacement) {
        flush(player);
        PlayerStorage storage = storage(player);
        SavedInventory data = storage.bs3d$storedInventory();
        QuickSlotRef ref = QuickSlotRef.newBuilder().setAccessory(accessoryId).setSlot(index).build();
        Slot slot;
        try {
            slot = slot(player.registryAccess(), data, ref);
        } catch (IllegalArgumentException | IndexOutOfBoundsException missing) {
            return false;
        }
        if (!ItemStack.matches(slot.content(), expected) || !fits(slot.spec(), replacement)) {
            return false;
        }
        SavedInventory next;
        try {
            next = withSlot(player.registryAccess(), data, ref, replacement);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        // 活栈不清：下次取主手时存档引用变了，换的是这一格就照新内容重建，别的格原样沿用（不打断拉弓、进食）。
        storage.bs3d$setInventory(next);
        return true;
    }

    static SavedInventory withSlot(HolderLookup.Provider registries, SavedInventory data, QuickSlotRef ref,
                                   ItemStack stack) {
        // 只换这一格；直挂物品空了就整件离身，选中格照挂件被拿走的规则移动。
        List<QuickSlotRef> before = new ContainerTree(registries, data, new ArrayList<>()).barOrder();
        var builder = data.toBuilder();
        boolean found = false;
        for (int index = 0; index < builder.getWornAccessoriesCount(); index++) {
            var worn = builder.getWornAccessories(index);
            if (!worn.getId().equals(ref.getAccessory())) {
                continue;
            }
            found = true;
            ItemStack accessory = StackCodec.decode(worn.getStackNbt(), registries);
            if (AccessoryItems.definition(accessory) != null) {
                List<ItemStack> contents = AccessoryItems.contents(accessory, registries);
                contents.set(ref.getSlot(), stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
                AccessoryItems.setContents(accessory, contents, registries);
                builder.setWornAccessories(index, worn.toBuilder().setStackNbt(StackCodec.encode(accessory, registries)));
            } else if (stack.isEmpty()) {
                builder.removeWornAccessories(index);
            } else {
                builder.setWornAccessories(index, worn.toBuilder().setStackNbt(StackCodec.encode(stack, registries)));
            }
            break;
        }
        if (!found) {
            throw new IllegalArgumentException("挂件不在身上");
        }
        SavedInventory changed = builder.clearBar().build();
        var tree = new ContainerTree(registries, changed, new ArrayList<>());
        // 重读一遍：格内物品不合过滤会在这里拒绝。
        tree.accessories();
        QuickBar bar = ContainerTree.normalize(data.getBar(), before, tree.barOrder());
        return changed.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(Math.addExact(data.getRevision(), 1))
                .setBar(bar)
                .build();
    }

    /**
     * 切换快捷栏或改挂件栏选中格。select 为 null 时沿用上次的选中格，没有就选第一格。
     * 取到哪只手按 {@link HandUse}：主手能用就主手，不能用就副手；两只手都拿不住、身上没有挂件、
     * 挂件不在身上或格序号不存在都拒绝，存档不变。
     */
    public static void switchBar(ServerPlayer player, boolean accessory, QuickSlotRef select) {
        flush(player);
        PlayerStorage storage = storage(player);
        SavedInventory data = storage.bs3d$storedInventory();
        QuickBar bar = data.getBar();
        List<QuickSlotRef> order = new ContainerTree(player.registryAccess(), data, new ArrayList<>()).barOrder();
        var next = bar.toBuilder().setAccessory(accessory);
        if (accessory && order.isEmpty()) {
            throw new IllegalArgumentException("身上没有挂件");
        }
        if (select != null) {
            if (!order.contains(select)) {
                throw new IllegalArgumentException("挂件不在身上或没有这一格");
            }
            next.setSelected(select);
        } else if (accessory && !bar.hasSelected()) {
            next.setSelected(order.get(0));
        }
        if (accessory) {
            // 已经拿在手里的格不换手（手变成拿不住时另由 checkGrip 处理）；新取的格先问主手再问副手。
            boolean keep = bar.getAccessory() && bar.getSelected().equals(next.getSelected());
            if (!keep) {
                next.setOffHand(grippingHand(player, slot(player.registryAccess(), data, next.getSelected()).type())
                        == InteractionHand.OFF_HAND);
            }
        } else {
            next.setOffHand(false);
        }
        QuickBar changed = next.build();
        if (changed.equals(bar)) {
            return;
        }
        // 和原版滚轮换格一样，拿着挂件的手换了东西就打断这只手正在吃、拉弓、举盾。
        InteractionHand before = bar.getAccessory() ? (bar.getOffHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND) : null;
        InteractionHand after = accessory ? (changed.getOffHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND) : null;
        boolean handChanged = bar.getAccessory() != accessory || before != after
                || accessory && !bar.getSelected().equals(changed.getSelected());
        if (handChanged && player.isUsingItem()
                && (player.getUsedItemHand() == before || player.getUsedItemHand() == after)) {
            player.stopUsingItem();
        }
        storage.bs3d$setInventory(data.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .setRevision(Math.addExact(data.getRevision(), 1))
                .setBar(changed)
                .build());
        if (handChanged) {
            AccessoryDraw.Draw draw = accessory ? draw(player, changed.getSelected(), after) : null;
            AccessoryDraws.start(player, changed.getSelected(), draw);
            // 没有剪辑可播（draw 为空）时东西照样到手，一次性的照样用掉，所以内容从格里读。
            AccessoryUses.selected(player, accessory ? changed.getSelected() : null,
                    accessory ? content(player, changed.getSelected()) : ItemStack.EMPTY);
        }
    }

    /** 挂件栏激活时的选中格；原版栏为 null。 */
    static QuickSlotRef selected(ServerPlayer player) {
        QuickBar bar = storage(player).bs3d$storedInventory().getBar();
        return bar.getAccessory() ? bar.getSelected() : null;
    }

    /** 见 {@link dev.kizuna.backpack3d.api.WornAccessories#selected}。 */
    public static Optional<SelectedAccessory> selection(ServerPlayer player) {
        flush(player);
        QuickSlotRef ref = selected(player);
        if (ref == null) {
            return Optional.empty();
        }
        Slot slot = slot(player.registryAccess(), storage(player).bs3d$storedInventory(), ref);
        Identifier type = slot.type().sling()
                ? BuiltInRegistries.ITEM.getKey(slot.content().getItem()) : slot.type().id();
        return Optional.of(new SelectedAccessory(ref.getAccessory(), type, slot.type().layer(), ref.getSlot(),
                slot.content().copy(), heldBy(player), slot.type().wornUse(),
                !AccessoryDraws.drawing(player) && !AccessoryDraws.stowing(player)));
    }

    /** 身上这一格里的东西；挂件已经不在身上时为空。 */
    static ItemStack content(ServerPlayer player, QuickSlotRef ref) {
        SavedInventory data = storage(player).bs3d$storedInventory();
        boolean worn = data.getWornAccessoriesList().stream().anyMatch(value -> value.getId().equals(ref.getAccessory()));
        return worn ? slot(player.registryAccess(), data, ref).content() : ItemStack.EMPTY;
    }

    private static AccessoryDraw.Draw draw(ServerPlayer player, QuickSlotRef ref, InteractionHand hand) {
        SavedInventory data = storage(player).bs3d$storedInventory();
        Slot slot = slot(player.registryAccess(), data, ref);
        // 给挎包让了位的挂件换了地方，手要伸到新地方去。
        AccessoryType type = slot.type().drawnBeside(WornEquipmentSync.slingSides(data, player.registryAccess()));
        if (type.wornUse() && player.getMainArm() == HumanoidArm.LEFT) {
            // 惯用左手的人播什么剪辑都会左右镜像：给另一侧那段，镜像过来动的正是戴着它的手臂。没有就不播、立刻到手。
            type = type.mirroredClips();
            if (type == null) {
                return null;
            }
        }
        return new AccessoryDraw.Draw(ref.getAccessory(), type, ref.getSlot(), slot.content().copy(), hand);
    }

    /** 手里这一格此刻的声明，收回时用；原版栏或没有能播的剪辑为 null。 */
    static AccessoryDraw.Draw heldDraw(ServerPlayer player) {
        flush(player);
        QuickSlotRef ref = selected(player);
        return ref == null ? null : draw(player, ref, heldBy(player));
    }

    /** 挂件栏激活、选中格是 worn_use 的挂件时，它戴在哪条手臂对应的那只手；否则为 null。 */
    static InteractionHand wornHand(ServerPlayer player) {
        // 每名观察者每刻都会问：从活栈里取类型，存档没变就不重新解码。
        Live live = live(player);
        return live == null ? null : hand(player, live.type);
    }

    private static InteractionHand hand(ServerPlayer player, AccessoryType type) {
        if (!type.wornUse()) {
            return null;
        }
        return type.arm() == player.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
    }

    /**
     * 取东西用哪只手：主手能用用主手，否则副手；两只手都拿不住时拒绝。
     * worn_use 的挂件只认它戴着的那只手，不能用就拒绝，不换手。
     */
    private static InteractionHand grippingHand(ServerPlayer player, AccessoryType type) {
        InteractionHand worn = hand(player, type);
        if (worn != null) {
            if (!HandUse.check(player, worn).usable()) {
                throw new IllegalArgumentException("戴着它的那只手用不了");
            }
            return worn;
        }
        HandUse.Verdict main = HandUse.check(player, InteractionHand.MAIN_HAND);
        if (main.usable()) {
            return InteractionHand.MAIN_HAND;
        }
        if (HandUse.check(player, InteractionHand.OFF_HAND).usable()) {
            return InteractionHand.OFF_HAND;
        }
        throw new IllegalArgumentException("两只手都拿不住东西");
    }

    /**
     * 每刻末：拿着挂件里东西的那只手变成拿不住了，东西脱手掉在脚边，挂件里那一格变空，回到原版栏。
     * 还没到手（取用途中）、正在收回、或东西本来就戴在手臂上用的，只回原版栏，东西留在挂件里。
     */
    static void checkGrip(ServerPlayer player) {
        InteractionHand hand = heldBy(player);
        if (hand == null || !player.isAlive()) {
            return;
        }
        InteractionHand worn = wornHand(player);
        if (worn != null && worn != hand) {
            // 用着的时候改了惯用手设置：主手、副手对调了，和手臂对不上，回原版栏。
            switchBar(player, false, null);
            return;
        }
        HandUse.Verdict verdict = HandUse.check(player, hand);
        if (verdict.usable()) {
            return;
        }
        if (worn == null && !AccessoryDraws.drawing(player) && !AccessoryDraws.stowing(player)) {
            flush(player);
            PlayerStorage storage = storage(player);
            SavedInventory data = storage.bs3d$storedInventory();
            QuickSlotRef ref = data.getBar().getSelected();
            ItemStack held = slot(player.registryAccess(), data, ref).content();
            if (!held.isEmpty()) {
                player.stopUsingItem();
                storage.bs3d$setInventory(withSlot(player.registryAccess(), data, ref, ItemStack.EMPTY));
                storage.bs3d$setHand(null);
                player.drop(held.copy(), false, true);
            }
        }
        if (active(player)) {
            switchBar(player, false, null);
        }
        player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(verdict.reason()));
    }

    /**
     * F 键：从挂件拿到手里的东西是绑定的，不和副手互换，什么都不动；换装只在 BS3D 界面里。Q 照原版丢得出去。
     *
     * @return 是否交换了，总是 false
     */
    public static boolean swapOffhand(ServerPlayer player) {
        if (live(player) == null) {
            throw new IllegalStateException("挂件栏没有激活");
        }
        return false;
    }

    private static Slot slot(HolderLookup.Provider registries, SavedInventory data, QuickSlotRef ref) {
        for (var worn : data.getWornAccessoriesList()) {
            if (!worn.getId().equals(ref.getAccessory())) {
                continue;
            }
            ItemStack stack = StackCodec.decode(worn.getStackNbt(), registries);
            AccessoryType type = AccessoryItems.definition(stack);
            if (type != null) {
                type = type.on(worn.getLayer());
                if (type == null) {
                    throw new IllegalArgumentException("挂件层与真实物品不一致");
                }
                return new Slot(AccessoryItems.contents(stack, registries).get(ref.getSlot()),
                        type.slots().get(ref.getSlot()), type);
            }
            type = AccessoryItems.type(stack);
            if (type == null) {
                type = dev.kizuna.backpack3d.item.SlingRules.retained(stack, worn.getLayer());
            }
            return new Slot(stack, type.slots().get(0), type);
        }
        throw new IllegalArgumentException("挂件栏选中格不在身上");
    }

    /**
     * 活栈读出之后存档被别人换过（例如医疗附属读满时先写身上的绷带、再扣手里那一件）：
     * 挂件栏还选着这一格、这一格内容仍是读出时的样子，活栈的改动就照样写进新存档。
     */
    private static boolean untouched(ServerPlayer player, SavedInventory data, Live live) {
        QuickBar bar = data.getBar();
        if (!bar.getAccessory() || !bar.getSelected().equals(live.ref)) {
            return false;
        }
        try {
            return ItemStack.matches(slot(player.registryAccess(), data, live.ref).content(), live.original);
        } catch (IllegalArgumentException | IndexOutOfBoundsException gone) {
            return false;
        }
    }

    private static PlayerStorage storage(ServerPlayer player) {
        return (PlayerStorage) player;
    }

    private record Slot(ItemStack content, QuickSlotSpec spec, AccessoryType type) {}

    /** 一位玩家当前挂件格的活栈；source 是它对应的存档引用，original 是上次写回时的内容。 */
    static final class Live {
        private final QuickSlotRef ref;
        private ItemStack stack;
        private ItemStack original;
        private QuickSlotSpec spec;
        private AccessoryType type;
        private SavedInventory source;

        Live(QuickSlotRef ref, ItemStack stack, ItemStack original, QuickSlotSpec spec, AccessoryType type,
             SavedInventory source) {
            this.ref = ref;
            this.stack = stack;
            this.original = original;
            this.spec = spec;
            this.type = type;
            this.source = source;
        }
    }
}
