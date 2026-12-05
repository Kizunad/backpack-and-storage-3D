package dev.kizuna.backpack3d.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ViewPreferenceTest {
    @TempDir Path directory;

    @Test
    void firstRunIsSimpleAndDoesNotWriteUntilThePlayerChooses() {
        var preference = new ViewPreference(directory);
        assertEquals(BagView.SIMPLE, preference.view());
        assertFalse(Files.exists(directory.resolve(ViewPreference.FILE)));
        // 选回同一个视图不算改动，不落盘。
        preference.view(BagView.SIMPLE);
        assertFalse(Files.exists(directory.resolve(ViewPreference.FILE)));
    }

    @Test
    void switchingToVolumeAndBackIsOnDiskAfterEachSwitch() throws IOException {
        var preference = new ViewPreference(directory);
        preference.view(BagView.VOLUME);
        assertTrue(Files.readString(directory.resolve(ViewPreference.FILE)).contains("bag = \"volume\""));
        // 另开一个实例相当于重启游戏：读到的是盘上的选择。
        assertEquals(BagView.VOLUME, new ViewPreference(directory).view());
        preference.view(BagView.SIMPLE);
        assertTrue(Files.readString(directory.resolve(ViewPreference.FILE)).contains("bag = \"simple\""));
        assertEquals(BagView.SIMPLE, new ViewPreference(directory).view());
        assertFalse(Files.exists(directory.resolve(ViewPreference.FILE + ".tmp")));
    }

    @Test
    void brokenOrUnknownFileFallsBackToSimple() throws IOException {
        Path file = directory.resolve(ViewPreference.FILE);
        Files.writeString(file, "[view\nbag = ");
        assertEquals(BagView.SIMPLE, new ViewPreference(directory).view());
        Files.writeString(file, "[view]\nbag = \"hologram\"\n");
        assertEquals(BagView.SIMPLE, new ViewPreference(directory).view());
        Files.writeString(file, "[other]\nkey = 1\n");
        assertEquals(BagView.SIMPLE, new ViewPreference(directory).view());
        // 坏文件不挡着玩家重新选：选了以后照常落盘。
        var preference = new ViewPreference(directory);
        preference.view(BagView.VOLUME);
        assertEquals(BagView.VOLUME, new ViewPreference(directory).view());
    }

    @Test
    void otherViewFlipsBetweenTheTwo() {
        assertEquals(BagView.VOLUME, BagView.SIMPLE.other());
        assertEquals(BagView.SIMPLE, BagView.VOLUME.other());
        assertEquals(BagView.VOLUME, BagView.of("volume"));
    }
}
