package dev.kizuna.backpack3d.protocol;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 0.1.1.x 的另一端不认 bs3d:lid，它必须是可选能力，原有消息仍必需，版本不涨。 */
class LidCapabilityTest {
    // 0.1.1.4 发版时的业务协议版本；涨了旧端就连不上。
    private static final int RELEASED_VERSION = 10;

    @Test
    void lidIsOptionalAndEverythingElseStaysRequiredAtTheReleasedVersion() {
        var capabilities = Messages.capabilities();
        assertFalse(capabilities.get(Messages.LID).getRequired());
        assertFalse(Messages.required(Messages.LID));
        capabilities.forEach((message, capability) -> {
            assertEquals(RELEASED_VERSION, capability.getVersion(), message);
            if (!message.equals(Messages.LID)) {
                assertTrue(capability.getRequired(), message);
                assertTrue(Messages.required(message), message);
            }
        });
    }
}
