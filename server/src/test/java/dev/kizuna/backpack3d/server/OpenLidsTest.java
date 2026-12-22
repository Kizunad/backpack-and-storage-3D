package dev.kizuna.backpack3d.server;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OpenLidsTest {
    @Test
    void onlyWornContainersOpenAndEmptyIdClosesAll() {
        UUID player = UUID.randomUUID();
        Set<String> worn = Set.of("a", "b");
        assertTrue(OpenLids.apply(player, "a", true, worn));
        assertFalse(OpenLids.apply(player, "a", true, worn), "重复开不算变化");
        assertFalse(OpenLids.apply(player, "ground", true, worn), "不在身上的不记");
        assertTrue(OpenLids.apply(player, "b", true, worn));
        assertEquals(Set.of("a", "b"), OpenLids.of(player));
        assertTrue(OpenLids.apply(player, "a", false, worn));
        assertEquals(Set.of("b"), OpenLids.of(player));
        assertFalse(OpenLids.apply(player, "", true, worn), "空 ID 只能是全部合上");
        assertTrue(OpenLids.apply(player, "", false, worn));
        assertEquals(Set.of(), OpenLids.of(player));
    }

    @Test
    void unequippedContainerDropsOutAndClearForgetsPlayer() {
        UUID player = UUID.randomUUID();
        assertTrue(OpenLids.apply(player, "a", true, Set.of("a", "b")));
        assertTrue(OpenLids.apply(player, "b", true, Set.of("b")), "a 已卸下，随这次请求清掉");
        assertEquals(Set.of("b"), OpenLids.of(player));
        OpenLids.clear(player);
        assertEquals(Set.of(), OpenLids.of(player));
    }

    @Test
    void capsHowManyOneClientCanHoldOpen() {
        UUID player = UUID.randomUUID();
        var worn = new java.util.HashSet<String>();
        for (int i = 0; i <= OpenLids.MAX_OPEN; i++) {
            worn.add("bag" + i);
        }
        for (int i = 0; i <= OpenLids.MAX_OPEN; i++) {
            OpenLids.apply(player, "bag" + i, true, worn);
        }
        assertEquals(OpenLids.MAX_OPEN, OpenLids.of(player).size());
        OpenLids.clear(player);
    }
}
