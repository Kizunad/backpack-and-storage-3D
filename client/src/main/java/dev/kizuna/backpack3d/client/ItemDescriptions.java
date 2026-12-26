package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.item.ItemMetadata;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** 原版物品栏和 BS3D 内景共用原版 tooltip 流程，保留其他模组追加的信息。 */
final class ItemDescriptions {
    private ItemDescriptions() {}

    static void register() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            // 描述按客户端当前语言解析；空键不产生空白行，原有 Lore 和附魔保持原样。
            String key = ItemMetadata.of(stack).descriptionTranslationKey();
            if (!key.isEmpty()) {
                lines.add(Component.translatable(key));
            }
            // 占哪个位置写在描述下面：同一位置只能穿一件，不写的话要到被拒才知道撞了。
            var container = ContainerItems.definition(stack);
            if (container == null) {
                return;
            }
            // 和背包图鉴同一个写法：宽×深×高。
            var inside = container.inside();
            lines.add(Component.translatable("bs3d.tooltip.inside_size", inside.getWidth(), inside.getDepth(),
                    inside.getHeight()).withStyle(ChatFormatting.GRAY));
            if (!container.mounts().isEmpty()) {
                lines.add(Component.translatable("bs3d.tooltip.wear_position",
                        Component.translatable(positionKey(container))).withStyle(ChatFormatting.GRAY));
            }
        });
    }

    /** 能穿的容器占哪个位置，和背包图鉴的分栏标题用同一组语言键。 */
    static String positionKey(ContainerItems.Definition container) {
        String fit;
        if (container.waistRing()) {
            fit = "ring";
        } else if (container.waist()) {
            fit = "waist";
        } else if (container.sling()) {
            fit = "sling";
        } else {
            fit = container.mounts().contains(Mount.TORSO_BACK) ? "back" : "front";
        }
        return "guide.bs3d.bags.fit." + fit;
    }
}
