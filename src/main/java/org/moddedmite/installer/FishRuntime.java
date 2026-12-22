package org.moddedmite.installer;

import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;

record FishRuntime(int schemaVersion, String loaderVersion, int javaVersion, Game game, Entry mainClass,
                   List<String> libraries, List<String> bundledLibraries, List<String> legacyLibraries,
                   Lwjgl lwjgl3) {
    record Game(String minecraft, int release) {}
    record Entry(String client, String server) {}
    record Lwjgl(String compatibility, List<String> libraries, Map<String, List<String>> natives) {}

    enum Side { CLIENT, SERVER }

    static FishRuntime read(Path file, String version, Side side) throws IOException {
        try (var jar = new JarFile(file.toFile())) {
            var metadata = jar.getJarEntry("META-INF/fishloader/runtime.json");
            if (metadata == null) throw new IOException("此 FishLoader 缺少 runtime.json");
            try (var reader = new InputStreamReader(jar.getInputStream(metadata), StandardCharsets.UTF_8)) {
                var data = new Gson().fromJson(reader, FishRuntime.class);
                String main = side == Side.SERVER ? data.mainClass.server : data.mainClass.client;
                if (data.schemaVersion != 1 || !version.equals(data.loaderVersion)
                        || !data.game.equals(new Game("1.6.4", 196)) || data.javaVersion < 1
                        || (side == Side.CLIENT && (data.lwjgl3 == null
                            || !(Maven.FISH + version + ":lwjgl3").equals(data.lwjgl3.compatibility)))
                        || main == null || !main.matches("[a-zA-Z_][a-zA-Z0-9_.]*")
                        || jar.getJarEntry(main.replace('.', '/') + ".class") == null)
                    throw new IOException("FishLoader " + version + " 的清单与所选的 1.6.4 / R196 安装类型不兼容");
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
        else throw new IllegalArgumentException("不支持的系统 " + system);
        return family + switch (arch.toLowerCase(Locale.ROOT)) {
            case "aarch64", "arm64" -> "-arm64";
            case "amd64", "x86_64" -> "";
            default -> throw new IllegalArgumentException("不支持的 Java 架构 " + arch);
        };
    }

    // Schema 1 is a complete, non-transitive list. Never merge vanilla libraries or POMs.
    List<String> classpath(Side side, String platform, boolean legacy) throws IOException {
        var result = new ArrayList<>(libraries);
        if (legacy) result.addAll(legacyLibraries);
        if (side == Side.CLIENT) {
            var natives = lwjgl3.natives.get(platform);
            if (natives == null || natives.isEmpty()) throw new IOException("此版本未提供 " + platform + " 原生库");
            result.add(lwjgl3.compatibility);
            result.addAll(lwjgl3.libraries);
            result.addAll(natives);
        }
        Set<String> modules = new HashSet<>();
        for (String coordinate : bundledLibraries) modules.add(module(coordinate));
        for (String coordinate : result) {
            if (coordinate.startsWith("org.lwjgl.lwjgl:") || coordinate.startsWith("net.java.jinput:")
                    || (side == Side.SERVER && coordinate.startsWith("org.lwjgl:"))
                    || !modules.add(module(coordinate)))
                throw new IOException("运行库冲突 " + coordinate);
        }
        return result;
    }

    private static String module(String coordinate) {
        Maven.path(coordinate);
        String[] parts = coordinate.split(":");
        return parts[0] + ":" + parts[1] + (parts.length == 4 ? ":" + parts[3] : "");
    }
}
