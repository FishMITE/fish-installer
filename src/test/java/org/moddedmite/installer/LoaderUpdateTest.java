package org.moddedmite.installer;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.moddedmite.installer.FishRuntime.Side.*;

class LoaderUpdateTest {
    @TempDir Path dir;

    private FishRuntime runtime(String version) {
        return new FishRuntime(1, version, 25, new FishRuntime.Game("1.6.4", 196), null,
                new FishRuntime.Entry("test.Client", "test.Server"), List.of("example:base:" + version),
                List.of(), List.of("example:legacy:1"), new FishRuntime.Lwjgl(Maven.FISH + version + ":lwjgl3",
                List.of("org.lwjgl:lwjgl:3"), Map.of("linux", List.of("org.lwjgl:lwjgl:3:natives-linux"))),
                version.equals("4.1.0") ? new FishRuntime.Vulkan(List.of("org.lwjgl:lwjgl-vulkan:3"),
                        Map.of("linux", List.of("org.lwjgl:lwjgl-vma:3:natives-linux"))) : null);
    }

    private List<Maven.Library> libraries(FishRuntime data) throws IOException {
        var names = new ArrayList<>(List.of(Maven.FISH + data.loaderVersion()));
        names.addAll(data.classpath(CLIENT, "linux", true));
        return names.stream().map(name -> new Maven.Library(name, Map.of())).toList();
    }

    @Test void updatesPrismPatchWithoutReplacingLaunchArguments() throws Exception {
        var old = runtime("4.0.2");
        var next = runtime("4.1.0");
        String standard = VersionProfile.create("id", old, libraries(old), "macos-arm64", MiteRelease.R195, true);
        String patch = PrismInstance.profile(standard, MiteRelease.R195);
        var update = new LoaderUpdate(dir.resolve("patches"), CLIENT, MiteRelease.R195, old, "linux", true,
                Map.of(PrismInstance.PATCH, patch));
        String changed = update.changes(next, libraries(next)).get(PrismInstance.PATCH);
        var profile = JsonParser.parseString(changed).getAsJsonObject();
        assertEquals("local", profile.getAsJsonObject("mainJar").get("MMC-hint").getAsString());
        assertEquals(25, profile.getAsJsonArray("compatibleJavaMajors").get(0).getAsInt());
        assertTrue(changed.contains("-XstartOnFirstThread"));
        assertTrue(changed.contains("${game_directory}/resourcepacks-R195"));
        assertFalse(changed.contains("${classpath}"));
        assertTrue(changed.contains(Maven.FISH + "4.1.0:lwjgl3"));
        assertFalse(changed.contains(Maven.FISH + "4.0.2"));
    }

    @Test void updatesClientInPlaceAndKeepsUserOptions() throws Exception {
        var old = runtime("4.0.2");
        var next = runtime("4.1.0");
        String id = dir.getFileName().toString();
        String name = id + ".json";
        var libs = new ArrayList<>(libraries(old));
        libs.add(new Maven.Library("custom:extra:2", Map.of()));
        var original = JsonParser.parseString(VersionProfile.create(id, old, libs, "linux", MiteRelease.R195, true))
                .getAsJsonObject();
        original.addProperty("customField", "kept");
        original.getAsJsonObject("arguments").getAsJsonArray("jvm").add("-Xmx4G");
        var update = new LoaderUpdate(dir, CLIENT, MiteRelease.R195, old, "linux", true, Map.of(name, original.toString()));
        String changed = update.changes(next, libraries(next)).get(name);
        var result = JsonParser.parseString(changed).getAsJsonObject();
        assertEquals(original.get("id"), result.get("id"));
        assertEquals(original.get("arguments"), result.get("arguments"));
        assertEquals("kept", result.get("customField").getAsString());
        assertTrue(changed.contains("custom:extra:2"));
        assertTrue(changed.contains("example:legacy:1"));
        assertTrue(changed.contains("lwjgl-vulkan"));
        assertTrue(changed.contains(Maven.FISH + "4.1.0:lwjgl3"));
        assertFalse(changed.contains(Maven.FISH + "4.0.2"));
        assertFalse(changed.contains("example:base:4.0.2"));
    }

