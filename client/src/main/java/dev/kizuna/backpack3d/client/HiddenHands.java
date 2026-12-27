package dev.kizuna.backpack3d.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** 正用着戴在手臂上的东西（例如袖箭筒）的那只手：本人和别人看见的手里都不画东西，东西画在手臂上。 */
public final class HiddenHands {
    private static EquipmentAppearances appearances;

    private HiddenHands() {}

    static void register(EquipmentAppearances source) {
        appearances = source;
    }

    public static boolean hidden(LivingEntity entity, InteractionHand hand) {
        var level = Minecraft.getInstance().level;
        if (appearances == null || level == null || !(entity instanceof Player player)) {
            return false;
        }
        return appearances.handHidden(player.getUUID(), player.getId(), level.dimension().identifier().toString(), hand);
    }

    public static boolean hidden(LivingEntity entity, HumanoidArm arm) {
        return hidden(entity, arm == entity.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
    }
}
