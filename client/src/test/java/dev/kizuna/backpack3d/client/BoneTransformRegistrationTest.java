package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class BoneTransformRegistrationTest {
    @Test
    void secondRegistrationFailsNamingBothModsAndKeepsTheFirst() {
        WornPreview.BoneTransform first = (state, model, bone) -> new Matrix4f();
        WornPreview.registerBoneTransform("first_mod", first);
        var failure = assertThrows(IllegalStateException.class,
                () -> WornPreview.registerBoneTransform("second_mod", (state, model, bone) -> new Matrix4f()));
        assertTrue(failure.getMessage().contains("first_mod"), failure.getMessage());
        assertTrue(failure.getMessage().contains("second_mod"), failure.getMessage());
        assertSame(first, WornPreview.boneTransform());
    }
}
