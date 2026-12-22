package org.moddedmite.installer;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.zip.ZipFile;

final class Resources {
    private static final String INDEX_HASH = "770572e819335b6c0a053f8378ad88eda189fc14";
    static final String PACK = "MITE Resource Pack 1.6.4.zip";
    private static final String KIT = "org/moddedmite/mite-installer/1.6.4-R196/mite-installer-1.6.4-R196.zip";
    private static final String KIT_HASH = "fb7ad265d05749e0cd1e54938f6c36ecbe9ea1d4d90d4a04c519615e1e0218c3";

    private Resources() {}

    static Path serverKit(Path minecraft, Path work) throws IOException {
        Path cached = minecraft.resolve(".fish-installer/mite-installer-1.6.4-R196.zip");
        return Downloads.matches(cached, KIT_HASH) ? cached : installer(work);
    }

    static Path installer(Path cache) throws IOException {
        Path kit = cache.resolve("mite-installer-1.6.4-R196.zip");
        Downloads.fetch(Maven.RELEASES + KIT, kit, KIT_HASH);
        return kit;
    }

    static void installPack(Path root, Path installer) throws IOException {
        Path dir = Files.createDirectories(root.resolve("resourcepacks"));
        Path target = dir.resolve(PACK);
        if (Files.exists(target) || Files.exists(dir.resolve("MITE Resource Pack 1.6.4"))) return;
        try (var zip = new ZipFile(installer.toFile())) {
            var entry = zip.getEntry("MITE 1.6.4 Installation Files/1.6.4-MITE/" + PACK);
            if (entry == null) throw new IOException("R196 安装包缺少资源包");
            Path temp = Files.createTempFile(dir, ".fish-", ".part");
            try {
                try (var in = zip.getInputStream(entry)) {
                    Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(temp, target);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    static Map<String, Object> index() {
        return Map.of("id", "legacy", "sha1", INDEX_HASH, "size", 109634, "totalSize", 153475165,
                "url", "https://launchermeta.mojang.com/v1/packages/" + INDEX_HASH + "/legacy.json");
    }

    static int audio(Path assets) throws IOException, InterruptedException {
        Path index = assets.resolve("indexes/legacy.json");
        Downloads.fetch((String) index().get("url"), index, INDEX_HASH);
        var objects = JsonParser.parseString(Files.readString(index)).getAsJsonObject().getAsJsonObject("objects");
        Map<String, List<String>> tracks = new LinkedHashMap<>();
        objects.entrySet().forEach(entry -> {
            String path = entry.getKey();
            if (path.startsWith("sound/") || path.startsWith("music/") || path.startsWith("records/")) {
                String hash = entry.getValue().getAsJsonObject().get("hash").getAsString();
                tracks.computeIfAbsent(hash, key -> new ArrayList<>()).add(path);
            }
        });
        List<Callable<Integer>> jobs = new ArrayList<>();
        tracks.forEach((hash, names) -> jobs.add(() -> {
            String key = hash.substring(0, 2) + "/" + hash;
            Path object = assets.resolve("objects").resolve(key);
            Downloads.fetch("https://resources.download.minecraft.net/" + key, object, hash);
            for (String name : names) {
                Path target = assets.resolve("virtual/legacy").resolve(name);
                if (!Downloads.matches(target, hash)) {
                    Files.createDirectories(target.getParent());
                    Files.copy(object, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return names.size();
        }));
        return Downloads.parallel(jobs).stream().mapToInt(Integer::intValue).sum();
    }
}
