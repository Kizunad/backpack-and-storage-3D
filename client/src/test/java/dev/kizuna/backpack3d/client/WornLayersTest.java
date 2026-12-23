package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WornModel;
import java.util.List;
import org.junit.jupiter.api.Test;

class WornLayersTest {
    private static final List<WornModel> FAR = List.of(WornModel.newBuilder().setItemType("bs3d:pack").build());
    private static final List<WornModel> ALL = List.of(FAR.getFirst(),
            WornModel.newBuilder().setItemType("bs3d:case").build());

    @Test
    void distanceDropsAccessoriesFirstThenEverything() {
        // 挂件 24 格、背包和甲 48 格，界线上还画。
        assertEquals(ALL, WornLayers.visible(24 * 24, ALL, FAR));
        assertEquals(FAR, WornLayers.visible(24.1 * 24.1, ALL, FAR));
        assertEquals(FAR, WornLayers.visible(48 * 48, ALL, FAR));
        assertEquals(List.of(), WornLayers.visible(48.1 * 48.1, ALL, FAR));
    }

    @Test
    void oneDrawerPerMod() {
        WornLayers.register("some_mod", (matrices, collector, light, state, model, worn) -> { });
        assertThrows(IllegalStateException.class,
                () -> WornLayers.register("some_mod", (matrices, collector, light, state, model, worn) -> { }));
    }
}
