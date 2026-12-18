package dev.kizuna.backpack3d.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.protobuf.TextFormat;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ItemEntry;
import dev.kizuna.backpack3d.registry.pb.ItemRegistryProto.ItemRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;

/**
 * 铺子卖的新背包：三个货单标签（{@code meridian_merchants:wares/bags/plain|common|fine}）合起来正好是新背包清单里的每一种，
 * 一种只在一档；最早那 10 种（Bong 收纳）不进铺子。每种归哪档照分档表 {@code bs3d/kizuna-bags/shop-tiers.json}
 * 按它的配方材料算：从上往下，配方里用到某档的材料就归那档，都没有归最后一档。
 *
 * <p>标签和分档表都从真服务器加载的数据里取，改档只改 JSON。哪家店引这些标签由 Merchants 一侧定，这里不管。</p>
 */
public final class BagShopTierGameTest {
    private static final String MOD = "backpack_storage_3d";
    private static final String NEW_BAGS = "bs3d/kizuna-bags/items.txtpb";
    private static final String FIRST_BAGS = "bs3d/bong-gear/items.txtpb";
    private static final String TIERS = "bs3d/kizuna-bags/shop-tiers.json";

    private record Tier(String name, TagKey<Item> tag, int price, List<Item> materials) { }

    @GameTest
    public void everyNewBagIsSoldInExactlyOneTierAndTheFirstTenAreNot(GameTestHelper context) {
        List<Tier> tiers = tiers();
        Set<Identifier> newBags = containers(NEW_BAGS);
        Set<Identifier> firstBags = containers(FIRST_BAGS);
        context.assertTrue(newBags.size() == 40, "新背包清单应是 40 种，读到 " + newBags.size());
        context.assertTrue(firstBags.size() == 10, "最早的收纳应是 10 种，读到 " + firstBags.size());

        Set<Identifier> listed = new HashSet<>();
        for (Tier tier : tiers) {
            context.assertTrue(tier.price() > 0, tier.name() + " 档没有底价");
            for (var holder : BuiltInRegistries.ITEM.getTagOrEmpty(tier.tag())) {
                Identifier id = holder.unwrapKey().orElseThrow().identifier();
                context.assertTrue(listed.add(id), id + " 在两档里都有");
                context.assertTrue(!firstBags.contains(id), "最早那 10 种不进铺子：" + id + " 在 " + tier.tag().location());
                context.assertTrue(newBags.contains(id), tier.tag().location() + " 里有不是新背包的东西：" + id);
                String expected = tierOf(context, tiers, id);
                context.assertTrue(expected.equals(tier.name()),
                        id + " 照配方材料该在 " + expected + " 档，标签里放在 " + tier.name() + " 档");
            }
        }
        Set<Identifier> missing = new HashSet<>(newBags);
        missing.removeAll(listed);
        context.assertTrue(missing.isEmpty(), "这些新背包哪档都没有：" + missing);
        context.succeed();
    }

    private static String tierOf(GameTestHelper context, List<Tier> tiers, Identifier bag) {
        // 照分档表从上往下：配方里有一格收这档的某种材料就归这档；最后一档不列材料，兜底。
        var recipe = context.getLevel().getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, bag))
                .orElseThrow(() -> new IllegalStateException("没有配方：" + bag)).value();
        List<Ingredient> ingredients = ingredients(recipe);
        for (Tier tier : tiers) {
            if (tier.materials().isEmpty()) {
                return tier.name();
            }
            for (Item material : tier.materials()) {
                if (ingredients.stream().anyMatch(ingredient -> ingredient.test(new ItemStack(material)))) {
                    return tier.name();
                }
            }
        }
        throw new IllegalStateException("分档表最后一档要不列材料，兜住其余的：" + bag);
    }

    private static List<Ingredient> ingredients(Recipe<?> recipe) {
        if (recipe instanceof ShapedRecipe shaped) {
            return shaped.getIngredients().stream().flatMap(Optional::stream).toList();
        }
        return recipe.placementInfo().ingredients();
    }

    private static List<Tier> tiers() {
        JsonObject table = JsonParser.parseString(read(TIERS)).getAsJsonObject();
        List<Tier> tiers = new ArrayList<>();
        for (var element : table.getAsJsonArray("tiers")) {
            JsonObject tier = element.getAsJsonObject();
            List<Item> materials = new ArrayList<>();
            for (var material : tier.getAsJsonArray("materials")) {
                Identifier id = Identifier.parse(material.getAsString());
                materials.add(BuiltInRegistries.ITEM.getOptional(id)
                        .orElseThrow(() -> new IllegalStateException("分档表里的材料不存在：" + id)));
            }
            tiers.add(new Tier(tier.get("name").getAsString(),
                    TagKey.create(Registries.ITEM, Identifier.parse(tier.get("tag").getAsString())),
                    tier.get("price").getAsInt(), materials));
        }
        return tiers;
    }

    private static Set<Identifier> containers(String path) {
        var builder = ItemRegistry.newBuilder();
        try {
            TextFormat.getParser().merge(read(path), builder);
        } catch (IOException failed) {
            throw new IllegalStateException("读不了清单：" + path, failed);
        }
        Set<Identifier> ids = new HashSet<>();
        for (ItemEntry entry : builder.build().getItemsList()) {
            if (entry.hasContainer()) {
                ids.add(Identifier.parse(entry.getId()));
            }
        }
        return ids;
    }

    private static String read(String path) {
        ModContainer mod = FabricLoader.getInstance().getModContainer(MOD).orElseThrow();
        var file = mod.findPath(path).orElseThrow(() -> new IllegalStateException("找不到：" + path));
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException failed) {
            throw new IllegalStateException("读不了：" + path, failed);
        }
    }
}
