package dev.kizuna.backpack3d.service;

import dev.kizuna.backpack3d.item.AccessoryItems;
import dev.kizuna.backpack3d.item.AccessoryLayers;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.QuickSlots;
import dev.kizuna.backpack3d.item.SlingRules;
import dev.kizuna.backpack3d.item.ArmorLayers;
import dev.kizuna.backpack3d.protocol.PlayerSlots;
import dev.kizuna.backpack3d.item.WaistHangs;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.item.WearableLayers;
import dev.kizuna.backpack3d.item.WearableRemoval;
import dev.kizuna.backpack3d.protocol.CarriedOrder;
import dev.kizuna.backpack3d.protocol.OrthogonalRotation;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Accessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.AccessorySlot;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Cell;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Container;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickBar;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornAccessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornWearable;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Wearable;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** 一次事务的容器树副本；所有内容最终写回所属的真实容器物品，禁止跨物品悬挂库存。 */
public final class ContainerTree {
    private static final String CARRIED_FULL = "随身容器里放不下";
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Set<String> itemIds = new HashSet<>();
    private final List<Node> roots = new ArrayList<>();
    private final List<WearableNode> wearableRoots = new ArrayList<>();
    private final Map<String, WearableNode> wearableNodes = new LinkedHashMap<>();
    private final List<AccessoryNode> accessoryRoots = new ArrayList<>();
    private final Map<String, AccessoryNode> accessoryNodes = new LinkedHashMap<>();
    // 读入时挂件栏的格序，挂件被拿走后按它找相邻格。
    private final List<QuickSlotRef> initialBar;
    private final QuickBar bar;
    private final Set<String> rootIds = new HashSet<>();
    private final List<ItemStack> inventory;
    private final Map<String, ItemStack> ground;
    private final int waistLimit;
    private final HolderLookup.Provider registries;

    public ContainerTree(HolderLookup.Provider registries, SavedInventory data, List<ItemStack> inventory) {
        this(registries, data, inventory, new LinkedHashMap<>());
    }

    public ContainerTree(
            HolderLookup.Provider registries,
            SavedInventory data,
            List<ItemStack> inventory,
            Map<String, ItemStack> ground) {
        // 调用者提供的槽位列表属于本次候选，解析期间不修改玩家真实库存。
        this.registries = registries;
        this.inventory = inventory;
        this.ground = ground;
        waistLimit = waistLimit(data);
        readWorn(data);
        initialBar = barOrder();
        bar = data.getBar();
        readInventory();
        for (var entry : ground.entrySet()) {
            Node root = read(entry.getValue(), null, 0);
            if (!root.id.equals(entry.getKey())) {
                throw new IllegalArgumentException("地面容器身份不一致");
            }
            requireRootIdentity(root.id);
            root.grounded = true;
            roots.add(root);
        }
        validateEquipment();
        requireBar(bar);
    }

    private void requireBar(QuickBar value) {
        // 选中格必须指向身上挂件的真实格；挂件栏激活时必须有选中格。
        if (value.getAccessory() && !value.hasSelected()) {
            throw new IllegalArgumentException("挂件栏激活却没有选中格");
        }
        if (value.hasSelected() && !initialBar.contains(value.getSelected())) {
            throw new IllegalArgumentException("挂件栏选中格不在身上");
        }
    }

    private void readWorn(SavedInventory data) {
        // 两种装备都从真实栈恢复；外观层必须与服务端注册类型完全一致。
        for (WornContainer worn : data.getWornList()) {
            Node root = read(StackCodec.decode(worn.getStackNbt(), registries), null, 0);
            requireRootIdentity(root.id);
            root.mount = worn.getMount();
            root.angle = worn.getWaistAngleDegrees();
            roots.add(root);
        }
        for (WornWearable worn : data.getWornWearablesList()) {
            ItemStack stack = StackCodec.decode(worn.getStackNbt(), registries);
            WearableNode root = readWearable(stack, worn.getBaseSize());
            if (!root.id.equals(worn.getId()) || !root.type.slots().equals(worn.getSlotsList())) {
                throw new IllegalArgumentException("穿戴物品身份或外观层与真实物品不一致");
            }
            requireRootIdentity(root.id);
            wearableRoots.add(root);
        }
        for (WornAccessory worn : data.getWornAccessoriesList()) {
            ItemStack stack = StackCodec.decode(worn.getStackNbt(), registries);
            AccessoryNode root = readAccessory(stack, worn.getBaseSize(), worn.getId(), worn.getLayer());
            if (!root.type.layer().equals(worn.getLayer())) {
                throw new IllegalArgumentException("挂件层与真实物品不一致");
            }
            requireRootIdentity(root.id);
            accessoryRoots.add(root);
        }
    }

    private AccessoryNode readAccessory(ItemStack stack, Size size, String wornId, String wornLayer) {
        // 登记挂件的身份在物品里；直挂物品没有，身份只记在身上的存档里。
        if (stack.getCount() != 1) {
            throw new IllegalArgumentException("不是有效的单件挂件");
        }
        if (size.getWidth() < 1 || size.getHeight() < 1 || size.getDepth() < 1) {
            throw new IllegalArgumentException("挂件收纳占格必须为正整数");
        }
        AccessoryType type = AccessoryItems.definition(stack);
        String id;
        if (type != null) {
            id = AccessoryItems.identity(stack);
            AccessoryItems.contents(stack, registries);
            if (wornId != null) {
                if (!wornId.equals(id)) {
                    throw new IllegalArgumentException("挂件身份与真实物品不一致");
                }
                // 能戴两侧的挂件照存档的层取那一侧的声明。
                type = type.on(wornLayer);
                if (type == null) {
                    throw new IllegalArgumentException("挂件层与真实物品不一致");
                }
            }
        } else {
            if (wornId == null) {
                throw new IllegalArgumentException("不是能挂在身上的物品");
            }
            type = SlingRules.match(stack);
            if (type == null) {
                // 数据包撤掉了规则：照存档的层留在身上，玩家仍能取下，不让存档读不进来。
                type = SlingRules.retained(stack, wornLayer);
            }
            id = wornId;
        }
        var node = new AccessoryNode(id, stack.copy(), type, size);
        if (nodes.containsKey(id) || wearableNodes.containsKey(id) || accessoryNodes.putIfAbsent(id, node) != null) {
            throw new IllegalArgumentException("挂件身份重复");
        }
        return node;
    }

