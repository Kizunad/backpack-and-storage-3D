package dev.kizuna.backpack3d.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kizuna.backpack3d.TestContainers;
import dev.kizuna.backpack3d.TestRegistries;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.OrthogonalRotation;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Container;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Item;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.MoveRequest;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Phase;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Size;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornContainer;
import dev.kizuna.backpack3d.server.HandlingRules;
import dev.kizuna.backpack3d.server.ImmediateTransfer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 存进随身容器的自动寻位：试遍朝向、「优先存入」、容器之间的固定先后。 */
class CarriedPlacementTest {
    /** 长条夹具物品：横着占两格。灵草囊内部宽 1、高 2、深 2，横着进不去，竖起来或顺着深度放得下。 */
    private static final Size BAR = Volumes.size(2, 1, 1);
    /** 更长的夹具物品：三格长，灵草囊哪个方向都放不下。 */
    private static final Size POLE = Volumes.size(3, 1, 1);
    private static final int POUCH_CELLS = 4;
    /** 占满格子要用整组：不满的同种物品会并到一格里。 */
    private static final int FULL_STACK = 64;
    private static final String CARRIED_FULL = "随身容器里放不下";
    private final TransferService service = new TransferService(this::size);

    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
    }

    @Test
    void longItemIsStoredTurnedWhenRequestedOrientationDoesNotFit() throws IOException {
        var account = new MemoryAccount(worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT));
        account.inventory.set(0, new ItemStack(Items.STICK));
        // 不试别的朝向：横着进不了灵草囊，拒绝，物品原样留在物品栏。
        var fixed = carried(account, 0).build();
        var rejected = assertThrows(IllegalArgumentException.class, () -> service.commit(account, fixed));
        assertEquals(CARRIED_FULL, rejected.getMessage());
        assertTrue(account.inventory.get(0).is(Items.STICK));
        // 试遍朝向：存进去了，朝向不是请求的那个，占格是转过以后的。
        var any = carried(account, 0).setAnyOrientation(true).build();
        var response = new ImmediateTransfer(service, new HandlingRules()).execute(account, any);
        assertEquals(Phase.COMPLETED, response.getPhase());
        assertTrue(account.inventory.get(0).isEmpty());
        Item stick = stored(account.data).getFirst();
        assertEquals(bag(account, TestContainers.POUCH), stick.getContainer());
        assertNotEquals(0, stick.getOrientation());
        assertEquals(1, stick.getSize().getWidth());
        assertEquals(OrthogonalRotation.size(BAR, stick.getOrientation()), stick.getSize());
        assertEquals(BAR, Volumes.baseSize(stick));
        assertEquals(1, account.data.getReceiptsCount());
    }

    @Test
    void requestedOrientationWinsWhenItFits() throws IOException {
        // 请求的朝向放得下就用它，不因为允许试遍朝向而换一个。
        var account = new MemoryAccount(worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT));
        account.inventory.set(0, new ItemStack(Items.STICK));
        int upright = firstOrientation(BAR, Volumes.size(1, 2, 1));
        service.commit(account, carried(account, upright).setAnyOrientation(true).build());
        assertEquals(upright, stored(account.data).getFirst().getOrientation());
    }

    @Test
    void everyOrientationOfACloserContainerIsTriedBeforeTheNextContainer() throws IOException {
        // 腰挂转一下放得下，就不去背篓：先在一件容器里把朝向试完，再换下一件。
        var account = new MemoryAccount(
                worn(TestContainers.BASKET, Mount.TORSO_BACK), worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT));
        account.inventory.set(0, new ItemStack(Items.STICK));
        service.commit(account, carried(account, 0).setAnyOrientation(true).build());
        assertEquals(bag(account, TestContainers.POUCH), stored(account.data).getFirst().getContainer());
        // 不试别的朝向时照旧落到背篓，朝向不变。
        var plain = new MemoryAccount(
                worn(TestContainers.BASKET, Mount.TORSO_BACK), worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT));
        plain.inventory.set(0, new ItemStack(Items.STICK));
        service.commit(plain, carried(plain, 0).build());
        assertEquals(bag(plain, TestContainers.BASKET), stored(plain.data).getFirst().getContainer());
        assertEquals(0, stored(plain.data).getFirst().getOrientation());
    }

    @Test
    void nothingFitsLeavesInventoryAndReceiptsUntouchedAndSaysWhy() {
        var account = new MemoryAccount(worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT));
        var pole = new ItemStack(Items.BAMBOO, 5);
        account.inventory.set(3, pole.copy());
        SavedInventory before = account.data;
        var request = carried(account, 0).setPlayerSlot(3)
                .setStackFingerprint(StackCodec.fingerprint(pole, TestRegistries.VANILLA))
                .setAnyOrientation(true).build();
        var rejected = assertThrows(IllegalArgumentException.class,
                () -> new ImmediateTransfer(service, new HandlingRules()).execute(account, request));
        assertEquals(CARRIED_FULL, rejected.getMessage());
        assertSame(before, account.data);
        assertEquals(0, account.data.getReceiptsCount());
        assertEquals(0, account.commits);
        assertTrue(ItemStack.matches(pole, account.inventory.get(3)));
    }

    @Test
    void preferredContainerIsTriedBeforeWaist() throws IOException {
        var account = new MemoryAccount(
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT), worn(TestContainers.BASKET, Mount.TORSO_BACK));
        String basket = bag(account, TestContainers.BASKET);
        String pouch = bag(account, TestContainers.POUCH);
        account.inventory.set(0, new ItemStack(Items.APPLE));
        service.commit(account, carried(account, 0).setPreferred(basket).build());
        assertEquals(basket, stored(account.data).getFirst().getContainer());
        // 没设优先时同样的东西进腰挂。
        account.inventory.set(0, new ItemStack(Items.BREAD));
        service.commit(account, carried(account, 0).build());
        assertEquals(pouch, item(account, Items.BREAD).getContainer());
        // 优先的那件已经不在了（客户端记的是旧的）：当作没写，照常按顺序放。
        account.inventory.set(0, new ItemStack(Items.CARROT));
        service.commit(account, carried(account, 0).setPreferred(UUID.randomUUID().toString()).build());
        assertEquals(pouch, item(account, Items.CARROT).getContainer());
    }

    @Test
    void fullPreferredContainerFallsBackToUsualOrder() throws IOException {
        var account = new MemoryAccount(
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT), worn(TestContainers.BASKET, Mount.TORSO_BACK));
        String pouch = bag(account, TestContainers.POUCH);
        for (int index = 0; index < POUCH_CELLS; index++) {
            account.inventory.set(0, new ItemStack(Items.APPLE, FULL_STACK));
            service.commit(account, carried(account, 0).setPreferred(pouch).build());
        }
        account.inventory.set(0, new ItemStack(Items.BREAD));
        service.commit(account, carried(account, 0).setPreferred(pouch).build());
        assertEquals(bag(account, TestContainers.BASKET), item(account, Items.BREAD).getContainer());
    }

    @Test
    void preferredNestedContainerReceivesItems() throws IOException {
        // 展开的子容器也能设成优先：背篓里的灵草囊先于腰挂。
        var account = new MemoryAccount(
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT), worn(TestContainers.BASKET, Mount.TORSO_BACK));
        var inner = ContainerItems.create(TestContainers.POUCH);
        String innerId = ContainerItems.identity(inner);
        account.inventory.set(0, inner);
        var nest = deposit(account, 0).setTarget(bag(account, TestContainers.BASKET)).setAutoPlace(true).build();
        service.commit(account, nest);
        account.inventory.set(0, new ItemStack(Items.APPLE));
        service.commit(account, carried(account, 0).setPreferred(innerId).build());
        assertEquals(innerId, item(account, Items.APPLE).getContainer());
    }

    @Test
    void carriedOrderIsWaistByAngleThenFrontThenBack() throws IOException {
        // 存档里故意倒着写：背后、胸前、腰右前（315°）、腰左前（45°）。自动寻位不看存档顺序。
        var account = new MemoryAccount(
                worn(TestContainers.BASKET, Mount.TORSO_BACK),
                worn(TestContainers.BASKET, Mount.TORSO_FRONT),
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT),
                worn(TestContainers.POUCH, Mount.WAIST_LEFT_FRONT));
        var order = new ArrayList<Mount>();
        for (int index = 0; index < POUCH_CELLS * 2 + 1; index++) {
            account.inventory.set(0, new ItemStack(Items.APPLE, FULL_STACK));
            var before = stored(account.data).stream().map(Item::getId).toList();
            service.commit(account, carried(account, 0).build());
            Item added = stored(account.data).stream()
                    .filter(item -> !before.contains(item.getId())).findFirst().orElseThrow();
            order.add(mount(account, added.getContainer()));
        }
        var expected = new ArrayList<Mount>();
        expected.addAll(Collections.nCopies(POUCH_CELLS, Mount.WAIST_LEFT_FRONT));
        expected.addAll(Collections.nCopies(POUCH_CELLS, Mount.WAIST_RIGHT_FRONT));
        expected.add(Mount.TORSO_FRONT);
        assertEquals(expected, order);
    }

    @Test
    void namedContainerAutoPlaceTriesOrientationsOnlyWhenAsked() throws IOException {
        // 拖到某一块上：只进那件容器；允许试遍朝向时转着放，不允许时照旧拒绝并点名那件容器。
        var account = new MemoryAccount(
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT), worn(TestContainers.BASKET, Mount.TORSO_BACK));
        String pouch = bag(account, TestContainers.POUCH);
        account.inventory.set(0, new ItemStack(Items.STICK));
        var fixed = deposit(account, 0).setTarget(pouch).setAutoPlace(true).build();
        var rejected = assertThrows(IllegalArgumentException.class, () -> service.commit(account, fixed));
        assertEquals("灵草囊里放不下", rejected.getMessage());
        service.commit(account, fixed.toBuilder().setOperation(UUID.randomUUID().toString())
                .setAnyOrientation(true).build());
        assertEquals(pouch, stored(account.data).getFirst().getContainer());
        // 那件容器哪个朝向都放不下：拒绝，不改投别的容器。
        account.inventory.set(0, new ItemStack(Items.BAMBOO));
        var pole = deposit(account, 0).setTarget(pouch).setAutoPlace(true).setAnyOrientation(true).build();
        rejected = assertThrows(IllegalArgumentException.class, () -> service.commit(account, pole));
        assertEquals("灵草囊里放不下", rejected.getMessage());
        assertTrue(account.inventory.get(0).is(Items.BAMBOO));
    }

    @Test
    void malformedCombinationsAreRejected() {
        var account = new MemoryAccount(
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT), worn(TestContainers.BASKET, Mount.TORSO_BACK));
        String pouch = bag(account, TestContainers.POUCH);
        account.inventory.set(0, new ItemStack(Items.APPLE));
        var manual = deposit(account, 0).setTarget(pouch).setCell(Volumes.cell(0, 0, 0)).setAnyOrientation(true).build();
        assertEquals("指定了格子的放置不能试遍朝向",
                assertThrows(IllegalArgumentException.class, () -> service.commit(account, manual)).getMessage());
        var misplaced = deposit(account, 0).setTarget(pouch).setAutoPlace(true)
                .setPreferred(bag(account, TestContainers.BASKET)).build();
        assertEquals("只有存进随身容器才能指定优先容器",
                assertThrows(IllegalArgumentException.class, () -> service.commit(account, misplaced)).getMessage());
        assertTrue(account.inventory.get(0).is(Items.APPLE));
        assertEquals(0, account.commits);
    }

    @Test
    void cursorStoreUsesSameSearch() {
        // 原版页面上的存入走光标候选：同样先试优先容器、再试遍朝向。
        var account = new MemoryAccount(
                worn(TestContainers.POUCH, Mount.WAIST_RIGHT_FRONT), worn(TestContainers.BASKET, Mount.TORSO_BACK));
        String basket = bag(account, TestContainers.BASKET);
        var preferred = CursorTransfer.prepare(account, new ItemStack(Items.APPLE),
                CursorTransfer.Request.autoStoreAnyOrientation(0, Volumes.CARRIED, 0, basket), this::size);
        assertEquals(basket, stored(preferred.data()).getFirst().getContainer());
        var turned = CursorTransfer.prepare(account, new ItemStack(Items.STICK),
                CursorTransfer.Request.autoStoreAnyOrientation(0, Volumes.CARRIED, 0, ""), this::size);
        assertEquals(bag(account, TestContainers.POUCH), stored(turned.data()).getFirst().getContainer());
        assertNotEquals(0, stored(turned.data()).getFirst().getOrientation());
        var rejected = assertThrows(IllegalArgumentException.class, () -> CursorTransfer.prepare(account,
                new ItemStack(Items.STICK), CursorTransfer.Request.autoStore(0, bag(account, TestContainers.POUCH), 0),
                this::size));
        assertEquals("灵草囊里放不下", rejected.getMessage());
        assertEquals(0, account.data.getRevision());
    }

    private Size size(ItemStack stack) {
        if (stack.is(Items.STICK)) {
            return BAR;
        }
        return stack.is(Items.BAMBOO) ? POLE : Volumes.UNIT;
    }

    /** 第一个把 base 转成 wanted 的朝向号。 */
    private static int firstOrientation(Size base, Size wanted) {
        for (int orientation = 0; orientation < OrthogonalRotation.COUNT; orientation++) {
            if (OrthogonalRotation.size(base, orientation).equals(wanted)) {
                return orientation;
            }
        }
        throw new AssertionError("转不出 " + wanted);
    }

    private static MoveRequest.Builder deposit(MemoryAccount account, int slot) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(account.data.getRevision())
                .setPlayerSlot(slot)
                .setStackFingerprint(StackCodec.fingerprint(account.inventory.get(slot), TestRegistries.VANILLA));
    }

    private static MoveRequest.Builder carried(MemoryAccount account, int orientation) {
        return deposit(account, 0).setTarget(Volumes.CARRIED).setAutoPlace(true).setOrientation(orientation);
    }

    private static List<Item> stored(SavedInventory data) {
        return new ContainerTree(TestRegistries.VANILLA, data, new ArrayList<>()).items().stream()
                .filter(item -> !item.getContainer().equals(Volumes.WORN))
                .toList();
    }

    private static Item item(MemoryAccount account, net.minecraft.world.item.Item type) {
        return stored(account.data).stream()
                .filter(item -> StackCodec.decode(item.getStackNbt(), TestRegistries.VANILLA).is(type))
                .findFirst().orElseThrow();
    }

    private static List<Container> containers(MemoryAccount account) {
        return new ContainerTree(TestRegistries.VANILLA, account.data, new ArrayList<>()).containers();
    }

    /** 身上第一件这种型号的容器的实例号。 */
    private static String bag(MemoryAccount account, Identifier type) {
        return containers(account).stream()
                .filter(container -> container.getWorn() && container.getModel().equals(type.toString()))
                .findFirst().orElseThrow().getId();
    }

    private static Mount mount(MemoryAccount account, String container) {
        return containers(account).stream()
                .filter(value -> value.getId().equals(container))
                .findFirst().orElseThrow().getMount();
    }

    private static WornContainer worn(Identifier type, Mount mount) {
        return WornContainer.newBuilder()
                .setStackNbt(StackCodec.encode(ContainerItems.create(type), TestRegistries.VANILLA))
                .setMount(mount)
                .setWaistAngleDegrees(ContainerTree.defaultAngle(mount))
                .build();
    }

    private static final class MemoryAccount implements Account {
        SavedInventory data;
        List<ItemStack> inventory =
                new ArrayList<>(Collections.nCopies(Inventory.SLOT_OFFHAND + 1, ItemStack.EMPTY));
        int commits;

        MemoryAccount(WornContainer... worn) {
            data = TransferService.empty().toBuilder().addAllWorn(List.of(worn)).build();
        }

        @Override
        public HolderLookup.Provider registries() {
            return TestRegistries.VANILLA;
        }

        @Override
        public SavedInventory data() {
            return data;
        }

        @Override
        public List<ItemStack> inventory() {
            return inventory;
        }

        @Override
        public int selectedSlot() {
            return 0;
        }

        @Override
        public boolean creative() {
            return false;
        }

        @Override
        public void commit(SavedInventory next, List<ItemStack> vanilla) {
            data = next;
            inventory = new ArrayList<>(vanilla);
            commits++;
        }
    }
}
