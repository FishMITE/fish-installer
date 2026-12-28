package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;

record ClientInstaller(Path root, String version, MiteRelease release, String id,
                       boolean legacy, boolean installResourcePack) {
    static final String VANILLA_SHA1 = "1703704407101cf72bd88e68579e3696ce733ecd";

    static Path defaultRoot() {
        Path home = Path.of(System.getProperty("user.home"));
        Path portable = home.resolve("Documents/1.6.4/.minecraft");
        if (Files.isRegularFile(ClientInstaller.vanilla(portable))) return portable;
        if (System.getProperty("os.name").startsWith("Mac")) return home.resolve("Library/Application Support/minecraft");
        return Path.of(System.getenv().getOrDefault("APPDATA", home.toString()), ".minecraft");
    }

    static Path minecraft(Path selected) {
        Path path = selected.toAbsolutePath().normalize();
        if (PrismInstance.matches(path)) return path;
        if ((path.endsWith("minecraft") || path.endsWith(".minecraft")) && PrismInstance.matches(path.getParent()))
            return path.getParent();
        return Files.isDirectory(path.resolve(".minecraft/versions")) ? path.resolve(".minecraft") : path;
    }

    static Path vanilla(Path root) {
        if (PrismInstance.matches(root))
            return PrismInstance.shared(root).resolve("libraries/com/mojang/minecraft/1.6.4/minecraft-1.6.4-client.jar");
        return root.resolve("versions/1.6.4/1.6.4.jar");
    }

    Path install(BiConsumer<Integer, String> progress) throws IOException, InterruptedException {
        var prism = PrismInstance.matches(root) ? PrismInstance.inspect(root) : null;
        if (prism != null) prism.checkFresh();
        Path shared = prism == null ? root : PrismInstance.shared(root);
        Path destination = prism != null ? root : InstallPaths.namedDirectory(root.resolve("versions"), id, text("version.name"));
        if (!version.matches("[0-9]+(\\.[0-9]+){2}")) throw new IOException(text("version.invalid"));
        String platform = FishRuntime.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        if (prism == null && Files.exists(destination, LinkOption.NOFOLLOW_LINKS))
            throw new IOException(text("version.exists"));

        progress.accept(2, text("client.check"));
        if (!Downloads.matches(vanilla(root), VANILLA_SHA1))
            throw new IOException(text("client.missing"));
        Path cache = Files.createDirectories(root.resolve(".fish-installer"));
        var repo = new Maven(shared);
        progress.accept(6, text("client.read", version));
        String loader = Maven.FISH + version;
        var libraries = new ArrayList<Maven.Library>();
        libraries.add(repo.resolve(loader));
        var runtime = FishRuntime.read(repo.file(loader), version, FishRuntime.Side.CLIENT, release);
        var coordinates = runtime.classpath(FishRuntime.Side.CLIENT, platform, legacy);
        progress.accept(12, text("mite.patch", release));
        Path kit = release.installer(cache, cache);
        Path stage = Files.createTempDirectory(cache, "install-");
        try {
            progress.accept(23, text("client.patch"));
            Path client = stage.resolve(prism == null ? id + ".jar" : "client.jar");
            release.patch(vanilla(root), kit, client);


            progress.accept(30, text("client.libs", platform, runtime.javaVersion()));
            libraries.addAll(repo.resolveAll(coordinates, progress));
            progress.accept(82, text("client.audio"));
            int tracks = Resources.audio(shared.resolve("assets"));
            progress.accept(95, text("client.profile", tracks));
            String profile = VersionProfile.create(id, runtime, libraries, platform, release, installResourcePack);
            if (installResourcePack) {
                progress.accept(98, text("client.pack", release));
                Resources.installPack(prism == null ? root : prism.gameDir(), kit, release);
            }
            if (prism != null) {
                prism.install(client, PrismInstance.profile(profile, release));
            } else {
                Files.createDirectory(stage.resolve("mods"));
                Files.writeString(stage.resolve(id + ".json"), profile);
                Files.move(stage, destination);
            }
            progress.accept(100, text("client.done", runtime.javaVersion()));
            return destination;
        } finally {
            if (Files.exists(stage)) {
                try (var files = Files.walk(stage)) {
                    for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            }
        }
    }
}
