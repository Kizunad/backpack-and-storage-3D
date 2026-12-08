package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class LangKeyCategoryTest {
    private static JsonObject lang(String locale) throws Exception {
        var path = "/assets/bs3d/lang/" + locale + ".json";
        try (var in = LangKeyCategoryTest.class.getResourceAsStream(path)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void keyCategoryIsTranslatedInChinese() throws Exception {
        // 控制设置里按键分组的标题：中文界面不能露出英文模组名（走查 D13）。
        String zh = lang("zh_cn").get("key.category.bs3d.general").getAsString();
        String en = lang("en_us").get("key.category.bs3d.general").getAsString();
        assertNotEquals(en, zh, "中文分组名还是英文原文");
        assertTrue(zh.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN),
                "中文分组名里没有汉字：" + zh);
    }
}
