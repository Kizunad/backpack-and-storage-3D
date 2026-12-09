package dev.kizuna.backpack3d.client;

import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.client.scene.SceneLibrary;
import dev.kizuna.inventoryui.client.scene.SceneScript;
import dev.kizuna.inventoryui.client.scene.SceneTheme;
import dev.kizuna.inventoryui.scene.SceneDocument;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 帮助面板里的几段立体示范：有哪几段，和把示范数据配上玩家当下的按键。
 * 数据在 {@code assets/bs3d/scene_demos/controls/<名字>.json}：按键写 {@code $rotate_yaw}、{@code $rotate_pitch}
 * 的地方换成配置里的左右转、上下转键；每步的字里 {@code %1$s} 是打开背包键，{@code %2$s}、{@code %3$s} 是那两个转向键。
 */
public final class ControlsDemos {
    /** 各段示范的名字，也是帮助面板上按钮的顺序。 */
    public static final List<String> NAMES = List.of("drag", "rotate", "lid", "wear", "ground");
    static final String YAW_KEY = "$rotate_yaw";
    static final String PITCH_KEY = "$rotate_pitch";
    private static final String NAMESPACE = "bs3d";
    private static final String FOLDER = "controls/";

    private ControlsDemos() {
        // 只有静态方法。
    }

    /** 这一段示范的数据 ID。 */
    public static Identifier scene(String name) {
        return Identifier.fromNamespaceAndPath(NAMESPACE, FOLDER + name);
    }

    /** 帮助面板上这一段的按钮写什么。 */
    static Component chip(String name) {
        return Component.translatable("bs3d.demo." + name + ".chip");
    }

    /** 配好按键的示范；示范数据读不到时为空。 */
    static Optional<SceneScript> script(String name, VolumeModule module) {
        return SceneLibrary.find(scene(name)).map(document -> bound(document, module));
    }

    private static SceneScript bound(SceneDocument scene, VolumeModule module) {
        String open = module.openKeyName();
        String yaw = module.rotateYaw().getDisplayName().getString();
        String pitch = module.rotatePitch().getDisplayName().getString();
        List<SceneDocument.Step> steps = new ArrayList<>();
        List<Component> captions = new ArrayList<>();
        List<Component> details = new ArrayList<>();
        for (SceneDocument.Step step : scene.steps()) {
            steps.add(step.bound(YAW_KEY, yaw).bound(PITCH_KEY, pitch));
            captions.add(worded(step.text(), open, yaw, pitch));
            details.add(worded(step.detail(), open, yaw, pitch));
        }
        var keyed = new SceneDocument(scene.title(), scene.camera(), scene.structures(), scene.blocks(),
                scene.actors(), steps);
        return new SceneScript(keyed, worded(scene.title(), open, yaw, pitch), captions, details, Map.of());
    }

    private static Component worded(String key, String open, String yaw, String pitch) {
        // 没写字的步骤留空；句子里没用到的键名不起作用。
        return key.isEmpty() ? Component.empty() : Component.translatable(key, open, yaw, pitch);
    }

    /** 示范面板的配色跟着背包界面现在的主题走。 */
    static SceneTheme theme() {
        int stage = color(ThemeTokens.PREVIEW_BACKGROUND);
        return new SceneTheme(stage, stage, color(ThemeTokens.BORDER), color(ThemeTokens.TEXT),
                color(ThemeTokens.MUTED_TEXT), color(ThemeTokens.ACCENT), color(ThemeTokens.CONTROL_HOVER),
                color(ThemeTokens.CONTROL), color(ThemeTokens.PANEL), color(ThemeTokens.TEXT));
    }

    private static int color(String token) {
        return InventoryUiClient.runtime().color(token);
    }
}