    @Test void repairsOldSameVersionProfileAndDoesNotRewriteItTwice() throws Exception {
        var data = runtime("4.1.0");
        String name = dir.getFileName() + ".json";
        var libs = libraries(data);
        var incomplete = libs.stream().filter(l -> !l.name().contains("vulkan")).toList();
        String json = VersionProfile.create("id", data, incomplete, "linux", MiteRelease.R196, true);
        var update = new LoaderUpdate(dir, CLIENT, MiteRelease.R196, data, "linux", true, Map.of(name, json));
        var repaired = update.changes(data, libs);
        assertTrue(repaired.get(name).contains("lwjgl-vulkan"));
        var again = new LoaderUpdate(dir, CLIENT, MiteRelease.R196, data, "linux", true, repaired);
        assertTrue(again.changes(data, libs).isEmpty());
    }

    @Test void linksSharedR196PackOnlyWhenNoLocalChoiceExists() throws Exception {
        var data = runtime("4.1.0");
        var libs = libraries(data);
        var folder = Files.createDirectories(dir.resolve("versions/my-game"));
        String json = VersionProfile.create("my-game", data, libs, "linux", MiteRelease.R196, false);
        var update = new LoaderUpdate(folder, CLIENT, MiteRelease.R196, data, "linux", true, Map.of("my-game.json", json));
        assertTrue(update.changes(data, libs).isEmpty());
        Files.createFile(Files.createDirectory(dir.resolve("resourcepacks")).resolve(Resources.PACK));
        assertTrue(update.changes(data, libs).get("my-game.json").contains("--resourcePackDir"));
        Files.createFile(Files.createDirectory(folder.resolve("resourcepacks")).resolve("custom.zip"));
        assertTrue(update.changes(data, libs).isEmpty());
    }

    @Test void updatesBothServerScriptsAndBacksUpCustomJvmFlags() throws Exception {
        var old = runtime("4.0.2");
        ServerInstaller.writeScripts(dir, old, old.classpath(SERVER, null, true));
        Path world = Files.writeString(dir.resolve("level.dat"), "keep");
        var originals = new HashMap<String, String>();
        for (String name : List.of("start.sh", "start.bat")) {
            Path script = dir.resolve(name);
            String custom = Files.readString(script).replace(" -cp ", " -Xmx2G -cp ");
            Files.writeString(script, custom);
            originals.put(name, custom);
        }
        var update = new LoaderUpdate(dir, SERVER, MiteRelease.R196, old, null, true, originals);
        var changes = update.changes(runtime("4.1.0"), List.of());
        Path backup = LoaderUpdate.commit(dir, originals, changes, update.version());
        for (String name : originals.keySet()) {
            String script = Files.readString(dir.resolve(name));
            assertTrue(script.contains("fishloader-4.1.0.jar"));
            assertFalse(script.contains("4.0.2"));
            assertTrue(script.contains("legacy-1.jar"));
            assertTrue(script.contains("-Xmx2G"));
            assertFalse(script.contains("lwjgl"));
            assertEquals(originals.get(name), Files.readString(backup.resolve(name)));
        }
        if (dir.getFileSystem().supportedFileAttributeViews().contains("posix"))
            assertTrue(Files.isExecutable(dir.resolve("start.sh")));
        assertEquals("keep", Files.readString(world));
    }

    @Test void rejectsDowngradesAndUnrelatedOrChangedFiles() throws Exception {
        assertThrows(IOException.class, () -> LoaderUpdate.inspect(dir));
        var update = new LoaderUpdate(dir, SERVER, MiteRelease.R196, runtime("4.0.10"), null, false, Map.of());
        assertThrows(IOException.class, () -> update.checkTarget("4.0.9"));
        assertThrows(IOException.class, () -> update.checkTarget("../4.0.11"));
        update.checkTarget("4.0.10");
        update.checkTarget("4.1.0");
        Path file = Files.writeString(dir.resolve("start.sh"), "user edit");
        assertThrows(IOException.class, () -> LoaderUpdate.commit(dir, Map.of("start.sh", "old"),
                Map.of("start.sh", "replacement"), "4.0.10"));
        assertEquals("user edit", Files.readString(file));
    }
}
