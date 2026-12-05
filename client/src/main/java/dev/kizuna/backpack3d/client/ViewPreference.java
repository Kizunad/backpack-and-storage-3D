package dev.kizuna.backpack3d.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tomlj.Toml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 上次用的背包视图，存在 config/bs3d/view.toml。
 *
 * <p>和玩家手写的 config.toml 分开放：这个文件由游戏改写，不会冲掉 config.toml 里的注释和模型登记。
 */
public final class ViewPreference {
    static final String FILE = "view.toml";
    /** 第一次打开用简化视图。 */
    static final BagView DEFAULT = BagView.SIMPLE;
    private static final Logger LOG = LoggerFactory.getLogger("bs3d");
    private static final int MAX_BYTES = 4096;
    private final Path file;
    private BagView view;

    public ViewPreference(Path directory) {
        file = directory.resolve(FILE);
        view = read(file);
    }

    public BagView view() {
        return view;
    }

    /** 选择变了就立刻落盘；写不进去只告警，这一局照新选择用。 */
    public void view(BagView next) {
        if (next == view) {
            return;
        }
        view = next;
        try {
            write(file, next);
        } catch (IOException failure) {
            LOG.warn("背包视图偏好没有存下来：{}", file, failure);
        }
    }

    static BagView read(Path file) {
        // 文件没有、太大、写坏了都按缺省视图开，不拦着玩家开背包。
        if (!Files.isRegularFile(file)) {
            return DEFAULT;
        }
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new IllegalArgumentException("文件超过 " + MAX_BYTES + " 字节");
            }
            var document = Toml.parse(file);
            if (document.hasErrors()) {
                throw new IllegalArgumentException(document.errors().toString());
            }
            String value = document.getString("view.bag");
            if (value == null) {
                return DEFAULT;
            }
            return BagView.of(value);
        } catch (IOException | IllegalArgumentException invalid) {
            LOG.warn("背包视图偏好读不出来，按简化视图打开：{}", file, invalid);
            return DEFAULT;
        }
    }

    static void write(Path file, BagView view) throws IOException {
        // 先写临时文件再改名，写到一半断电不会留下半个文件。
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(FILE + ".tmp");
        String content = "# 由游戏改写：上次用的背包视图，simple 是简化视图，volume 是完整视图。\n"
                + "[view]\nbag = \"" + view.key() + "\"\n";
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
