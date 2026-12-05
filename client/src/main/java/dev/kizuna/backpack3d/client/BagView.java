package dev.kizuna.backpack3d.client;

/** 背包的两种视图：简化视图（原版页面右侧一栏固定镜头的内景，物品自动存取），或完整视图（能转动、自己摆放的三维页）。 */
public enum BagView {
    SIMPLE("simple"),
    VOLUME("volume");

    private final String key;

    BagView(String key) {
        this.key = key;
    }

    /** 写进 view.toml 的值。 */
    public String key() {
        return key;
    }

    public BagView other() {
        return this == SIMPLE ? VOLUME : SIMPLE;
    }

    static BagView of(String key) {
        for (BagView view : values()) {
            if (view.key.equals(key)) {
                return view;
            }
        }
        throw new IllegalArgumentException("view.bag 必须为 simple 或 volume：" + key);
    }
}
