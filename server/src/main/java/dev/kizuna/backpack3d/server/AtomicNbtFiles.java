package dev.kizuna.backpack3d.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** 完整写入并刷盘后原子替换，失败时不以半份 NBT 覆盖现有文件。 */
final class AtomicNbtFiles {
    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");

    private AtomicNbtFiles() {}

    static void write(Path target, CompoundTag nbt) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), "bs3d-", ".tmp");
        try {
            NbtIo.writeCompressed(nbt, temporary);
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(
                    temporary,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            syncDirectory(target.getParent());
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void syncDirectory(Path directory) throws IOException {
        // 改名本身记在目录里：不刷目录，断电后可能回到改名之前，「已提交」的日志或快照凭空消失。
        // Linux、macOS 能以只读打开目录并刷盘；Windows 不允许打开目录，NTFS 的改名由文件系统日志保证，跳过。
        if (WINDOWS) {
            return;
        }
        try (var channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }
}
