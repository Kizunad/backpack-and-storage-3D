package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Accessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.AccessorySlot;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickBar;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import java.util.List;
import org.junit.jupiter.api.Test;

class WheelLayoutTest {
    private static final ByteString FULL = ByteString.copyFromUtf8("x");

    private static Accessory accessory(String id, boolean... filled) {
        var builder = Accessory.newBuilder().setId(id);
        for (int index = 0; index < filled.length; index++) {
            var slot = AccessorySlot.newBuilder().setIndex(index);
            if (filled[index]) {
                slot.setStackNbt(FULL);
            }
            builder.addSlots(slot);
        }
        return builder.build();
    }

    private static QuickSlotRef ref(String id, int slot) {
        return QuickSlotRef.newBuilder().setAccessory(id).setSlot(slot).build();
    }

    private final WheelLayout layout = new WheelLayout(List.of(
            accessory("swords", true, true), accessory("tools", true, false, true, true, true),
            accessory("food", true, true, false)));

    @Test
    void everySlotGetsOneSectorInBarOrderClockwiseFromTop() {
        assertEquals(10, layout.sectors().size());
        assertEquals(3, layout.groups().size());
        double previous = -1;
        for (WheelLayout.Sector sector : layout.sectors()) {
            assertTrue(sector.angle() > previous, "扇区不是顺时针递增");
            assertTrue(sector.angle() < 2 * Math.PI);
            previous = sector.angle();
        }
        assertEquals(ref("swords", 0), layout.sectors().getFirst().ref());
        assertEquals(ref("food", 2), layout.sectors().getLast().ref());
    }

    @Test
    void groupsAreSeparatedByAGap() {
        var sectors = layout.sectors();
        double inside = sectors.get(1).angle() - sectors.get(0).angle();
        double across = sectors.get(2).angle() - sectors.get(1).angle();
        assertTrue(across > inside * 1.4, "组和组之间没有多留空");
    }

    @Test
    void pointingAtASectorPicksIt() {
        for (WheelLayout.Sector sector : layout.sectors()) {
            var hit = layout.hit(sector.x(layout.radius()), sector.y(layout.radius()));
            if (sector.empty()) {
                assertNull(hit, "空格也能选：" + sector.ref());
            } else {
                assertEquals(sector.ref(), hit.ref());
            }
        }
    }

    @Test
    void centerSelectsNothing() {
        assertNull(layout.hit(0, 0));
        assertNull(layout.hit(layout.radius() * WheelLayout.DEAD_ZONE * 0.9, 0));
    }

    @Test
    void cursorIsHeldInsideTheRing() {
        double[] clamped = WheelLayout.clamp(1000, 0, 50);
        assertEquals(50, clamped[0], 1e-9);
        assertEquals(0, clamped[1], 1e-9);
    }

    @Test
    void choosingTheHeldSlotRetractsOtherwiseTakes() {
        WheelLayout.Sector pickaxe = layout.sectors().get(2);
        QuickBar holding = QuickBar.newBuilder().setAccessory(true).setSelected(pickaxe.ref()).build();
        WheelLayout.Choice retract = WheelLayout.choose(holding, pickaxe);
        assertFalse(retract.accessory(), "再选手里那格没收回");
        WheelLayout.Sector sword = layout.sectors().get(0);
        WheelLayout.Choice swap = WheelLayout.choose(holding, sword);
        assertTrue(swap.accessory());
        assertEquals(sword.ref(), swap.select());
        WheelLayout.Choice take = WheelLayout.choose(QuickBar.getDefaultInstance(), pickaxe);
        assertTrue(take.accessory());
        assertEquals(pickaxe.ref(), take.select());
        assertNull(WheelLayout.choose(holding, null));
    }

    @Test
    void bothHandsBlockedGraysTheWheel() {
        State one = State.newBuilder().setMainHandBlocked("hurt").build();
        State both = one.toBuilder().setOffHandBlocked("hurt").build();
        assertFalse(AccessoryWheel.handsBlocked(one), "只有主手拿不住也整个置灰");
        assertTrue(AccessoryWheel.handsBlocked(both));
    }
}
