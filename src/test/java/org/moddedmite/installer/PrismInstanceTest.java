package org.moddedmite.installer;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class PrismInstanceTest {
    @TempDir Path root;
    private static final String VANILLA = """
            {"formatVersion":1,"components":[{"uid":"org.lwjgl"},
             {"uid":"net.minecraft","version":"1.6.4","cachedRequires":[{"uid":"org.lwjgl"}]}]}
            """;

    private Path instance(String manifest) throws IOException {
        Path dir = Files.createDirectories(root.resolve("instances/My Game"));
        Files.writeString(dir.resolve("mmc-pack.json"), manifest);
        return dir;
    }

    @Test void detectsBothLayoutsAndKeepsTheVanillaJarSeparate() throws Exception {
        Path dir = instance(VANILLA);
        for (String name : new String[]{"minecraft", ".minecraft"}) {
            Path game = Files.createDirectory(dir.resolve(name));
            assertEquals(dir, ClientInstaller.minecraft(game));
            assertEquals(game, PrismInstance.inspect(dir).gameDir());
            Files.delete(game);
        }
        assertEquals(root.resolve("libraries/com/mojang/minecraft/1.6.4/minecraft-1.6.4-client.jar"),
                ClientInstaller.vanilla(dir));
    }

    @Test void rejectsOtherVersionsLoadersAndBrokenManifests() throws Exception {
        for (String source : new String[]{VANILLA.replace("1.6.4", "1.7.10"),
                VANILLA.replace("org.lwjgl", "net.minecraftforge"), "{}"}) {
            Path dir = instance(source);
            assertThrows(IOException.class, () -> PrismInstance.inspect(dir));
            assertEquals(source, Files.readString(dir.resolve("mmc-pack.json")));
        }
    }

    @Test void preservesOriginalAndRejectsReinstallation() throws Exception {
        Path dir = instance(VANILLA);
        var prism = PrismInstance.inspect(dir);
        prism.install(Files.createTempFile(root, "client", ".jar"), "profile");
        assertFalse(Files.readString(dir.resolve("mmc-pack.json")).contains("org.lwjgl"));
        assertEquals("profile", Files.readString(dir.resolve("patches/net.minecraft.json")));
        assertTrue(Files.isRegularFile(dir.resolve(PrismInstance.GAME)));
        try (var backups = Files.newDirectoryStream(dir, ".fish-backup-*")) {
            assertEquals(VANILLA, Files.readString(backups.iterator().next().resolve("mmc-pack.json")));
        }
        assertThrows(IOException.class, prism::checkFresh);
    }

    @Test void rollsBackWhenLauncherChangesManifest() throws Exception {
        Path dir = instance(VANILLA);
        var prism = PrismInstance.inspect(dir);
        Files.writeString(dir.resolve("mmc-pack.json"), "changed");
        Path client = Files.createTempFile(root, "client", ".jar");
        assertThrows(IOException.class, () -> prism.install(client, "profile"));
        assertFalse(Files.exists(dir.resolve(PrismInstance.GAME)));
        assertFalse(Files.exists(dir.resolve("patches/net.minecraft.json")));
        assertEquals("changed", Files.readString(dir.resolve("mmc-pack.json")));
    }
}
