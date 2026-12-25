package org.moddedmite.installer;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.zip.ZipFile;

import static org.moddedmite.installer.Language.text;

/** Windows client assets are not Java libraries and must never enter the classpath. */
final class RtxRuntime {
    private RtxRuntime() {}

    static final String SDK = "2.14.16";
    static final String SDK_SHA256 = "32041e51db0cab709a271b72a352281b690c2abbd669a827809401a5dd23956b";
    static final String SDK_FILE = "streamline-sdk-v" + SDK + ".zip";
    static final String SDK_URL = "https://github.com/NVIDIA-RTX/Streamline/releases/download/v" + SDK + "/" + SDK_FILE;
    private static final String INSTALLED = "-Dfish.rtx.installedSha256=";
    private static final String LIBRARY = "-Dfish.rtx.library=";
    private static final String STREAMLINE = "-Dfish.rtx.streamline=";
    private static final List<String> BRIDGE = List.of("FishRTX.dll", "licenses/MathLib.txt",
            "licenses/NRD.txt", "licenses/ShaderMake-third-party.txt", "licenses/ShaderMake.txt",
            "licenses/Streamline.txt", "licenses/llvm-mingw.txt");
    static final List<String> PLUGINS = List.of("sl.interposer.dll", "sl.common.dll", "sl.dlss.dll",
            "sl.dlss_d.dll", "nvngx_dlss.dll", "nvngx_dlssd.dll", "sl.dlss_g.dll", "nvngx_dlssg.dll",
            "sl.reflex.dll", "sl.pcl.dll", "NvLowLatencyVk.dll", "nvngx_dlss.license.txt", "reflex.license.txt");

    static boolean supportedHost() {
        String os = System.getProperty("os.name");
        return os.startsWith("Windows") && "windows".equals(FishRuntime.platform(os, System.getProperty("os.arch")));
    }

    static List<String> install(Path root, FishRuntime runtime, String platform, boolean requested,
                                BiConsumer<Integer, String> progress) throws IOException {
        var info = runtime.rtxWindows();
        if (!requested || !"windows".equals(platform) || info == null) return List.of();
        if (!SDK.equals(info.streamline()) || info.sha256() == null || !info.sha256().matches("[0-9a-f]{64}"))
            throw new IOException(text("rtx.invalid"));
        String path = Maven.path(Maven.FISH + runtime.loaderVersion() + ":rtx-windows-x64").replaceFirst("[.]jar$", ".zip");
        Path cache = root.toAbsolutePath().normalize().resolve(".fish-installer");
        Path base = root.toAbsolutePath().normalize().resolve("libraries/org/moddedmite/rtx");
        Path bridge = base.resolve(runtime.loaderVersion()).resolve(info.sha256().substring(0, 16));
        Path archive = cache.resolve(Path.of(path).getFileName());
        progress.accept(80, text("rtx.native"));
        Downloads.fetch(Maven.RELEASES + path, archive, info.sha256());
        unpack(archive, bridge, false);
        Path dll = bridge.resolve("FishRTX.dll");
        String library = LIBRARY + dll;
        String installed = INSTALLED + Downloads.hash(dll, "SHA-256");
        Path sdk = base.resolve("streamline-" + SDK);
        Path source = cache.resolve(SDK_FILE);
        progress.accept(81, text("rtx.download"));
        try {
            Downloads.fetch(SDK_URL, source, SDK_SHA256);
            unpack(source, sdk, true);
        } catch (IOException e) {
            // The optional SDK must not prevent a normal client or NRD installation.
            if (e instanceof InterruptedIOException && Thread.currentThread().isInterrupted()) throw e;
            progress.accept(81, text("rtx.offline", e.getMessage()));
            return List.of(library, installed);
        }
        return List.of(library, installed, STREAMLINE + sdk);
    }

    // Only materialize the exact production files, never archive-supplied paths or development DLLs.
    static void unpack(Path source, Path destination, boolean sdk) throws IOException {
        var files = new LinkedHashMap<String, String>();
        if (sdk) {
            for (String file : PLUGINS) files.put("bin/x64/" + file, file);
            files.put("license.txt", "licenses/license.txt");
            files.put("3rd-party-licenses.md", "licenses/3rd-party-licenses.md");
        } else {
            for (String file : BRIDGE) files.put(file, file);
        }
        Path parent = Files.createDirectories(destination.getParent());
        Path stage = Files.createTempDirectory(parent, ".extract-");
        try {
            try (var zip = new ZipFile(source.toFile())) {
                for (var item : files.entrySet()) {
                    var entry = zip.getEntry(item.getKey());
                    if (entry == null || entry.getSize() < 1 || entry.getSize() > 100_000_000)
                        throw new IOException(text("rtx.invalid") + " " + item.getKey());
                    Path target = stage.resolve(item.getValue());
                    Files.createDirectories(target.getParent());
                    try (var in = zip.getInputStream(entry)) {
                        if (Files.copy(in, target) != entry.getSize()) throw new IOException(text("rtx.invalid"));
                    }
                }
            }
            if (!Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                Files.move(stage, destination);
                return;
            }
            // Refuse unexpected plugins or links. Repair missing/damaged files on a same-version update.
            try (var paths = Files.walk(destination)) {
                for (Path file : paths.toList()) {
                    Path expected = stage.resolve(destination.relativize(file));
                    if (Files.isSymbolicLink(file) || !Files.exists(expected)
                            || Files.isDirectory(file) != Files.isDirectory(expected))
                        throw new IOException(text("rtx.invalid") + " " + file);
                }
            }
            for (String name : files.values()) {
                Path target = destination.resolve(name);
                Files.createDirectories(target.getParent());
                if (!Files.exists(target) || Files.mismatch(stage.resolve(name), target) != -1)
                    Files.move(stage.resolve(name), target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            if (Files.exists(stage)) {
                try (var paths = Files.walk(stage)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            }
        }
    }

    static boolean update(JsonObject profile, List<String> args) throws IOException {
        if (args.isEmpty()) return false;
        JsonObject arguments = profile.getAsJsonObject("arguments");
        if (arguments == null || !arguments.has("jvm")) throw new IOException(text("update.invalid"));
        JsonArray old = arguments.getAsJsonArray("jvm");
        JsonArray next = new JsonArray();
        for (var value : old) {
            if (value.isJsonPrimitive() && (value.getAsString().startsWith(LIBRARY)
                    || value.getAsString().startsWith(INSTALLED)
                    || value.getAsString().startsWith(STREAMLINE))) continue;
            next.add(value);
        }
        args.forEach(next::add);
        if (old.equals(next)) return false;
        arguments.add("jvm", next);
        return true;
    }
}
