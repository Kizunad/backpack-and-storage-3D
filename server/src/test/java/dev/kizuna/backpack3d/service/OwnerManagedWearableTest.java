package dev.kizuna.backpack3d.service;

import static org.junit.jupiter.api.Assertions.*;

import dev.kizuna.backpack3d.TestContainers;
import dev.kizuna.backpack3d.TestRegistries;
import dev.kizuna.backpack3d.TestWearables;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.item.WearableRemoval;
import dev.kizuna.backpack3d.protocol.PlayerSlots;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 类型声明的互斥层、附属代穿、主人附属接管取下：占层规则和取下去向都走同一套事务。 */
class OwnerManagedWearableTest {
    private static final Size STORED_SIZE = Volumes.size(1, 1, 1);
    private static final String WARNING = "test.medical.early";
    private static final long WARN_UNTIL = 1200;
    private static boolean handlers;
    private final TransferService service = new TransferService(stack -> STORED_SIZE);
    private final MemoryAccount account = new MemoryAccount();

    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
        TestWearables.register();
        if (!handlers) {
            handlers = true;
            WearableRemoval.register(TestWearables.SPLINT, new WearableRemoval.Handler() {
                public WearableRemoval.Warning warning(ItemStack worn) {
                    return new WearableRemoval.Warning(WARNING, WARN_UNTIL);
                }

                public ItemStack takenOff(ItemStack worn) {
                    return new ItemStack(Items.STICK);
                }
            });
            WearableRemoval.register(TestWearables.WRAP, new WearableRemoval.Handler() {
                public WearableRemoval.Warning warning(ItemStack worn) {
                    return null;
                }

                public ItemStack takenOff(ItemStack worn) {
                    return ItemStack.EMPTY;
                }
            });
        }
    }

    @Test
    void excludedLayerBlocksArmorWornBeforeOrAfter() throws IOException {
        wearByPlayer(TestWearables.ARM_ARMOR, "armor_arms");
        assertThrows(IllegalArgumentException.class,
                () -> ownerWear(TestWearables.SPLINT, "test_medical:splint/left_forearm"));
        assertEquals(1, account.data.getWornWearablesCount());

        var other = new MemoryAccount();
        ownerWear(other, TestWearables.SPLINT, "test_medical:splint/left_forearm");
        other.inventory.set(0, WearableItems.create(TestWearables.ARM_ARMOR));
        SavedInventory before = other.data;
        assertThrows(IllegalArgumentException.class,
                () -> service.commit(other, wearRequest(other, "armor_arms")));
        assertSame(before, other.data);
    }

    @Test
    void excludedArmorLayerAlsoBlocksTheVanillaSlot() {
        int chest = PlayerSlots.armorSlot(EquipmentSlot.CHEST);
        while (account.inventory.size() <= chest) {
            account.inventory.add(ItemStack.EMPTY);
        }
        account.inventory.set(chest, new ItemStack(Items.IRON_CHESTPLATE));
        assertThrows(IllegalArgumentException.class,
                () -> ownerWear(TestWearables.SPLINT, "test_medical:splint/left_forearm"));
        assertEquals(0, account.data.getWornWearablesCount());
    }

    @Test
    void wrapUnderArmorIsFine() throws IOException {
        wearByPlayer(TestWearables.ARM_ARMOR, "armor_arms");
        ownerWear(TestWearables.WRAP, "test_medical:wrap/left_forearm");
        assertEquals(2, account.data.getWornWearablesCount());
    }

    @Test
    void playerCannotPutOnManagedTypes() {
        account.inventory.set(0, WearableItems.create(TestWearables.SPLINT));
        assertThrows(IllegalArgumentException.class,
                () -> service.prepare(account, wearRequest(account, "test_medical:splint/left_forearm")));
        var cursor = WearableItems.create(TestWearables.WRAP);
        var request = CursorTransfer.Request.wear(account.data.getRevision(),
                placement("test_medical:wrap/left_forearm"));
        assertThrows(IllegalArgumentException.class,
                () -> CursorTransfer.prepare(account, cursor, request, stack -> STORED_SIZE));
        assertEquals(0, account.data.getWornWearablesCount());
    }

    @Test
    void snapshotCarriesTheRemovalWarning() throws IOException {
        String splint = ownerWear(TestWearables.SPLINT, "test_medical:splint/left_forearm");
        String wrap = ownerWear(TestWearables.WRAP, "test_medical:wrap/left_forearm");
        for (Wearable worn : tree().wearables()) {
            if (worn.getId().equals(splint)) {
                assertEquals(WARNING, worn.getRemovalWarning());
                assertEquals(WARN_UNTIL, worn.getRemovalWarningUntil());
            } else {
                assertEquals(wrap, worn.getId());
                assertTrue(worn.getRemovalWarning().isEmpty());
            }
        }
    }

    @Test
    void takingOffGivesBackWhatTheOwnerSays() throws IOException {
        String splint = ownerWear(TestWearables.SPLINT, "test_medical:splint/left_forearm");
        String wrap = ownerWear(TestWearables.WRAP, "test_medical:wrap/left_forearm");
        service.commit(account, move(splint, Volumes.PLAYER).build());
        assertEquals(1, account.data.getWornWearablesCount());
        assertEquals(1, account.inventory.stream().filter(stack -> stack.is(Items.STICK)).count());
        assertEquals(0, account.inventory.stream()
                .filter(stack -> WearableItems.definition(stack) != null).count());
        service.commit(account, move(wrap, Volumes.PLAYER).build());
        assertEquals(0, account.data.getWornWearablesCount());
        assertEquals(1, account.inventory.stream().filter(stack -> !stack.isEmpty()).count());
    }

    @Test
    void managedWornItemCannotGoToContainerOrCursor() throws IOException {
        ItemStack bag = ContainerItems.create(TestContainers.BASKET);
        account.inventory.set(1, bag);
        String splint = ownerWear(TestWearables.SPLINT, "test_medical:splint/left_forearm");
        SavedInventory before = account.data;
        assertThrows(IllegalArgumentException.class,
                () -> service.commit(account, move(splint, ContainerItems.identity(bag)).build()));
        var take = CursorTransfer.Request.take(account.data.getRevision(), splint);
        assertThrows(IllegalArgumentException.class,
                () -> CursorTransfer.prepare(account, ItemStack.EMPTY, take, stack -> STORED_SIZE));
        assertSame(before, account.data);
    }

    @Test
    void takeOffListInVanillaPagesGivesWhatTheOwnerSays() throws IOException {
        String splint = ownerWear(TestWearables.SPLINT, "test_medical:splint/left_forearm");
        String wrap = ownerWear(TestWearables.WRAP, "test_medical:wrap/left_forearm");
        var first = takeOff(splint, ItemStack.EMPTY);
        assertTrue(first.cursor().is(Items.STICK));
        assertEquals(TestWearables.SPLINT, WearableItems.definition(first.moved()).id());
        assertEquals(1, first.data().getWornWearablesCount());
        account.commit(first.data(), first.inventory());
        assertThrows(IllegalArgumentException.class, () -> takeOff(wrap, new ItemStack(Items.STICK)));
        var second = takeOff(wrap, ItemStack.EMPTY);
        assertTrue(second.cursor().isEmpty());
        assertEquals(0, second.data().getWornWearablesCount());
    }

    @Test
    void takeOffListKeepsOrdinaryWearables() throws IOException {
        wearByPlayer(TestWearables.ARM_ARMOR, "armor_arms");
        var candidate = takeOff(account.data.getWornWearables(0).getId(), ItemStack.EMPTY);
        assertEquals(TestWearables.ARM_ARMOR, WearableItems.definition(candidate.cursor()).id());
        assertEquals(0, candidate.data().getWornWearablesCount());
    }

    private CursorTransfer.Candidate takeOff(String id, ItemStack cursor) {
        return CursorTransfer.prepareTakeOff(account, cursor,
                CursorTransfer.Request.take(account.data.getRevision(), id),
                stack -> STORED_SIZE, account.ground());
    }

    private String ownerWear(Identifier type, String layer) throws IOException {
        return ownerWear(account, type, layer);
    }

    private static String ownerWear(MemoryAccount target, Identifier type, String layer) throws IOException {
        var stack = WearableItems.create(type);
        var request = CursorTransfer.Request.wear(target.data.getRevision(), placement(layer));
        var candidate = CursorTransfer.prepareOwnerWear(target, stack, request, value -> STORED_SIZE);
        target.commit(candidate.data(), candidate.inventory());
        return target.data.getWornWearables(target.data.getWornWearablesCount() - 1).getId();
    }

    private void wearByPlayer(Identifier type, String layer) throws IOException {
        account.inventory.set(0, WearableItems.create(type));
        service.commit(account, wearRequest(account, layer));
    }

    private static MoveRequest wearRequest(MemoryAccount target, String layer) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(target.data.getRevision())
                .setTarget(Volumes.WORN)
                .setAutoPlace(true /* autoPlace */)
                .setWornTarget(placement(layer))
                .setPlayerSlot(0)
                .setStackFingerprint(StackCodec.fingerprint(StackCodec.encode(
                        target.inventory.getFirst(), target.registries())))
                .build();
    }

    private static Placement placement(String layer) {
        return Placement.newBuilder().setWearableLayer(layer).build();
    }

    private MoveRequest.Builder move(String id, String target) {
        return MoveRequest.newBuilder()
                .setOperation(UUID.randomUUID().toString())
                .setRevision(account.data.getRevision())
                .setItem(id)
                .setTarget(target)
                .setAutoPlace(true /* autoPlace */);
    }

    private ContainerTree tree() {
        return new ContainerTree(account.registries(), account.data, new ArrayList<>(account.inventory));
    }

    private static final class MemoryAccount implements Account {
        private SavedInventory data = TransferService.empty();
        private List<ItemStack> inventory = new ArrayList<>(
                Collections.nCopies(Inventory.SLOT_OFFHAND + 1, ItemStack.EMPTY));

        public SavedInventory data() { return data; }
        public List<ItemStack> inventory() { return inventory; }
        public int selectedSlot() { return 0; }
        public boolean creative() { return false; }
        public HolderLookup.Provider registries() { return TestRegistries.VANILLA; }

        public void commit(SavedInventory next, List<ItemStack> vanilla) {
            data = next;
            inventory = new ArrayList<>(vanilla);
        }
    }
}
