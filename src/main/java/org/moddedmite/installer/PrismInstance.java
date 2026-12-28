package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

record PrismInstance(Path dir, String original, JsonObject manifest) {
    static final String PACK = "mmc-pack.json";
    static final String PATCH = "net.minecraft.json";
    static final String GAME = "libraries/fish-mite-1.6.4.jar";
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static boolean matches(Path path) {
        return path != null && Files.isRegularFile(path.resolve(PACK), LinkOption.NOFOLLOW_LINKS);
    }

    static Path shared(Path dir) {
        return dir.resolve("../..").normalize();
    }

    static PrismInstance inspect(Path dir) throws IOException {
        String source = Files.readString(dir.resolve(PACK));
        try {
            var pack = JsonParser.parseString(source).getAsJsonObject();
            JsonObject minecraft = null;
            if (pack.get("formatVersion").getAsInt() != 1) throw new IOException(text("prism.invalid"));
            for (var item : pack.getAsJsonArray("components")) {
                var component = item.getAsJsonObject();
                String uid = component.get("uid").getAsString();
                if ("org.lwjgl".equals(uid)) continue;
                if (minecraft != null || !"net.minecraft".equals(uid)
                        || !"1.6.4".equals(component.get("version").getAsString()))
                    throw new IOException(text("prism.invalid"));
                minecraft = component;
            }
            if (minecraft == null) throw new IOException(text("prism.invalid"));
            // Remove cached LWJGL 2 requirements. The custom Minecraft component supplies LWJGL 3.
            pack.add("components", JSON.toJsonTree(List.of(Map.of(
                    "uid", "net.minecraft", "version", "1.6.4", "important", true))));
            return new PrismInstance(dir, source, pack);
        } catch (RuntimeException ex) {
            throw new IOException(text("prism.invalid"), ex);
        }
    }

    Path gameDir() {
        return dir.resolve(Files.isDirectory(dir.resolve(".minecraft")) ? ".minecraft" : "minecraft");
    }

    void checkFresh() throws IOException {
        for (String folder : List.of("libraries", "patches")) {
            if (Files.isSymbolicLink(dir.resolve(folder))) throw new IOException(text("prism.invalid"));
        }
        if (Files.exists(dir.resolve(GAME), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(dir.resolve("patches").resolve(PATCH), LinkOption.NOFOLLOW_LINKS))
            throw new IOException(text("prism.exists"));
    }

    static String profile(String standard, MiteRelease release) {
        var profile = JsonParser.parseString(standard).getAsJsonObject();
        profile.remove("id");
        profile.addProperty("formatVersion", 1);
        profile.addProperty("uid", "net.minecraft");
        profile.addProperty("version", "1.6.4");
        profile.addProperty("name", "Minecraft + MITE " + release + " + FishLoader");
        profile.addProperty("order", -2);
        profile.add("mainJar", JSON.toJsonTree(Map.of("name", "org.moddedmite:fish-mite:1.6.4", "MMC-hint", "local")));
        var java = profile.remove("javaVersion").getAsJsonObject();
        profile.add("compatibleJavaMajors", JSON.toJsonTree(List.of(java.get("majorVersion"))));
        var args = profile.remove("arguments").getAsJsonObject();
        var jvm = args.getAsJsonArray("jvm");
        jvm.asList().removeIf(v -> Set.of("-cp", "${classpath}").contains(v.getAsString()));
        profile.add("+jvmArgs", jvm);
        var game = new StringJoiner(" ");
        for (var value : args.getAsJsonArray("game"))
            game.add(value.getAsString().replace("${assets_root}/../", "${game_directory}/"));
        profile.addProperty("minecraftArguments", game.toString());
        return JSON.toJson(profile);
    }

    void install(Path client, String profile) throws IOException {
        checkFresh();
        Path patch = Files.createDirectories(dir.resolve("patches")).resolve(PATCH);
        Files.createDirectories(dir.resolve("libraries"));
        Files.createDirectories(gameDir().resolve("mods"));
        Path game = dir.resolve(GAME);
        Files.move(client, game);
        try {
            Files.writeString(patch, profile, StandardOpenOption.CREATE_NEW);
            try {
                LoaderUpdate.commit(dir, Map.of(PACK, original), Map.of(PACK, JSON.toJson(manifest)), "vanilla");
            } catch (IOException e) {
                Files.deleteIfExists(patch);
                throw e;
            }
        } catch (IOException e) {
            Files.deleteIfExists(game);
            throw e;
        }
    }
}
