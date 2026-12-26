package dev.kizuna.backpack3d.gametest;

import com.google.gson.JsonParser;
import dev.kizuna.backpack3d.item.ContainerItems;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.TreeMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** 背包图鉴每一行名字后面写着内部大小（宽×深×高），要和物品清单一致，也不能漏掉哪一件。改清单后跑 scripts/bag_guide_sizes.py。 */
public final class BagGuideGameTest {
    private static final String GUIDE = "/data/bs3d/dialog/bag_guide.json";

    @GameTest
    public void everyBagIsListedWithItsRegisteredInsideSize(GameTestHelper context) throws IOException {
        var listed = new TreeMap<String, String>();
        try (var reader = new InputStreamReader(ContainerItems.class.getResourceAsStream(GUIDE), StandardCharsets.UTF_8)) {
            for (var element : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("body")) {
                var entry = element.getAsJsonObject();
                if (!entry.has("item")) {
                    continue;
                }
                String id = entry.getAsJsonObject("item").get("id").getAsString();
                String size = entry.getAsJsonObject("description").getAsJsonObject("contents").getAsJsonArray("extra")
                        .get(0).getAsJsonObject().get("text").getAsString().strip();
                context.assertTrue(listed.put(id, size) == null, "图鉴里重复列了：" + id);
            }
        }
        var registered = new TreeMap<String, String>();
        for (var type : ContainerItems.types().values()) {
            if (type.id().getNamespace().equals("bs3d")) {
                var inside = type.inside();
                registered.put(type.id().toString(),
                        inside.getWidth() + "×" + inside.getDepth() + "×" + inside.getHeight());
            }
        }
        context.assertTrue(listed.equals(registered), "图鉴和清单对不上：图鉴 " + listed + "；清单 " + registered);
        context.succeed();
    }
}
