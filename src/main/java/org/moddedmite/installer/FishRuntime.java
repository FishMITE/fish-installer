package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;

record FishRuntime(int schemaVersion, String loaderVersion, int javaVersion, Game game, List<Game> compatibleGames,
                   Entry mainClass, List<String> libraries, List<String> bundledLibraries,
                   List<String> legacyLibraries, Lwjgl lwjgl3, Vulkan vulkan, RtxWindows rtxWindows) {
    record RtxWindows(String sha256, String streamline) {}
    record Game(String minecraft, int release) {}
    record Entry(String client, String server) {}
    record Lwjgl(String compatibility, List<String> libraries, Map<String, List<String>> natives) {}
    record Vulkan(List<String> libraries, Map<String, List<String>> natives) {}

    enum Side { CLIENT, SERVER }

    static FishRuntime read(Path file, String version, Side side, MiteRelease release) throws IOException {
        try (var jar = new JarFile(file.toFile())) {
            var metadata = jar.getJarEntry("META-INF/fishloader/runtime.json");
            if (metadata == null) throw new IOException(text("runtime.missing"));
            try (var reader = new InputStreamReader(jar.getInputStream(metadata), StandardCharsets.UTF_8)) {
                var data = new Gson().fromJson(reader, FishRuntime.class);
                var requested = new Game("1.6.4", release.number);
                boolean supported = requested.equals(data.game)
                        || data.compatibleGames != null && data.compatibleGames.contains(requested);
                String main = side == Side.SERVER ? data.mainClass.server : data.mainClass.client;
                if (data.schemaVersion != 1 || !version.equals(data.loaderVersion)
                        || !supported || data.javaVersion < 1
                        || (side == Side.CLIENT && (data.lwjgl3 == null
                            || !(Maven.FISH + version + ":lwjgl3").equals(data.lwjgl3.compatibility)))
                        || main == null || !main.matches("[a-zA-Z_][a-zA-Z0-9_.]*")
                        || jar.getJarEntry(main.replace('.', '/') + ".class") == null)
                    throw new IOException(text("runtime.incompatible", version, release));
                return data;
            }
        }
    }

    static String platform(String system, String arch) {
        String os = system.toLowerCase(Locale.ROOT);
        String family;
        if (os.startsWith("mac")) family = "macos";
        else if (os.startsWith("windows")) family = "windows";
        else if (os.startsWith("linux")) family = "linux";
        else throw new IllegalArgumentException(text("runtime.system", system));
        return family + switch (arch.toLowerCase(Locale.ROOT)) {
            case "aarch64", "arm64" -> "-arm64";
            case "amd64", "x86_64" -> "";
            default -> throw new IllegalArgumentException(text("runtime.arch", arch));
        };
    }

    // Schema 1 is a complete, non-transitive list. Never merge vanilla libraries or POMs.
    List<String> classpath(Side side, String platform, boolean legacy) throws IOException {
        var result = new ArrayList<>(libraries);
        if (legacy) result.addAll(legacyLibraries);
        if (side == Side.CLIENT) {
            var natives = lwjgl3.natives.get(platform);
            if (natives == null || natives.isEmpty()) throw new IOException(text("runtime.natives", platform));
            result.add(lwjgl3.compatibility);
            result.addAll(lwjgl3.libraries);
            result.addAll(natives);
            // Older manifests and platforms without Vulkan support keep the OpenGL classpath.
            if (vulkan != null) {
                if (vulkan.natives == null || vulkan.libraries == null || vulkan.libraries.isEmpty())
                    throw new IOException(text("runtime.vulkan"));
                var vkNatives = vulkan.natives.get(platform);
                if (vkNatives != null && !vkNatives.isEmpty()) {
                    result.addAll(vulkan.libraries);
                    result.addAll(vkNatives);
                }
            }
        }
        Set<String> modules = new HashSet<>();
        for (String coordinate : bundledLibraries) modules.add(module(coordinate));
        for (String coordinate : result) {
            if (coordinate.startsWith("org.lwjgl.lwjgl:") || coordinate.startsWith("net.java.jinput:")
                    || (side == Side.SERVER && coordinate.startsWith("org.lwjgl:"))
                    || !modules.add(module(coordinate)))
                throw new IOException(text("runtime.conflict", coordinate));
        }
        return result;
    }

    static String module(String coordinate) {
        Maven.path(coordinate);
        String[] parts = coordinate.split(":");
        return parts[0] + ":" + parts[1] + (parts.length == 4 ? ":" + parts[3] : "");
    }
}
