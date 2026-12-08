package dev.kizuna.backpack3d.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kizuna.backpack3d.TestRegistries;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AccessoryAppearanceTest {
    private static final Identifier SHEATH = Identifier.fromNamespaceAndPath("test_appearance", "sheath");

    @BeforeAll
    static void bootstrap() {
        TestRegistries.bootstrap();
    }

    @AfterEach
    void forget() {
        AccessoryAppearance.forget(SHEATH);
    }

    @Test
    void unregisteredAccessoryDrawsWhole() {
        assertEquals(List.of(), AccessoryAppearance.segments(SHEATH, List.of(ItemStack.EMPTY)));
    }

    @Test
    void resolverSeesCopiesOfTheContentsInSlotOrder() {
        List<ItemStack> seen = new ArrayList<>();
        AccessoryAppearance.register(SHEATH, contents -> {
            seen.addAll(contents);
            List<String> result = contents.get(0).isEmpty() ? List.of("sheath") : List.of("sheath", "sword");
            contents.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> stack.setCount(0));
            return result;
        });
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        assertEquals(List.of("sheath"), AccessoryAppearance.segments(SHEATH, List.of(ItemStack.EMPTY, sword)));
        assertEquals(2, seen.size());
        assertEquals(1, sword.getCount(), "解析器改到了真实物品");
    }

    @Test
    void sameTypeCannotBeRegisteredTwice() {
        AccessoryAppearance.register(SHEATH, contents -> List.of());
        assertThrows(IllegalStateException.class, () -> AccessoryAppearance.register(SHEATH, contents -> List.of()));
    }

    @Test
    void brokenResolverFallsBackToTheWholeModel() {
        // 附属的解析器抛错、返回 null 或名单里有 null，都照整件画，不打断外观同步。
        AccessoryAppearance.register(SHEATH, contents -> {
            throw new IllegalStateException("解析器坏了");
        });
        assertEquals(List.of(), AccessoryAppearance.segments(SHEATH, List.of(ItemStack.EMPTY)));
        AccessoryAppearance.forget(SHEATH);
        AccessoryAppearance.register(SHEATH, contents -> null);
        assertEquals(List.of(), AccessoryAppearance.segments(SHEATH, List.of(ItemStack.EMPTY)));
        AccessoryAppearance.forget(SHEATH);
        AccessoryAppearance.register(SHEATH, contents -> Arrays.asList("sheath", null));
        assertEquals(List.of(), AccessoryAppearance.segments(SHEATH, List.of(ItemStack.EMPTY)));
    }
}
