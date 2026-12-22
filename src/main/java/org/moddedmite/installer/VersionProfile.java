package org.moddedmite.installer;

import com.google.gson.GsonBuilder;
import java.time.Instant;
import java.util.*;

final class VersionProfile {
    private VersionProfile() {}

    static String create(String id, FishRuntime runtime, List<Maven.Library> libraries, String platform) {
        List<String> jvm = new ArrayList<>(List.of(
                "--enable-native-access=ALL-UNNAMED",
                "-Dlog4j.configurationFile=log4j2.xml",
                "-Dlog.file.prefix=client-lwjgl3",
                "-Dfish.lwjgl3.hidpi=true"));
        if (platform.startsWith("macos")) {
            jvm.add("-XstartOnFirstThread");
            jvm.add("-Djava.awt.headless=true");
        }
        jvm.add("-cp");
        jvm.add("${classpath}");
        var game = List.of("--username", "${auth_player_name}", "--session", "${auth_session}",
                "--version", "1.6.4", "--gameDir", "${game_directory}", "--assetsDir", "${game_assets}");
        var json = new LinkedHashMap<String, Object>();
        json.put("id", id);
        json.put("type", "release");
        json.put("time", Instant.now().toString());
        json.put("releaseTime", "2013-09-19T15:52:37Z");
        json.put("mainClass", runtime.mainClass().client());
        var java = new LinkedHashMap<String, Object>();
        java.put("majorVersion", runtime.javaVersion());
        if (runtime.javaVersion() == 25) java.put("component", "java-runtime-epsilon");
        json.put("javaVersion", java);
        json.put("arguments", Map.of("game", game, "jvm", jvm));
        json.put("assets", "legacy");
        json.put("assetIndex", Resources.index());
        json.put("libraries", libraries);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json);
    }
}
