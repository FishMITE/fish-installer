package org.moddedmite.installer;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.*;

import static org.junit.jupiter.api.Assertions.*;

class InstallerTest {
    @TempDir Path dir;

    @Test void portableLayoutAndNonDestructiveInstall() throws Exception {
        var root = Files.createDirectories(dir.resolve(".minecraft"));
        var base = Files.createDirectories(root.resolve("versions/1.6.4"));
        assertEquals(root, ClientInstaller.minecraft(dir));
        assertEquals(root, ClientInstaller.minecraft(root));
        Files.writeString(base.resolve("1.6.4.jar"), "invalid");
        var job = new ClientInstaller(root, "4.0.2", "new", false, true);
        assertThrows(IOException.class, () -> job.install((n, s) -> {}));
        assertFalse(Files.exists(root.resolve("versions/new")));
        var existing = Files.createDirectories(root.resolve("versions/new"));
        assertTrue(assertThrows(IOException.class, () -> job.install((n, s) -> {})).getMessage().contains("已存在"));
        assertTrue(Files.exists(existing));
        assertEquals("invalid", Files.readString(ClientInstaller.vanilla(root)));
    }

    @Test void installPackOnlyInSharedDirectoryAndKeepExistingCopy() throws Exception {
        Path kit = dir.resolve("kit.zip");
        try (var zip = new JarOutputStream(Files.newOutputStream(kit))) {
            zip.putNextEntry(new JarEntry("MITE 1.6.4 Installation Files/1.6.4-MITE/" + Resources.PACK));
            zip.write(new byte[] {1, 2, 3});
        }
        Path pack = dir.resolve("resourcepacks").resolve(Resources.PACK);
        Resources.installPack(dir, kit);
        assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(pack));
        Files.writeString(pack, "custom");
        Resources.installPack(dir, kit);
        assertEquals("custom", Files.readString(pack));
    }

    @Test void keepUnpackedResourcePack() throws Exception {
        Path shared = Files.createDirectories(dir.resolve("resourcepacks"));
        Files.createDirectory(shared.resolve("MITE Resource Pack 1.6.4"));
        Resources.installPack(dir, dir.resolve("unused.zip"));
        assertFalse(Files.exists(shared.resolve(Resources.PACK)));
    }

    @Test void versionAndLibraryPathsCannotEscape() {
        for (String name : List.of("..", "../test", "sub\\folder", "test:", "CON", ".", "a."))
            assertThrows(IllegalArgumentException.class, () -> InstallPaths.namedDirectory(dir, name, "服务端名称"));
        assertEquals(dir.resolve("我的 MITE 1.6.4"), InstallPaths.namedDirectory(dir, "我的 MITE 1.6.4", "服务端名称"));
        assertThrows(IllegalArgumentException.class, () -> Maven.path("org.example:../test:1"));
        assertThrows(IllegalArgumentException.class, () -> Maven.path("org.example:a:.."));
        assertEquals("org/lwjgl/lwjgl/3/lwjgl-3-natives-macos-arm64.jar",
                Maven.path("org.lwjgl:lwjgl:3:natives-macos-arm64"));
    }

    @Test void serverGetsItsOwnFolderInsideAnExistingParent() throws IOException {
        Path sibling = Files.writeString(dir.resolve("notes.txt"), "unchanged");
        Path target = InstallPaths.namedDirectory(dir, "FishServer", "服务端名称");
        assertEquals(dir.resolve("FishServer"), target);
        assertFalse(Files.exists(target));
        assertEquals("unchanged", Files.readString(sibling));
        for (String value : List.of("", " ", ".", "..", "/absolute", "nested/path", "a:b", "file."))
            assertThrows(IllegalArgumentException.class, () -> InstallPaths.namedDirectory(dir, value, "服务端名称"));
    }

    @Test void releasesSortedByNumber() throws Exception {
        var xml = "<versions><version>4.0.2</version><version>4.0.11</version><version>5.0.0-SNAPSHOT</version></versions>";
        assertEquals(List.of("4.0.11","4.0.2"), Maven.parseVersions(xml.getBytes()));
    }

    @Test void nativeClassifiersMatchArchitecture() {
        for (String os : List.of("Windows 11", "Mac OS X", "Linux")) {
            String expected = os.startsWith("Win") ? "windows" : os.startsWith("Mac") ? "macos" : "linux";
            assertEquals(expected, FishRuntime.platform(os, "amd64"));
            assertEquals(expected + "-arm64", FishRuntime.platform(os, "aarch64"));
        }
        assertThrows(IllegalArgumentException.class, () -> FishRuntime.platform("Linux", "x86"));
    }

    private FishRuntime runtime(String version, List<String> base) {
        return new FishRuntime(1, version, 25, new FishRuntime.Game("1.6.4", 196),
                new FishRuntime.Entry("test.Client", "test.Server"), base, List.of("com.google.guava:guava:33.0"),
                List.of("example:legacy:1"), new FishRuntime.Lwjgl(Maven.FISH + version + ":lwjgl3",
                List.of("org.lwjgl:lwjgl:3"), Map.of("macos-arm64", List.of("org.lwjgl:lwjgl:3:natives-macos-arm64"))));
    }

    @Test void selectedJarControlsTheClasspath() throws Exception {
        for (String v : List.of("4.0.1", "4.0.2")) {
            boolean fastutil = v.equals("4.0.2");
            var data = runtime(v, fastutil ? List.of("it.unimi.dsi:fastutil:8.5.12") : List.of());
            Path file = dir.resolve(v + ".jar");
            try (var jar = new JarOutputStream(Files.newOutputStream(file))) {
                jar.putNextEntry(new JarEntry("META-INF/fishloader/runtime.json"));
                jar.write(new Gson().toJson(data).getBytes());
                jar.putNextEntry(new JarEntry("test/Client.class"));
            }
            var loaded = FishRuntime.read(file, v, FishRuntime.Side.CLIENT);
            var libs = loaded.classpath(FishRuntime.Side.CLIENT, "macos-arm64", false);
            assertEquals(fastutil, libs.contains("it.unimi.dsi:fastutil:8.5.12"));
            assertTrue(libs.contains(Maven.FISH + v + ":lwjgl3"));
            assertFalse(libs.contains("example:legacy:1"));
            assertTrue(loaded.classpath(FishRuntime.Side.CLIENT, "macos-arm64", true).contains("example:legacy:1"));
            assertThrows(IOException.class, () -> FishRuntime.read(file, "4.0.3", FishRuntime.Side.CLIENT));
            assertThrows(IOException.class, () -> loaded.classpath(FishRuntime.Side.CLIENT, "windows", false));
        }
    }

    @Test void serverUsesOnlyCommonLibrariesAndTheServerEntry() throws Exception {
        var common = List.of("it.unimi.dsi:fastutil:8.5.12");
        var data = runtime("4.0.2", common);
        Path file = dir.resolve("fishloader.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(file))) {
            jar.putNextEntry(new JarEntry("META-INF/fishloader/runtime.json"));
            jar.write(new Gson().toJson(data).getBytes());
            jar.putNextEntry(new JarEntry("test/Server.class"));
        }
        var loaded = FishRuntime.read(file, "4.0.2", FishRuntime.Side.SERVER);
        assertThrows(IOException.class, () -> FishRuntime.read(file, "4.0.2", FishRuntime.Side.CLIENT));
        assertEquals(common, loaded.classpath(FishRuntime.Side.SERVER, null, false));
        assertTrue(loaded.classpath(FishRuntime.Side.SERVER, null, true).contains("example:legacy:1"));
        ServerInstaller.writeScripts(dir, loaded, common);
        for (String script : List.of("start.sh", "start.bat")) {
            String text = Files.readString(dir.resolve(script));
            assertTrue(text.contains("test.Server nogui"));
            assertTrue(text.contains("fishloader-4.0.2.jar"));
            assertTrue(text.contains("fastutil-8.5.12.jar"));
            assertTrue(text.contains("MITE-HDS.jar"));
            assertFalse(text.contains("lwjgl3"));
            assertFalse(text.contains("test.Client"));
        }
    }

    @Test void generatedScriptStartsServerOnCurrentPlatform() throws Exception {
        var data = runtime("4.0.2", List.of());
        Path stage = Files.createDirectory(dir.resolve("Fish Server"));
        Path loader = stage.resolve("libraries").resolve(Maven.path(Maven.FISH + data.loaderVersion()));
        Files.createDirectories(loader.getParent());
        try (var jar = new JarOutputStream(Files.newOutputStream(loader));
             var entry = test.Server.class.getResourceAsStream("/test/Server.class")) {
            jar.putNextEntry(new JarEntry("test/Server.class"));
            entry.transferTo(jar);
        }
        ServerInstaller.writeScripts(stage, data, List.of());

        var command = System.getProperty("os.name").startsWith("Windows")
                ? new ProcessBuilder("cmd.exe", "/d", "/c", "start.bat", "probe")
                : new ProcessBuilder("./start.sh", "probe");
        command.environment().put("JAVA_HOME", System.getProperty("java.home"));
        Path log = dir.resolve("server.log");
        var process = command.directory(stage.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Server script timed out");
            String output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
            assertTrue(output.lines().anyMatch("nogui|probe"::equals), output);
        } finally {
            process.destroyForcibly();
        }
    }

    @Test void autoDownloadChecksDestinationBeforeNetworkAccess() throws Exception {
        Path output = Files.createDirectory(dir.resolve("server"));
        Files.writeString(output.resolve("world.dat"), "saved");
        var job = new ServerInstaller(Optional.empty(), output, "4.0.2", false, dir);
        assertThrows(IOException.class, () -> job.install((n, s) -> fail("不应开始下载")));
        assertEquals("saved", Files.readString(output.resolve("world.dat")));
    }

    @Test void rejectWrongServerJarAndProtectExistingWorld() throws Exception {
        Path fake = Files.writeString(dir.resolve("server.jar"), "incorrect");
        Path output = dir.resolve("output");
        var server = new ServerInstaller(Optional.of(fake), output, "4.0.2", false, dir);
        assertThrows(IOException.class, () -> server.install((n, s) -> {}));
        assertFalse(Files.exists(output));
        Path world = Files.createDirectories(output.resolve("world"));
        assertTrue(assertThrows(IOException.class, () -> server.install((n, s) -> {}))
                .getMessage().contains("空目录"));
        assertTrue(Files.exists(world));
        assertEquals("incorrect", Files.readString(fake));
    }

    @Test void rejectConflictingLibraries() {
        for (String lib : List.of("com.google.guava:guava:14.0","org.lwjgl.lwjgl:lwjgl:2.9.0","net.java.jinput:jinput:2.0.5"))
            assertThrows(IOException.class, () -> runtime("4.0.2", List.of(lib)).classpath(FishRuntime.Side.CLIENT, "macos-arm64", false));
    }

    @Test void independentProfileUsesJava25AndPlatformJvmArguments() {
        var runtime = runtime("4.0.2", List.of());
        var json = JsonParser.parseString(VersionProfile.create("test", runtime, List.of(), "macos-arm64")).getAsJsonObject();
        assertFalse(json.has("inheritsFrom"));
        assertFalse(json.has("downloads"));
        assertEquals("test.Client", json.get("mainClass").getAsString());
        assertEquals(25, json.getAsJsonObject("javaVersion").get("majorVersion").getAsInt());
        assertEquals("java-runtime-epsilon", json.getAsJsonObject("javaVersion").get("component").getAsString());
        assertTrue(json.toString().contains("-XstartOnFirstThread"));
        assertFalse(VersionProfile.create("test", runtime, List.of(), "linux").contains("-XstartOnFirstThread"));
    }
}