    private void readInventory() {
        // 仅初始化候选副本，失败或放弃候选不会给原库存改写身份。
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (ContainerItems.definition(stack) != null) {
                ItemStack initialized = stack.copy();
                ContainerItems.initializeStack(initialized);
                inventory.set(slot, initialized);
                Node root = read(initialized, null, 0);
                requireRootIdentity(root.id);
                root.playerSlot = slot;
                roots.add(root);
            } else if (WearableItems.definition(stack) != null) {
                ItemStack initialized = stack.copy();
                WearableItems.initializeStack(initialized);
                inventory.set(slot, initialized);
                WearableNode root = readWearable(initialized, Volumes.UNIT);
                requireRootIdentity(root.id);
                root.playerSlot = slot;
                wearableRoots.add(root);
            } else if (AccessoryItems.definition(stack) != null) {
                ItemStack initialized = stack.copy();
                AccessoryItems.initializeStack(initialized);
                inventory.set(slot, initialized);
                AccessoryNode root = readAccessory(initialized, Volumes.UNIT, null, "");
                requireRootIdentity(root.id);
                root.playerSlot = slot;
                accessoryRoots.add(root);
            }
        }
    }

    public static int waistLimit(SavedInventory data) {
        // 缺省和显式零含义不同：零表示禁用腰挂，不能用零值回退默认数量。
        int limit =
                data.hasWaistLimit() ? data.getWaistLimit() : ContainerItems.DEFAULT_WAIST_LIMIT;
        if (limit < 0 || limit > ContainerItems.MAX_WAIST_LIMIT) {
            throw new IllegalArgumentException("腰部携带数量上限无效");
        }
        return limit;
    }

    private Node read(ItemStack stack, Node parent, int depth) {
        // 同一棵树中容器身份必须唯一；同时限制深度和数量，避免循环或嵌套数据耗尽资源。
        var type = ContainerItems.definition(stack);
        if (type == null || stack.getCount() != 1) {
            throw new IllegalArgumentException("不是有效的单件容器物品");
        }
        if (depth > ContainerItems.MAX_NESTING_DEPTH
                || nodes.size() >= ContainerItems.MAX_CONTAINERS) {
            throw new IllegalArgumentException("容器嵌套层数或数量超过上限");
        }
        String id = ContainerItems.identity(stack);
        if (nodes.containsKey(id) || wearableNodes.containsKey(id) || accessoryNodes.containsKey(id)) {
            throw new IllegalArgumentException("容器身份重复，无法确定唯一库存");
        }
        Node node = new Node(id, stack.copy(), type, parent);
        nodes.put(id, node);
        readContents(node, depth);
        return node;
    }

    private void readContents(Node node, int depth) {
        // 内景普通物品、容器与穿戴物共享实例身份校验，穿戴物收纳后仍保留原类型。
        String id = node.id;
        var type = node.type;
        ItemStack stack = node.stack;
        var contents = ContainerItems.contents(stack);
        for (Item item : contents.getItemsList()) {
            if (!TransferService.validId(item.getId()) || rootIds.contains(item.getId())
                    || !itemIds.add(item.getId())) {
                throw new IllegalArgumentException("容器物品实例身份无效或重复");
            }
            if (!item.getContainer().equals(id)
                    || !Volumes.fits(
                            contents.getItemsList(),
                            id,
                            type.inside(),
                            item.getCell(),
                            item.getSize(),
                            item.getId())) {
                throw new IllegalArgumentException("容器内物品越界或重叠");
            }
            Size expected = OrthogonalRotation.size(Volumes.baseSize(item), item.getOrientation());
            if (!expected.equals(item.getSize())) {
                throw new IllegalArgumentException("物品朝向和尺寸不一致");
            }
            node.entries.add(readEntry(item, node, depth));
        }
    }

    private Entry readEntry(Item item, Node parent, int depth) {
        // 嵌套物品的实例 UUID 必须与真实栈一致，不能用内景条目伪装另一件装备。
        ItemStack stack = StackCodec.decode(item.getStackNbt(), registries);
        if (ContainerItems.definition(stack) != null) {
            Node child = read(stack, parent, depth + 1);
            if (!item.getId().equals(child.id) || !Volumes.baseSize(item).equals(child.type.outside())) {
                throw new IllegalArgumentException("容器实物身份或外部占格不一致");
            }
            return new Entry(item, child);
        }
        if (WearableItems.definition(stack) != null) {
            WearableNode child = readWearable(stack, Volumes.baseSize(item));
            if (!item.getId().equals(child.id)) {
                throw new IllegalArgumentException("穿戴物品实物身份不一致");
            }
            return new Entry(item, child);
        }
        if (AccessoryItems.definition(stack) != null) {
            AccessoryNode child = readAccessory(stack, Volumes.baseSize(item), null, "");
            if (!item.getId().equals(child.id)) {
                throw new IllegalArgumentException("挂件实物身份不一致");
            }
            return new Entry(item, null, null, child);
        }
        return new Entry(item, null, null);
    }

    private WearableNode readWearable(ItemStack stack, Size size) {
        // 穿戴物没有内部容器；收纳尺寸沿用进入装备层前的服务器尺寸。
        var type = WearableItems.definition(stack);
        if (type == null || stack.getCount() != 1) {
            throw new IllegalArgumentException("不是有效的单件穿戴物品");
        }
        if (size.getWidth() < 1 || size.getHeight() < 1 || size.getDepth() < 1) {
            throw new IllegalArgumentException("穿戴物品收纳占格必须为正整数");
        }
        String id = WearableItems.identity(stack);
        var node = new WearableNode(id, stack.copy(), type, size);
        if (nodes.containsKey(id) || accessoryNodes.containsKey(id) || wearableNodes.putIfAbsent(id, node) != null) {
            throw new IllegalArgumentException("穿戴物品身份重复");
        }
        return node;
    }

    private void requireRootIdentity(String id) {
        if (!TransferService.validId(id) || itemIds.contains(id) || !rootIds.add(id)) {
            throw new IllegalArgumentException("装备物品身份无效或重复");
        }
    }

    private Node node(String id) {
        // 快照之后目标可能被原版槽位操作移走，事务必须重新确认它仍属于玩家。
        Node node = nodes.get(id);
        if (node == null) {
            throw new IllegalArgumentException("目标容器不存在或已移走");
        }
        return node;
    }

    public Entry take(String itemId) {
        // 装备根物品与容器内部物品走同一移动流程，取走容器会携带整个子树。
        for (Node root : List.copyOf(roots)) {
            if (!root.grounded && root.playerSlot < 0 && root.id.equals(itemId)) {
                roots.remove(root);
                return new Entry(display(root, Volumes.WORN), root);
            }
        }
        for (WearableNode root : List.copyOf(wearableRoots)) {
            if (root.playerSlot < 0 && root.id.equals(itemId)) {
                wearableRoots.remove(root);
                return new Entry(display(root, Volumes.WORN), root);
            }
        }
        for (AccessoryNode root : List.copyOf(accessoryRoots)) {
            if (root.playerSlot < 0 && root.id.equals(itemId)) {
                // 直挂物品脱下就是普通物品；登记挂件连同格内物品整件取走。
                accessoryRoots.remove(root);
                if (root.type.sling()) {
                    return new Entry(display(root, Volumes.WORN), null, null);
                }
                return new Entry(display(root, Volumes.WORN), null, null, root);
            }
        }
        for (Node node : nodes.values()) {
            for (int index = 0; index < node.entries.size(); index++) {
                Entry entry = node.entries.get(index);
                if (entry.item.getId().equals(itemId)) {
                    node.entries.remove(index);
                    int position = index;
                    entry.origin = rest -> node.entries.add(position, rest);
                    return entry;
                }
            }
        }
        throw new IllegalArgumentException("物品已不存在");
    }

    public void replace(String itemId, ItemStack replacement) {
        // 只改写随身树里的普通物品：同种物品的较少数量、同一件改了组件内容，或整件取走（空栈）。
        // 格位、朝向、占格和实例 UUID 都不变；容器、穿戴物和地面库存必须走移动流程。
        for (Node node : nodes.values()) {
            for (int index = 0; index < node.entries.size(); index++) {
                Entry entry = node.entries.get(index);
                if (!entry.item.getId().equals(itemId)) {
                    continue;
                }
                if (root(node).grounded) {
                    throw new IllegalArgumentException("地面背包里的物品不能改写");
                }
                if (entry.container != null || entry.wearable != null || entry.accessory != null) {
                    throw new IllegalArgumentException("容器、穿戴物品和挂件不能改写");
                }
                if (replacement.isEmpty()) {
                    node.entries.remove(index);
                    return;
                }
                ItemStack original = StackCodec.decode(entry.item.getStackNbt(), registries);
                if (replacement.getItem() != original.getItem() || replacement.getCount() > original.getCount()) {
                    throw new IllegalArgumentException("只能换成同种物品、数量不多于原来的栈");
                }
                entry.item = entry.item.toBuilder()
                        .setStackNbt(StackCodec.encode(replacement, registries))
                        .build();
                return;
            }
        }
        throw new IllegalArgumentException("物品已不存在");
    }

    /** 腰上袋子的一个单位格换成 stack（空栈为清空）；格里原来是同种物品时沿用它的实例 UUID，换了别的物品才新发一个。 */
    void setUnit(String containerId, Cell cell, ItemStack stack) {
        Node node = node(containerId);
        if (node.parent != null || node.playerSlot >= 0 || node.grounded || !node.type.waist()) {
            throw new IllegalArgumentException("袋子没有挂在腰上");
        }
        if (stack.getCount() > stack.getMaxStackSize() || ContainerItems.definition(stack) != null
                || WearableItems.definition(stack) != null || AccessoryItems.definition(stack) != null) {
            throw new IllegalArgumentException("小袋的单位格只收不超堆叠的普通物品");
        }
        String itemId = UUID.randomUUID().toString();
        for (Entry entry : node.entries) {
            if (!Volumes.overlaps(entry.item.getCell(), entry.item.getSize(), cell, Volumes.UNIT)) {
                continue;
            }
            if (entry.container != null || entry.wearable != null || entry.accessory != null
                    || !entry.item.getSize().equals(Volumes.UNIT)) {
                throw new IllegalArgumentException("这一格装着别的东西");
            }
            if (StackCodec.decode(entry.item.getStackNbt(), registries).getItem() == stack.getItem()) {
                itemId = entry.item.getId();
            }
            node.entries.remove(entry);
            break;
        }
        if (stack.isEmpty()) {
            return;
        }
        List<Item> items = node.entries.stream().map(value -> value.item).toList();
        if (!Volumes.fits(items, node.id, node.type.inside(), cell, Volumes.UNIT, "")) {
            throw new IllegalArgumentException("袋子没有这一格");
        }
        node.entries.add(new Entry(Item.newBuilder()
                .setId(itemId)
                .setContainer(node.id)
                .setCell(cell)
                .setSize(Volumes.UNIT)
                .setBaseSize(Volumes.UNIT)
                .setStackNbt(StackCodec.encode(stack, registries))
                .build(), null, null));
    }

    private static Node root(Node node) {
        Node root = node;
        while (root.parent != null) {
            root = root.parent;
        }
        return root;
    }

    public Entry takePlayer(int slot, ItemStack stack, String itemId, Size size) {
        // 原版来源的完整内容已由指纹验证，容器保留自己的 UUID，不用操作号改写身份。
        PlayerSource source = takePlayerSource(slot, stack, itemId, size);
        Size storedSize = source.size();
        inventory.set(slot, ItemStack.EMPTY);
        Item item = Item.newBuilder()
                .setId(source.id())
                .setContainer(Volumes.PLAYER)
                .setStackNbt(StackCodec.encode(source.stack(), registries))
                .setBaseSize(storedSize)
                .setSize(storedSize)
                .build();
        Entry entry = new Entry(item, source.container(), source.wearable(), source.accessory());
        entry.origin = rest -> inventory.set(slot, stack(rest));
        return entry;
    }

    private PlayerSource takePlayerSource(int slot, ItemStack stack, String itemId, Size size) {
        // 已初始化的候选栈保留真实身份，普通物品才使用本次操作分配的实例 ID。
        if (ContainerItems.definition(stack) != null) {
            ItemStack initialized = inventory.get(slot);
            Node container = node(ContainerItems.identity(initialized));
            roots.remove(container);
            return new PlayerSource(container.id, container.type.outside(), initialized, container, null, null);
        }
        if (WearableItems.definition(stack) != null) {
            ItemStack initialized = inventory.get(slot);
            String wearableId = WearableItems.identity(initialized);
            WearableNode wearable = wearableNode(wearableId);
            wearableRoots.remove(wearable);
            wearable.size = size;
            return new PlayerSource(wearable.id, size, initialized, null, wearable, null);
        }
        if (AccessoryItems.definition(stack) != null) {
            ItemStack initialized = inventory.get(slot);
            AccessoryNode accessory = accessoryNode(AccessoryItems.identity(initialized));
            accessoryRoots.remove(accessory);
            accessory.size = size;
            return new PlayerSource(accessory.id, size, initialized, null, null, accessory);
        }
        return new PlayerSource(itemId, size, stack, null, null, null);
    }

    private record PlayerSource(
            String id, Size size, ItemStack stack, Node container, WearableNode wearable, AccessoryNode accessory) {}

    public ItemStack stack(Entry entry) {
        return entry.container == null
                ? StackCodec.decode(entry.item.getStackNbt(), registries)
                : pack(entry.container);
    }

    /**
     * 放进指定的容器。指定了格子、那一格又被没满的同种物品占着时并进去；自动寻位先补满这件容器里没满的同种物品，再找空位。
     * 并不完又没有空位的那部分退回来源；一个都放不进去时整笔拒绝。
     */
    public void place(Entry entry, MoveRequest request) {
        // 先沿目标父链拒绝自身和子孙，再计算真实三维占格；体积更大时不能靠嵌套绕过。
        Node target = node(request.getTarget());
        for (Node ancestor = target; ancestor != null; ancestor = ancestor.parent) {
            if (ancestor == entry.container) {
                throw new IllegalArgumentException("不能把容器放进自身或它的子容器");
            }
        }
        Size base = Volumes.baseSize(entry.item);
        int orientation = request.getOrientation();
        Size rotated = OrthogonalRotation.size(base, orientation);
        if (request.getAutoPlace()) {
            // 自动寻位：位置由服务器定；允许试遍朝向时朝向也由服务器定。
            Filled filled = topUp(entry, target.entries);
            if (filled != Filled.ALL) {
                Fit fit = firstFit(target, base, orientation, request.getAnyOrientation());
                settle(entry, target, fit, filled, target.type.title() + "里放不下");
            }
            return;
        }
        Cell cell = request.getCell();
        List<Item> items = target.entries.stream().map(value -> value.item).toList();
        if (Volumes.fits(items, target.id, target.type.inside(), cell, rotated, "")) {
            put(entry, target, new Fit(cell, orientation));
            return;
        }
        Entry held = occupant(target, cell);
        if (held == null || !sameKind(held, entry)) {
            throw new IllegalArgumentException("目标格被占用或空间不足");
        }
        switch (topUp(entry, List.of(held))) {
            case NONE -> throw new IllegalArgumentException("这一组已经满了");
            case PART -> entry.origin.accept(entry);
            case ALL -> { }
        }
    }

    private static Entry occupant(Node target, Cell cell) {
        for (Entry entry : target.entries) {
            if (Volumes.overlaps(entry.item.getCell(), entry.item.getSize(), cell, Volumes.UNIT)) {
                return entry;
            }
        }
        return null;
    }

    private boolean sameKind(Entry first, Entry second) {
        return first.plain() && second.plain() && ItemStack.isSameItemSameComponents(stack(first), stack(second));
    }

    /** 要存的这一组并进已有的同种物品以后还剩多少。 */
    private enum Filled { NONE, PART, ALL }

    private Filled topUp(Entry entry, List<Entry> candidates) {
        // 占格只看物品种类，不随数量变，并进去的那组格位、朝向和实例 UUID 都不动；清单里的 max_count 就是物品自己的堆叠上限。
        if (!entry.plain()) {
            return Filled.NONE;
        }
        ItemStack moving = stack(entry);
        int before = moving.getCount();
        for (Entry held : candidates) {
            if (!held.plain()) {
                continue;
            }
            ItemStack stack = stack(held);
            int count = Math.min(stack.getMaxStackSize() - stack.getCount(), moving.getCount());
            if (count <= 0 || !ItemStack.isSameItemSameComponents(stack, moving)) {
                continue;
            }
            stack.grow(count);
            held.item = held.item.toBuilder().setStackNbt(StackCodec.encode(stack, registries)).build();
            moving.shrink(count);
            if (moving.isEmpty()) {
                return Filled.ALL;
            }
        }
        if (moving.getCount() == before) {
            return Filled.NONE;
        }
        entry.item = entry.item.toBuilder().setStackNbt(StackCodec.encode(moving, registries)).build();
        return Filled.PART;
    }

    private void settle(Entry entry, Node target, Fit fit, Filled filled, String refusal) {
        // 已经并掉一部分、剩下的没有别处可去：留在来源，不算失败。
        if (filled == Filled.PART && (fit == null || isAt(entry, target, fit))) {
            entry.origin.accept(entry);
            return;
        }
        if (fit == null) {
            throw new IllegalArgumentException(refusal);
        }
        put(entry, target, fit);
    }

    private static boolean isAt(Entry entry, Node target, Fit fit) {
        return entry.item.getContainer().equals(target.id)
                && entry.item.getCell().equals(fit.cell())
                && entry.item.getOrientation() == fit.orientation();
    }

    /** 放到已经核过放得下的位置。 */
    private static void put(Entry entry, Node target, Fit fit) {
        if (isAt(entry, target, fit)) {
            throw new IllegalArgumentException("物品已经位于此处");
        }
        Size base = Volumes.baseSize(entry.item);
        entry.item =
                entry.item.toBuilder()
                        .setContainer(target.id)
                        .setCell(fit.cell())
                        .setBaseSize(base)
                        .setSize(OrthogonalRotation.size(base, fit.orientation()))
                        .setOrientation(fit.orientation())
                        .build();
        if (entry.container != null) {
            entry.container.parent = target;
            entry.container.playerSlot = -1;
        }
        if (entry.wearable != null) {
            entry.wearable.playerSlot = -1;
        }
        if (entry.accessory != null) {
            entry.accessory.playerSlot = -1;
        }
        target.entries.add(entry);
    }

    /** 存进随身容器，只给朝向：不试别的朝向，没有优先容器。 */
    public void placeCarried(Entry entry, int orientation) {
        placeCarried(entry, MoveRequest.newBuilder().setOrientation(orientation).build());
    }

    /**
     * 存进随身容器，位置由服务器定。先试 request.preferred 那件（玩家设成「优先存入」的），
     * 再按身上根容器的固定先后：腰挂按腰角从正前起，然后胸前，最后背后（和简化面板从上到下的顺序一样）。
     * 先按这个顺序补满各件容器（连同里面的子容器）里没满的同种物品，剩下的再找空位；找不到空位时剩下的退回来源。
     * 每件容器先试 request.orientation；request.any_orientation 时放不下再依次试其余朝向。不读取客户端切片范围。
     */
    public void placeCarried(Entry entry, MoveRequest request) {
        Size base = Volumes.baseSize(entry.item);
        // 朝向号无效时先在这里拒绝，不带着它去试每件容器。
        OrthogonalRotation.size(base, request.getOrientation());
        List<Node> targets = new ArrayList<>();
        Node preferred = nodes.get(request.getPreferred());
        if (preferred != null && reachable(preferred) && !inside(preferred, entry.container)) {
            targets.add(preferred);
        }
        roots.stream()
                .filter(node -> node.playerSlot < 0 && !node.grounded && node != entry.container)
                .sorted(CarriedOrder.comparing(node -> node.mount, node -> node.angle))
                .filter(node -> !targets.contains(node))
                .forEach(targets::add);
        List<Entry> held = new ArrayList<>();
        targets.forEach(target -> collectEntries(target, held));
        Filled filled = topUp(entry, held);
        if (filled == Filled.ALL) {
            return;
        }
        for (Node target : targets) {
            Fit fit = firstFit(target, base, request.getOrientation(), request.getAnyOrientation());
            if (fit != null) {
                settle(entry, target, fit, filled, CARRIED_FULL);
                return;
            }
        }
        settle(entry, null, null, filled, CARRIED_FULL);
    }

    private static void collectEntries(Node node, List<Entry> result) {
        // 先这件容器自己的，再它里面的子容器。
        result.addAll(node.entries);
        for (Entry entry : node.entries) {
            if (entry.container != null) {
                collectEntries(entry.container, result);
            }
        }
    }

    /** 找到的位置和用的朝向。 */
    private record Fit(Cell cell, int orientation) {}

    private static Fit firstFit(Node target, Size base, int orientation, boolean anyOrientation) {
        // 朝向号不同、转出来的占格却一样的只试一次：24 个朝向最多 6 种占格。
        List<Item> items = target.entries.stream().map(value -> value.item).toList();
        Set<Size> tried = new HashSet<>();
        int count = anyOrientation ? OrthogonalRotation.COUNT : 1;
        for (int step = 0; step < count; step++) {
            // 第一个试请求给的朝向，然后 0..23 里跳过它，顺序固定。
            int candidate;
            if (step == 0) {
                candidate = orientation;
            } else if (step <= orientation) {
                candidate = step - 1;
            } else {
                candidate = step;
            }
            Size rotated = OrthogonalRotation.size(base, candidate);
            if (!tried.add(rotated)) {
                continue;
            }
            try {
                return new Fit(Volumes.firstFree(items, target.id, target.type.inside(), rotated, ""), candidate);
            } catch (IllegalArgumentException full) {
                // 这个朝向放不下，试下一个。
            }
        }
        return null;
    }

    /** 这件容器在身上或在已取得访问的地面背包里（含它们里面的子容器）；躺在原版槽位里的不算。 */
    private static boolean reachable(Node node) {
        Node root = node;
        while (root.parent != null) {
            root = root.parent;
        }
        return root.playerSlot < 0;
    }

    /** node 是 container 自己或它里面的子孙容器；container 为 null（来源不是容器）时为 false。 */
    private static boolean inside(Node node, Node container) {
        for (Node ancestor = node; ancestor != null; ancestor = ancestor.parent) {
            if (ancestor == container) {
                return container != null;
            }
        }
        return false;
    }

    public void wear(Entry entry, Placement placement) {
        // 可装备部位由物品类型限定；腰环角度和数量属于玩家服务器状态。
        if (entry.container != null) {
            wearContainer(entry.container, placement);
        } else if (entry.accessory != null) {
            wearAccessory(entry.accessory, placement);
        } else if (entry.wearable != null) {
            wearWearable(entry.wearable, placement);
        } else {
            wearSling(entry, placement);
        }
        validateEquipment();
    }

    private static AccessoryType requireAccessoryPlacement(AccessoryType type, Placement placement) {
        // 挂件只按自己声明的层就位（写了 other_side 的有两层可选），不接受腰环挂点或别的层。
        AccessoryType placed = type.on(placement.getWearableLayer());
        if (placement.getMount() != Mount.MOUNT_DEFAULT || placement.hasWaistAngleDegrees() || placed == null) {
            throw new IllegalArgumentException("这个物品不能装备到该部位");
        }
        return placed;
    }

    private void wearAccessory(AccessoryNode node, Placement placement) {
        node.type = requireAccessoryPlacement(node.type, placement);
        node.playerSlot = -1;
        accessoryRoots.add(node);
    }

    private void wearSling(Entry entry, Placement placement) {
        // 命中直挂规则的普通物品：物品原样挂上，身份用这次的物品条目 ID，不写进物品。
        ItemStack stack = StackCodec.decode(entry.item.getStackNbt(), registries);
        AccessoryType type = SlingRules.match(stack);
        if (type == null) {
            throw new IllegalArgumentException("这个物品不能装备到该部位");
        }
        requireAccessoryPlacement(type, placement);
        var node = new AccessoryNode(entry.item.getId(), stack, type, Volumes.baseSize(entry.item));
        if (nodes.containsKey(node.id) || wearableNodes.containsKey(node.id)
                || accessoryNodes.putIfAbsent(node.id, node) != null) {
            throw new IllegalArgumentException("挂件身份重复");
        }
        accessoryRoots.add(node);
    }

    /** 从身上挂件的一格取出整格物品；直挂物品取出即整件离身。 */
    public Entry takeQuick(QuickSlotRef ref, String itemId, Function<ItemStack, Size> sizes) {
        AccessoryNode node = wornAccessory(ref);
        if (node.type.sling()) {
            accessoryRoots.remove(node);
            Item item = display(node, Volumes.QUICK);
            return new Entry(item, null, null);
        }
        List<ItemStack> contents = AccessoryItems.contents(node.stack, registries);
        ItemStack taken = contents.get(ref.getSlot());
        if (taken.isEmpty()) {
            throw new IllegalArgumentException("这一格是空的");
        }
        contents.set(ref.getSlot(), ItemStack.EMPTY);
        AccessoryItems.setContents(node.stack, contents, registries);
        Size size = sizes.apply(taken);
        Item item = Item.newBuilder()
                .setId(itemId)
                .setContainer(Volumes.QUICK)
                .setStackNbt(StackCodec.encode(taken, registries))
                .setBaseSize(size)
                .setSize(size)
                .build();
        Entry entry = new Entry(item, null, null);
        entry.origin = rest -> {
            contents.set(ref.getSlot(), stack(rest));
            AccessoryItems.setContents(node.stack, contents, registries);
        };
        return entry;
    }

    /** 整栈放进身上挂件的一格：过滤不合、种类不同或放不下都拒绝，不拆分。 */
    public void placeQuick(Entry entry, QuickSlotRef ref) {
        if (entry.container != null || entry.wearable != null || entry.accessory != null) {
            throw new IllegalArgumentException("容器、穿戴物和挂件放不进快捷格");
        }
        AccessoryNode node = wornAccessory(ref);
        if (node.type.sling()) {
            throw new IllegalArgumentException("直挂物品没有可放东西的格");
        }
        ItemStack incoming = StackCodec.decode(entry.item.getStackNbt(), registries);
        var spec = node.type.slots().get(ref.getSlot());
        if (!QuickSlots.accepts(spec, incoming)) {
            throw new IllegalArgumentException("这一格不收这种物品");
        }
        List<ItemStack> contents = AccessoryItems.contents(node.stack, registries);
        ItemStack held = contents.get(ref.getSlot());
        if (!QuickSlots.fits(spec, held, incoming)) {
            throw new IllegalArgumentException("这一格放不下");
        }
        if (held.isEmpty()) {
            contents.set(ref.getSlot(), incoming.copy());
        } else {
            held.grow(incoming.getCount());
        }
        AccessoryItems.setContents(node.stack, contents, registries);
    }

    private AccessoryNode wornAccessory(QuickSlotRef ref) {
        for (AccessoryNode node : accessoryRoots) {
            if (node.playerSlot < 0 && node.id.equals(ref.getAccessory())) {
                if (ref.getSlot() < 0 || ref.getSlot() >= node.type.slots().size()) {
                    throw new IllegalArgumentException("挂件没有这一格");
                }
                return node;
            }
        }
        throw new IllegalArgumentException("挂件不在身上");
    }

    private void wearContainer(Node node, Placement placement) {
        // 容器只接受自身声明的挂点，外观层落点不能被混作腰环请求。
        if (!placement.getWearableLayer().isEmpty() || !node.type.mounts().contains(placement.getMount())) {
            throw new IllegalArgumentException("这个物品不能装备到该部位");
        }
        node.parent = null;
        node.playerSlot = -1;
        node.mount = placement.getMount();
        node.angle = defaultAngle(placement.getMount());
        if (placement.hasWaistAngleDegrees()) {
            node.angle = placement.getWaistAngleDegrees();
        }
        roots.add(node);
    }

    private void wearWearable(WearableNode wearable, Placement placement) {
        // 落点只选择一层，真正占用的全部层来自服务端类型，不能拆开双腕等成对装备。
        String targetLayer = placement.getWearableLayer();
        if (wearable == null || placement.getMount() != Mount.MOUNT_DEFAULT
                || placement.hasWaistAngleDegrees()
                || wearable.type.slots().stream()
                        .noneMatch(slot -> slot.getLayer().equals(targetLayer))) {
            throw new IllegalArgumentException("这个物品不能装备到该部位");
        }
        wearable.playerSlot = -1;
        wearableRoots.add(wearable);
    }

    public void putPlayer(Entry entry, int slot) {
        // 子树重新成为原版物品后，打包时把最新内容写入同一个槽位候选。
        if (entry.container != null) {
            Node node = entry.container;
            node.parent = null;
            node.playerSlot = slot;
            roots.add(node);
        }
        if (entry.wearable != null) {
            WearableNode node = entry.wearable;
            node.playerSlot = slot;
            wearableRoots.add(node);
        }
        if (entry.accessory != null) {
            AccessoryNode node = entry.accessory;
            node.playerSlot = slot;
            accessoryRoots.add(node);
        }
    }

    public void reposition(Placement placement) {
        Node node = node(placement.getContainer());
        if (node.grounded || node.parent != null || node.playerSlot >= 0 || !roots.contains(node)) {
            throw new IllegalArgumentException("容器当前没有装备在身上");
        }
        roots.remove(node);
        wear(new Entry(display(node, Volumes.WORN), node), placement);
    }

    private void validateEquipment() {
        // 胸前、背后各一个独立位置；腰部挂包按数量限制，连续角度不折回四个固定槽位。
        // 整圈腰带不占腰部名额，另限条数。
        // 新穿的一件总在 roots 末尾，先遇到的就是占着位置的那件，拒绝原因里报它的名字。
        Map<Mount, Node> torso = new HashMap<>();
        List<String> waist = new ArrayList<>();
        Node ring = null;
        List<WearableNode> hangers = waistHangers();
        List<Float> hangs = hangAngles(hangers);
        for (Node node : roots) {
            if (node.grounded || node.playerSlot >= 0) {
                continue;
            }
            if (!node.type.mounts().contains(node.mount)) {
                throw new IllegalArgumentException("装备挂点不适合这个容器");
            }
            if (node.type.waist()) {
                if (!Float.isFinite(node.angle)
                        || node.angle < 0
                        || node.angle >= ContainerItems.FULL_CIRCLE_DEGREES) {
                    throw new IllegalArgumentException("腰部角度必须位于 [0,360)");
                }
                if (!node.type.waistRing()) {
                    waist.add(node.type.title());
                    for (int hanger = 0; hanger < hangs.size(); hanger++) {
                        if (!WaistHangs.free(List.of(hangs.get(hanger)), node.angle)) {
                            throw new IllegalArgumentException("腰上这个位置挂着"
                                    + hangers.get(hanger).type.title() + "，挂包要换一处");
                        }
                    }
                } else if (ring != null) {
                    throw new IllegalArgumentException("腰上已经系着" + ring.type.title() + "，要先解下");
                } else {
                    ring = node;
                }
                continue;
            }
            Node holder = torso.putIfAbsent(node.mount, node);
            if (holder != null) {
                throw new IllegalArgumentException(torsoTaken(holder));
            }
        }
        if (waist.size() > waistLimit) {
            throw new IllegalArgumentException(waistFull(waist));
        }
        validateWearableLayers();
        Set<String> accessoryLayers = new HashSet<>();
        for (AccessoryNode node : accessoryRoots) {
            if (node.playerSlot < 0 && !accessoryLayers.add(node.type.layer())) {
                throw new IllegalArgumentException("挂件位置已有挂件：" + AccessoryLayers.label(node.type.layer()));
            }
        }
    }

    private static String torsoTaken(Node holder) {
        String title = holder.type.title();
        if (holder.mount == Mount.TORSO_BACK) {
            return "背上已经背着" + title + "，要先脱下";
        }
        return (holder.type.sling() ? "胸前已经斜挎着" : "胸前已经挂着") + title + "，要先脱下";
    }

    private String waistFull(List<String> titles) {
        // 末尾一件是这次要挂的，不算占着位置的；上限为 0 时没有别的可报。
        String held = String.join("、", titles.subList(0, titles.size() - 1));
        String limit = "最多挂 " + waistLimit + " 件，腰带不算在内";
        return held.isEmpty() ? "腰间" + limit : "腰间已经挂着" + held + "，" + limit;
    }

    /** 挂在腰上的器具，按穿上的先后。 */
    private List<WearableNode> waistHangers() {
        return wearableRoots.stream()
                .filter(node -> node.playerSlot < 0 && node.type.waistHang() != null)
                .toList();
    }

    /** 和 hangers 逐件对应的腰角；超出件数或没地方挂时抛出，新穿的一件总在末尾。 */
    private static List<Float> hangAngles(List<WearableNode> hangers) {
        if (hangers.size() > WaistHangs.MAX_WORN) {
            String held = hangers.stream().limit(WaistHangs.MAX_WORN).map(node -> node.type.title())
                    .collect(Collectors.joining("、"));
            throw new IllegalArgumentException("腰上已经挂着" + held + "，要先脱下一件");
        }
        return WaistHangs.angles(hangers.stream().map(node -> node.type.waistHang()).toList());
    }

    private void validateWearableLayers() {
        // 一件物品占用的所有层一起校验；同件物品的多骨段不与自身发生跨层冲突。
        Set<String> occupied = new HashSet<>();
        // 类型声明的互斥层：先穿的挡后穿的，后穿的也不能挡住已经占着的层，与穿戴先后无关。
        Set<String> excluded = new HashSet<>();
        for (WearableNode node : wearableRoots) {
            if (node.playerSlot >= 0) {
                continue;
            }
            List<WearableSlot> slots = node.type.slots();
            for (WearableSlot slot : slots) {
                String layer = slot.getLayer();
                if (occupied.stream().anyMatch(other -> WearableLayers.conflicts(layer, other))) {
                    throw new IllegalArgumentException("穿戴层已占用或互斥：" + layer);
                }
                if (excluded.contains(layer)) {
                    throw new IllegalArgumentException("身上有东西不许这一层再穿：" + layer);
                }
            }
            for (String layer : node.type.excludes()) {
                if (occupied.contains(layer)) {
                    throw new IllegalArgumentException("这一层已经穿着东西，先脱下：" + layer);
                }
            }
            slots.forEach(slot -> occupied.add(slot.getLayer()));
            excluded.addAll(node.type.excludes());
        }
        validateVanillaArmor(occupied);
        validateVanillaArmor(excluded);
    }

    private void validateVanillaArmor(Set<String> occupied) {
        // 候选树同时持有原版槽和所有甲层；正反向转移在提交前执行同一校验。
        for (String layer : occupied) {
            var equipment = ArmorLayers.equipment(layer);
            if (equipment.isEmpty()) {
                continue;
            }
            int index = PlayerSlots.armorSlot(equipment.get());
            if (index < inventory.size() && !inventory.get(index).isEmpty()) {
                throw new IllegalArgumentException("甲层与原版装备占用同一身体部位：" + layer);
            }
        }
    }

    public static float defaultAngle(Mount mount) {
        // 腰环以正前为零，旧四点挂法迁移为四个相应的连续角度，单位为度。
        return switch (mount) {
            case WAIST_LEFT_FRONT -> 45;
            case WAIST_LEFT_BACK -> 135;
            case WAIST_RIGHT_BACK -> 225;
            case WAIST_RIGHT_FRONT -> 315;
            default -> 0;
        };
    }

    private ItemStack pack(Node node) {
        // 从叶子向上更新内容，只写本次副本。原版槽位与装备物品最终一起落盘。
        List<Item> items = new ArrayList<>();
        for (Entry entry : node.entries) {
            Item item = entry.item;
            if (entry.container != null) {
                item =
                        item.toBuilder()
                                .setStackNbt(StackCodec.encode(pack(entry.container), registries))
                                .build();
            }
            items.add(item);
        }
        ItemStack stack = node.stack.copy();
        ContainerItems.setContents(stack, items);
        return stack;
    }

    public List<WornContainer> worn() {
        // 由根向外输出保存候选，同时把原版根容器的最新内容写回候选槽位。
        List<WornContainer> result = new ArrayList<>();
        for (Node node : roots) {
            ItemStack stack = pack(node);
            if (node.grounded) {
                ground.put(node.id, stack);
            } else if (node.playerSlot >= 0) {
                inventory.set(node.playerSlot, stack);
            } else {
                result.add(
                        WornContainer.newBuilder()
                                .setStackNbt(StackCodec.encode(stack, registries))
                                .setMount(node.mount)
                                .setWaistAngleDegrees(node.angle)
                                .build());
            }
        }
        return result;
    }

    public List<WornWearable> wornWearables() {
        List<WornWearable> result = new ArrayList<>();
        for (WearableNode node : wearableRoots) {
            if (node.playerSlot >= 0) {
                continue;
            }
            result.add(
                    WornWearable.newBuilder()
                            .setId(node.id)
                            .setStackNbt(StackCodec.encode(node.stack, registries))
                            .addAllSlots(node.type.slots())
                            .setBaseSize(node.size)
                            .build());
        }
        return result;
    }

    /** 身上挂件，按挂件栏的组顺序。 */
    private List<AccessoryNode> wornAccessoryNodes() {
        return accessoryRoots.stream()
                .filter(node -> node.playerSlot < 0)
                .sorted(Comparator.comparingInt(node -> AccessoryLayers.order(node.type.layer())))
                .toList();
    }

    public List<WornAccessory> wornAccessories() {
        List<WornAccessory> result = new ArrayList<>();
        for (AccessoryNode node : wornAccessoryNodes()) {
            result.add(WornAccessory.newBuilder()
                    .setId(node.id)
                    .setStackNbt(StackCodec.encode(node.stack, registries))
                    .setLayer(node.type.layer())
                    .setBaseSize(node.size)
                    .build());
        }
        return result;
    }

    /** 挂件栏的全部格，按组顺序再按格序。 */
    public List<QuickSlotRef> barOrder() {
        List<QuickSlotRef> result = new ArrayList<>();
        for (AccessoryNode node : wornAccessoryNodes()) {
            for (int slot = 0; slot < node.type.slots().size(); slot++) {
                result.add(QuickSlotRef.newBuilder().setAccessory(node.id).setSlot(slot).build());
            }
        }
        return result;
    }

    /**
     * 转移后的快捷栏：选中格还在就不动；它所在的挂件被拿走时，选中移到原序号相邻的剩余格；
     * 一格不剩就回到原版栏。
     */
    public QuickBar nextBar() {
        return normalize(bar, initialBar, barOrder());
    }

    /** before、after 是变化前后的挂件栏格序；用法见 {@link #nextBar}。 */
    public static QuickBar normalize(QuickBar bar, List<QuickSlotRef> before, List<QuickSlotRef> after) {
        if (!bar.hasSelected() || after.contains(bar.getSelected())) {
            return bar;
        }
        if (after.isEmpty()) {
            return QuickBar.getDefaultInstance();
        }
        int previous = Math.max(0, before.indexOf(bar.getSelected()));
        return bar.toBuilder().setSelected(after.get(Math.min(previous, after.size() - 1))).build();
    }

    /** 候选存档：格式升到当前版本，身上各类装备和快捷栏都从这棵树写出。 */
    public SavedInventory.Builder saved(SavedInventory previous) {
        return previous.toBuilder()
                .setFormatVersion(TransferService.SAVE_VERSION)
                .clearItems()
                .clearPlacements()
                .clearWorn()
                .addAllWorn(worn())
                .clearWornWearables()
                .addAllWornWearables(wornWearables())
                .clearWornAccessories()
                .addAllWornAccessories(wornAccessories())
                .setBar(nextBar());
    }

    public List<Accessory> accessories() {
        // 本人快照：挂件、各格声明和格内真实物品。
        List<Accessory> result = new ArrayList<>();
        for (AccessoryNode node : wornAccessoryNodes()) {
            AccessoryType type = node.type;
            String itemType = type.id().toString();
            String title = type.title();
            List<ItemStack> contents;
            if (type.sling()) {
                itemType = BuiltInRegistries.ITEM.getKey(node.stack.getItem()).toString();
                title = node.stack.getHoverName().getString();
                contents = List.of(node.stack);
            } else {
                contents = AccessoryItems.contents(node.stack, registries);
            }
            var accessory = Accessory.newBuilder()
                    .setId(node.id)
                    .setItemType(itemType)
                    .setTitle(title)
                    .setBinding(type.binding())
                    .setOffsetWithPack(type.offsetWithPack())
                    .setColor(type.color())
                    .setIcon(type.icon())
                    .setSling(type.sling())
                    .setDrawTicks(type.drawTicks())
                    .setDrawAnimation(type.drawAnimation())
                    .setWornUse(type.wornUse());
            if (type.rotationWithPack() != null) {
                accessory.setRotationWithPack(type.rotationWithPack());
            }
            for (int index = 0; index < contents.size(); index++) {
                var slot = AccessorySlot.newBuilder().setIndex(index).setSpec(type.slots().get(index));
                if (!contents.get(index).isEmpty()) {
                    slot.setStackNbt(StackCodec.encode(contents.get(index), registries));
                }
                accessory.addSlots(slot);
            }
            result.add(accessory.build());
        }
        return result;
    }

    public List<Container> containers() {
        // 从根递归展开当前可访问的容器，不把已移出这棵树的节点发给客户端。
        List<Container> result = new ArrayList<>();
        for (Node root : roots) {
            collectContainers(root, result);
        }
        return result;
    }

    public List<Wearable> wearables() {
        // 独立目录只描述装备，不伪造容量或可打开的容器。
        List<Wearable> result = new ArrayList<>();
        for (WearableNode root : wearableRoots) {
            if (root.playerSlot < 0) {
                var worn = Wearable.newBuilder()
                        .setId(root.id)
                        .setTitle(root.type.title())
                        .setItemType(root.type.id().toString())
                        .setModel(root.type.model())
                        .addAllSlots(root.type.slots());
                var removal = WearableRemoval.handler(root.stack);
                var warning = removal == null ? null : removal.warning(root.stack.copy());
                if (warning != null) {
                    worn.setRemovalWarning(warning.translationKey())
                            .setRemovalWarningUntil(warning.untilGameTime());
                }
                result.add(worn.build());
            }
        }
        return result;
    }

    private void collectContainers(Node node, List<Container> result) {
        // 身体、原版槽位和父容器三种位置互斥，客户端据此决定外观与窗口身份。
        var value =
                Container.newBuilder()
                        .setId(node.id)
                        .setTitle(node.type.title())
                        .setItemType(node.type.id().toString())
                        .setSize(node.type.inside())
                        .setOuterSize(node.type.outside())
                        .setModel(node.type.model());
        if (node.parent != null) {
            value.setParent(node.parent.id);
        } else if (node.grounded) {
            value.setGrounded(true);
        } else if (node.playerSlot >= 0) {
            value.setPlayerSlot(node.playerSlot);
        } else {
            value.setWorn(true /* worn */)
                    .setMount(node.mount)
                    .setWaistAngleDegrees(node.angle);
        }
        result.add(value.build());
        for (Entry entry : node.entries) {
            if (entry.container != null) {
                collectContainers(entry.container, result);
            }
        }
    }

    public List<Item> items() {
        // 身体容器也提供物品条目，原版槽位则通过单独的槽位快照供拖动引用。
        List<Item> result = new ArrayList<>();
        for (Node root : roots) {
            if (!root.grounded && root.playerSlot < 0) {
                result.add(display(root, Volumes.WORN));
            }
            collectItems(root, result);
        }
        for (WearableNode root : wearableRoots) {
            if (root.playerSlot < 0) {
                result.add(display(root, Volumes.WORN));
            }
        }
        for (AccessoryNode root : wornAccessoryNodes()) {
            result.add(display(root, Volumes.WORN));
        }
        return result;
    }

    private void collectItems(Node node, List<Item> result) {
        // 展开的条目供内景绘制，容器实物的 NBT 仍携带完整子树以支持再次取出。
        for (Entry entry : node.entries) {
            result.add(
                    entry.container == null
                            ? entry.item
                            : entry.item.toBuilder()
                                    .setStackNbt(StackCodec.encode(pack(entry.container), registries))
                                    .build());
            if (entry.container != null) {
                collectItems(entry.container, result);
            }
        }
    }

    private Item display(Node node, String location) {
        return Item.newBuilder()
                .setId(node.id)
                .setContainer(location)
                .setBaseSize(node.type.outside())
                .setSize(node.type.outside())
                .setStackNbt(StackCodec.encode(pack(node), registries))
                .build();
    }

    private Item display(WearableNode node, String location) {
        return Item.newBuilder()
                .setId(node.id)
                .setContainer(location)
                .setBaseSize(node.size)
                .setSize(node.size)
                .setStackNbt(StackCodec.encode(node.stack, registries))
                .build();
    }

    private Item display(AccessoryNode node, String location) {
        return Item.newBuilder()
                .setId(node.id)
                .setContainer(location)
                .setBaseSize(node.size)
                .setSize(node.size)
                .setStackNbt(StackCodec.encode(node.stack, registries))
                .build();
    }

    private AccessoryNode accessoryNode(String id) {
        AccessoryNode node = accessoryNodes.get(id);
        if (node != null) {
            return node;
        }
        throw new IllegalArgumentException("挂件不存在或已移走");
    }

    private WearableNode wearableNode(String id) {
        WearableNode node = wearableNodes.get(id);
        if (node != null) {
            return node;
        }
        throw new IllegalArgumentException("穿戴物品不存在或已移走");
    }

    public static final class Entry {
        private Item item;
        private final Node container;
        private final WearableNode wearable;
        private final AccessoryNode accessory;
        // 只并进去一部分时，把剩下的放回取出它的地方；身上脱下的装备不会合并，用不到。
        private Consumer<Entry> origin = rest -> {
            throw new IllegalStateException("这个来源收不回剩下的物品");
        };

        Entry(Item item, Node container) {
            this(item, container, null);
        }

        Entry(Item item, WearableNode wearable) {
            this(item, null, wearable);
        }

        Entry(Item item, Node container, WearableNode wearable) {
            this(item, container, wearable, null);
        }

        Entry(Item item, Node container, WearableNode wearable, AccessoryNode accessory) {
            this.item = item;
            this.container = container;
            this.wearable = wearable;
            this.accessory = accessory;
        }

        public Item item() {
            return item;
        }

        /** 不是容器、穿戴物或挂件，可以和同种物品叠在一起。 */
        private boolean plain() {
            return container == null && wearable == null && accessory == null;
        }
    }

    private static final class Node {
        private final String id;
        private final ItemStack stack;
        private final ContainerItems.Definition type;
        private final List<Entry> entries = new ArrayList<>();
        private Node parent;
        private int playerSlot = -1;
        private boolean grounded;
        private Mount mount = Mount.MOUNT_DEFAULT;
        private float angle;

        Node(String id, ItemStack stack, ContainerItems.Definition type, Node parent) {
            this.id = id;
            this.stack = stack;
            this.type = type;
            this.parent = parent;
        }
    }

    private static final class WearableNode {
        private final String id;
        private final ItemStack stack;
        private final WearableItems.Definition type;
        private Size size;
        private int playerSlot = -1;

        WearableNode(
                String id,
                ItemStack stack,
                WearableItems.Definition type,
                Size size) {
            this.id = id;
            this.stack = stack;
            this.type = type;
            this.size = size;
        }
    }

    private static final class AccessoryNode {
        private final String id;
        // 登记挂件的格内物品写在这份栈的 custom_data 里；直挂物品就是物品本身。
        private final ItemStack stack;
        // 身上的是所戴那一侧的声明；拿在手里、收着的是哪一侧不作数，穿上时再定。
        private AccessoryType type;
        private Size size;
        private int playerSlot = -1;

        AccessoryNode(String id, ItemStack stack, AccessoryType type, Size size) {
            this.id = id;
            this.stack = stack;
            this.type = type;
            this.size = size;
        }
    }
}
