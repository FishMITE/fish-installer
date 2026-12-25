package org.moddedmite.installer;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class RtxRuntimeTest {
    @TempDir Path root;

    private FishRuntime runtime(FishRuntime.RtxWindows rtx) {
        return new FishRuntime(1, "1.2.3", 25, new FishRuntime.Game("1.6.4", 196), null,
                new FishRuntime.Entry("test.Client", "test.Server"), List.of(), List.of(), List.of(),
                new FishRuntime.Lwjgl(Maven.FISH + "1.2.3:lwjgl3", List.of(), Map.of("windows", List.of("a:b:1"))),
                null, rtx);
    }

    @Test void legacyAndNonWindowsSkipDownloadsAndInvalidHashesFailClosed() throws Exception {
        var invalid = runtime(new FishRuntime.RtxWindows("bad", RtxRuntime.SDK));
        for (String platform : List.of("macos", "linux", "windows-arm64"))
            assertTrue(RtxRuntime.install(root, invalid, platform, true, (n,s) -> fail(s)).isEmpty());
        assertTrue(RtxRuntime.install(root, runtime(null), "windows", true, (n,s) -> fail(s)).isEmpty());
        assertThrows(IOException.class, () -> RtxRuntime.install(root, invalid, "windows", true, (n,s) -> fail(s)));
    }

    @Test void uncheckedSkipsFetchAndPreservesExistingPaths() throws Exception {
        var data = runtime(new FishRuntime.RtxWindows("bad", RtxRuntime.SDK));
        var flags = RtxRuntime.install(root, data, "windows", false, (n,s) -> fail(s));
        assertTrue(flags.isEmpty());
        assertFalse(Files.exists(root.resolve(".fish-installer")));
        var json = VersionProfile.create("sample", data, List.of(), "windows", MiteRelease.R196, true, flags);
        assertFalse(json.contains("fish.rtx."));
        var profile = JsonParser.parseString(json).getAsJsonObject();
        profile.getAsJsonObject("arguments").getAsJsonArray("jvm").add("-Dfish.rtx.library=custom");
        assertFalse(RtxRuntime.update(profile, flags));
        assertTrue(profile.toString().contains("library=custom"));
    }

    @Test void installAndUpdatePreserveUserSettingsAndAreIdempotent() throws Exception {
        var args = List.of("-Dfish.rtx.library=C:/测试 目录/FishRTX.dll",
                "-Dfish.rtx.installedSha256=" + "1".repeat(64), "-Dfish.rtx.streamline=C:/SDK");
        var data = runtime(null);
        var json = VersionProfile.create("sample", data, List.of(), "windows", MiteRelease.R195, false, args);
        var profile = JsonParser.parseString(json).getAsJsonObject();
        var jvm = profile.getAsJsonObject("arguments").getAsJsonArray("jvm");
        for (String arg : args) assertTrue(jvm.contains(new JsonPrimitive(arg)));
        jvm.add("-Dfish.rtx.dlss=quality");
        jvm.add("-Dfish.rtx.library=old");
        jvm.add("-Dfish.rtx.installedSha256=stale");
        String file = root.getFileName() + ".json";
        var update = new LoaderUpdate(root, FishRuntime.Side.CLIENT, MiteRelease.R195, data,
                "windows", false, Map.of(file, profile.toString()));
        var result = update.changes(data, List.of(), args);
        var updated = JsonParser.parseString(result.get(file)).getAsJsonObject();
        assertTrue(updated.toString().contains("-Dfish.rtx.dlss=quality"));
        assertFalse(updated.toString().contains("library=old"));
        assertFalse(updated.toString().contains("installedSha256=stale"));
        assertFalse(RtxRuntime.update(updated, args));
        assertTrue(RtxRuntime.update(updated, args.subList(0,2)));
        assertFalse(updated.toString().contains("rtx.streamline"));
    }

    @Test void productionOnlyAndDamagedCacheRepair() throws Exception {
        Path zip = root.resolve("sdk.zip");
        Path target = root.resolve("游戏 目录/sdk");
        List<String> names = new ArrayList<>(List.of("license.txt", "3rd-party-licenses.md",
                "../escape", "bin/x64/development/sl.common.dll", "bin/x64/other.dll"));
        for (var file : RtxRuntime.PLUGINS) names.add("bin/x64/" + file);
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (String name : names) {
                out.putNextEntry(new ZipEntry(name));
                out.write(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        RtxRuntime.unpack(zip, target, true);
        assertFalse(Files.exists(target.resolveSibling("escape")));
        assertFalse(Files.exists(target.resolve("other.dll")));
        Path dll = target.resolve("sl.common.dll");
        assertEquals("bin/x64/sl.common.dll", Files.readString(dll));
        Files.writeString(dll, "changed");
        Files.delete(target.resolve("sl.interposer.dll"));
        RtxRuntime.unpack(zip, target, true);
        assertEquals("bin/x64/sl.common.dll", Files.readString(dll));
        assertTrue(Files.isRegularFile(target.resolve("sl.interposer.dll")));
        Files.writeString(target.resolve("unknown.dll"), "unknown");
        assertThrows(IOException.class, () -> RtxRuntime.unpack(zip, target, true));
        assertThrows(IOException.class, () -> RtxRuntime.unpack(zip, root.resolve("bridge"), false));
        assertFalse(Files.exists(root.resolve("bridge")));
    }
}
