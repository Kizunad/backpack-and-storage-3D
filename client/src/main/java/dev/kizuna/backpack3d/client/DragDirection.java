package dev.kizuna.backpack3d.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 3D 内景水平拖动方向，玩家在内景右上角的按钮上切换，存在客户端本地 config/bs3d-client.json。
 *
 * <p>只管鼠标水平拖动；垂直拖动、滚轮缩放不受影响。
 */
public final class DragDirection {
    public enum Mode {
        /** 内景正面跟着鼠标走：向右拖，正面转向右边，与人物预览的拖动一致。 */
        FOLLOW("follow"),
        /** 与鼠标相反：向右拖，正面转向左边。 */
        REVERSE("reverse");

        private final String id;

        Mode(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        Mode other() {
            return this == FOLLOW ? REVERSE : FOLLOW;
        }

        static Mode byId(String id) {
            for (Mode mode : values()) {
                if (mode.id.equals(id)) {
                    return mode;
                }
            }
            return null;
        }
    }

    /** 缺省方向：跟随（用户 12-04 定）；要改只改这一行。 */
    public static final Mode DEFAULT = Mode.FOLLOW;

    static final String FILE_NAME = "bs3d-client.json";
    static final String KEY = "horizontalDrag";
    private static final int MAX_FILE_BYTES = 64 * 1024;
    private static final Logger LOG = LoggerFactory.getLogger("bs3d");
    private static Mode mode;

    private DragDirection() {}

    /** 当前方向；第一次用到时读配置文件。只在渲染线程调用。 */
    public static Mode mode() {
        if (mode == null) {
            mode = read(file());
        }
        return mode;
    }

    /** 水平拖动换算成偏航角时乘的符号。 */
    static float sign() {
        return mode() == Mode.FOLLOW ? 1 : -1;
    }

    /** 切换方向，立刻生效并写回配置文件；写不进去只记日志，本次运行照样按新方向。 */
    public static Mode toggle() {
        mode = mode().other();
        write(file(), mode);
        return mode;
    }

    /** 仅供测试：设定方向，不读写文件。 */
    static void use(Mode value) {
        mode = value;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** 读不到、读坏了、值不认识都回缺省，不抛异常。 */
    static Mode read(Path file) {
        if (!Files.isRegularFile(file)) {
            return DEFAULT;
        }
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                throw new IllegalArgumentException("文件超过 64 KiB");
            }
            var root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                throw new IllegalArgumentException("顶层不是 JSON 对象");
            }
            var value = root.getAsJsonObject().get(KEY);
            if (value == null) {
                return DEFAULT;
            }
            Mode parsed = value.isJsonPrimitive() ? Mode.byId(value.getAsString().toLowerCase(Locale.ROOT)) : null;
            if (parsed == null) {
                throw new IllegalArgumentException(KEY + " 只能是 follow 或 reverse：" + value);
            }
            return parsed;
        } catch (IOException | RuntimeException invalid) {
            LOG.warn("无法读取 {}，水平拖动方向按缺省 {}：{}", file, DEFAULT.id(), invalid.toString());
            return DEFAULT;
        }
    }

    /** 保留文件里其他键，只改方向；先写同目录临时文件再替换，不对目录做 fsync。 */
    static void write(Path file, Mode value) {
        JsonObject root = new JsonObject();
        try {
            if (Files.isRegularFile(file) && Files.size(file) <= MAX_FILE_BYTES) {
                var existing = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                if (existing.isJsonObject()) {
                    root = existing.getAsJsonObject();
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 旧文件读坏了就整个重写，不影响切换。
        }
        root.addProperty(KEY, value.id());
        try {
            Path parent = file.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            Path temporary = Files.createTempFile(parent, FILE_NAME, ".tmp");
            try {
                Files.writeString(
                        temporary,
                        new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n",
                        StandardCharsets.UTF_8);
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException failure) {
            LOG.warn("无法写入 {}，水平拖动方向只在本次运行有效：{}", file, failure.toString());
        }
    }
}
