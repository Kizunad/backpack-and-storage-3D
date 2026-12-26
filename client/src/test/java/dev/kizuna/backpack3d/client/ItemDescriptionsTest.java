package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.Volumes;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.TorsoFit;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.WaistFit;
import java.util.List;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/** 提示框里「穿戴位置」用哪一句：斜挎和胸挂都登记在胸前，要写成两句。 */
class ItemDescriptionsTest {
    @Test
    void positionFollowsMountAndFit() {
        assertEquals("guide.bs3d.bags.fit.back", key(Mount.TORSO_BACK, WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT));
        assertEquals("guide.bs3d.bags.fit.front", key(Mount.TORSO_FRONT, WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT));
        assertEquals("guide.bs3d.bags.fit.sling", key(Mount.TORSO_FRONT, WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_SLING));
        assertEquals("guide.bs3d.bags.fit.waist",
                key(Mount.WAIST_RIGHT_FRONT, WaistFit.WAIST_FIT_HANGING, TorsoFit.TORSO_FIT_FLAT));
        assertEquals("guide.bs3d.bags.fit.ring",
                key(Mount.WAIST_RIGHT_FRONT, WaistFit.WAIST_FIT_RING, TorsoFit.TORSO_FIT_FLAT));
    }

    private static String key(Mount mount, WaistFit waist, TorsoFit torso) {
        return ItemDescriptions.positionKey(new ContainerItems.Definition(Identifier.fromNamespaceAndPath("test", "bag"),
                "包", "test:bag", Volumes.UNIT, Volumes.UNIT, List.of(mount), waist, torso));
    }
}
