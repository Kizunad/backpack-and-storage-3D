package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DragDirectionTest {
    @TempDir
    Path directory;

    @Test
    void missingFileUsesTheDefault() {
        assertEquals(DragDirection.DEFAULT, DragDirection.read(directory.resolve(DragDirection.FILE_NAME)));
    }

    @Test
    void writtenModeIsReadBackAndOtherKeysAreKept() throws Exception {
        Path file = directory.resolve(DragDirection.FILE_NAME);
        Files.writeString(file, "{\"other\": 3}", StandardCharsets.UTF_8);
        for (var mode : DragDirection.Mode.values()) {
            DragDirection.write(file, mode);
            assertEquals(mode, DragDirection.read(file));
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"other\": 3"), text);
        // 只留下目标文件，临时文件都已换掉或删掉。
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void writeCreatesTheConfigDirectory() {
        Path file = directory.resolve("config").resolve(DragDirection.FILE_NAME);
        DragDirection.write(file, DragDirection.Mode.REVERSE);
        assertEquals(DragDirection.Mode.REVERSE, DragDirection.read(file));
    }

    @Test
    void writeOverABrokenFileReplacesIt() throws Exception {
        Path file = directory.resolve(DragDirection.FILE_NAME);
        Files.writeString(file, "{不是 JSON", StandardCharsets.UTF_8);
        DragDirection.write(file, DragDirection.Mode.REVERSE);
        assertEquals(DragDirection.Mode.REVERSE, DragDirection.read(file));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "{不是 JSON",
        "[\"follow\"]",
        "\"reverse\"",
        "{\"horizontalDrag\": \"sideways\"}",
        "{\"horizontalDrag\": 1}",
        "{\"horizontalDrag\": {\"mode\": \"reverse\"}}",
        "{\"horizontalDrag\": null}",
        "{}"
    })
    void brokenOrUnknownContentFallsBackToTheDefault(String content) throws Exception {
        Path file = directory.resolve(DragDirection.FILE_NAME);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        assertEquals(DragDirection.DEFAULT, DragDirection.read(file));
    }

    @Test
    void directoryInPlaceOfTheFileFallsBackToTheDefault() throws Exception {
        Path file = Files.createDirectory(directory.resolve(DragDirection.FILE_NAME));
        Files.writeString(file.resolve("keep"), "x", StandardCharsets.UTF_8);
        assertEquals(DragDirection.DEFAULT, DragDirection.read(file));
        // 写不进去只记日志，不抛异常。
        DragDirection.write(file, DragDirection.Mode.REVERSE);
    }

    @Test
    void readIsCaseInsensitive() throws Exception {
        Path file = directory.resolve(DragDirection.FILE_NAME);
        Files.writeString(file, "{\"horizontalDrag\": \"REVERSE\"}", StandardCharsets.UTF_8);
        assertEquals(DragDirection.Mode.REVERSE, DragDirection.read(file));
    }
}
