package dev.kizuna.backpack3d.api;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.Test;

class HandUseTest {
    @Test
    void blockedVerdictNeedsAReasonAndSecondRegistrationNamesBothMods() {
        assertThrows(IllegalArgumentException.class, () -> new HandUse.Verdict(false, ""));
        assertTrue(HandUse.check(null, InteractionHand.MAIN_HAND).usable(), "没人登记时手不算能用");
        HandUse.register("first_mod", (player, hand) -> HandUse.Verdict.USABLE);
        var failure = assertThrows(IllegalStateException.class,
                () -> HandUse.register("second_mod", (player, hand) -> HandUse.Verdict.blocked("x")));
        assertTrue(failure.getMessage().contains("first_mod") && failure.getMessage().contains("second_mod"),
                "重复登记的报错没写出两边模组名：" + failure.getMessage());
    }
}
