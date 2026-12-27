package dev.kizuna.backpack3d.service;

import static org.junit.jupiter.api.Assertions.*;

import dev.kizuna.backpack3d.TestContainers;
import dev.kizuna.backpack3d.TestRegistries;
import dev.kizuna.backpack3d.TestWearables;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.ItemRegistrations;
import dev.kizuna.backpack3d.item.WaistHangs;
import dev.kizuna.backpack3d.item.WearableItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 腰上的器具：最多两件、同种一件、和挂包抢位置但不占挂包名额。 */
class WaistHangTest {
    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
        TestWearables.register();
    }

    @Test
    void secondToolMovesToItsAlternateAngle() {
        var back = new WaistHangs.Hang(180, 270);
        var side = new WaistHangs.Hang(90, 270);
        assertEquals(List.of(180f, 270f), WaistHangs.angles(List.of(back, back)));
        assertEquals(List.of(180f, 90f), WaistHangs.angles(List.of(back, side)));
        assertThrows(IllegalArgumentException.class, () -> WaistHangs.angles(List.of(back, side, side)));
        // 角度绕过正前方时照样按近的一边算。
        assertFalse(WaistHangs.free(List.of(350f), 20));
        assertTrue(WaistHangs.free(List.of(180f), 140));
        assertThrows(IllegalArgumentException.class, () -> new WaistHangs.Hang(180, 200));
        assertThrows(IllegalArgumentException.class, () -> new WaistHangs.Hang(360, 0));
    }

    @Test
    void anyTwoToolsFitButNotThreeNorTwoAlike() {
        assertDoesNotThrow(() -> tree(List.of(), TestWearables.BENCH, TestWearables.ANVIL));
        assertDoesNotThrow(() -> tree(List.of(), TestWearables.STOVE, TestWearables.BENCH));
        assertThrows(IllegalArgumentException.class,
                () -> tree(List.of(), TestWearables.BENCH, TestWearables.ANVIL, TestWearables.STOVE));
        assertThrows(IllegalArgumentException.class,
                () -> tree(List.of(), TestWearables.BENCH, TestWearables.BENCH));
    }

    @Test
    void pouchesKeepTheirOwnLimitButCannotShareASpot() {
        // 两件器具加两只挂包：器具不占挂包名额。
        assertDoesNotThrow(() -> tree(List.of(45f, 315f), TestWearables.BENCH, TestWearables.STOVE));
        var refused = assertThrows(IllegalArgumentException.class, () -> tree(List.of(170f), TestWearables.BENCH));
        assertTrue(refused.getMessage().matches("腰上这个位置挂着.+，挂包要换一处"), refused.getMessage());
        // 没穿器具时，挂包照旧想挂哪挂哪，重叠也不管。
        assertDoesNotThrow(() -> tree(List.of(170f, 175f)));
    }

    @Test
    void variantsNeedAWaistHang() {
        assertThrows(IllegalArgumentException.class, () -> ItemRegistrations.registerText("bad-variant", """
                version: 1
                items { id: "bs3d_test_wear:bad" wearable {
                  title: "坏" model: "bs3d_test_wear:bad" slots { layer: "head" bone: "head" }
                  variants { model: "bs3d_test_wear:bad_lit" }
                } }
                """));
    }

    private static ContainerTree tree(List<Float> pouches, Identifier... tools) {
        var saved = TransferService.empty().toBuilder();
        for (float angle : pouches) {
            ItemStack pouch = ContainerItems.create(TestContainers.POUCH);
            saved.addWorn(WornContainer.newBuilder()
                    .setStackNbt(StackCodec.encode(pouch, TestRegistries.VANILLA))
                    .setMount(Mount.WAIST_RIGHT_FRONT)
                    .setWaistAngleDegrees(angle));
        }
        for (Identifier tool : tools) {
            ItemStack stack = WearableItems.create(tool);
            saved.addWornWearables(WornWearable.newBuilder()
                    .setId(WearableItems.identity(stack))
                    .setStackNbt(StackCodec.encode(stack, TestRegistries.VANILLA))
                    .addAllSlots(WearableItems.definition(stack).slots())
                    .setBaseSize(Volumes.UNIT));
        }
        return new ContainerTree(TestRegistries.VANILLA, saved.build(), new ArrayList<>());
    }
}
