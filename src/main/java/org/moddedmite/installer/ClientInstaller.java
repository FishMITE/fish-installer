package org.moddedmite.installer;

import dev.mite.patcher.MitePatcher;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;

record ClientInstaller(Path root, String version, String id, boolean legacy, boolean installResourcePack) {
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
        return Files.isDirectory(path.resolve(".minecraft/versions")) ? path.resolve(".minecraft") : path;
    }

    static Path vanilla(Path root) {
        return root.resolve("versions/1.6.4/1.6.4.jar");
    }

    static String defaultId(String version) {
        return "1.6.4-MITE-R196-FishLoader-" + version;
    }

    Path install(BiConsumer<Integer, String> progress) throws IOException, InterruptedException {
        Path destination = InstallPaths.namedDirectory(root.resolve("versions"), id, "版本名称");
        if (!version.matches("[0-9]+(\\.[0-9]+){2}")) throw new IOException("无效的 FishLoader 版本");
        String platform = FishRuntime.platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("版本已存在，请更换版本名称以保留原有文件");

        progress.accept(2, "校验 Minecraft 1.6.4");
        if (!Downloads.matches(vanilla(root), VANILLA_SHA1))
            throw new IOException("找不到完整的原版 1.6.4，请先使用启动器安装或修复该版本");
        Path cache = Files.createDirectories(root.resolve(".fish-installer"));
        var repo = new Maven(root);
        progress.accept(6, "读取 FishLoader " + version + " 运行库清单");
        String loader = Maven.FISH + version;
        var libraries = new ArrayList<Maven.Library>();
        libraries.add(repo.resolve(loader));
        var runtime = FishRuntime.read(repo.file(loader), version, FishRuntime.Side.CLIENT);
        var coordinates = runtime.classpath(FishRuntime.Side.CLIENT, platform, legacy);
        progress.accept(12, "准备 MITE R196 补丁");
        Path kit = Resources.installer(cache);
        Path stage = Files.createTempDirectory(cache, "install-");
        try {
            progress.accept(23, "合成并校验 MITE 客户端");
            Path client = stage.resolve(id + ".jar");
            MitePatcher.patch(vanilla(root), kit, client);
            MitePatcher.verify(client);
            Files.createDirectory(stage.resolve("mods"));

            progress.accept(30, "准备 " + platform + " 运行库 · Java " + runtime.javaVersion() + "+");
            libraries.addAll(repo.resolveAll(coordinates, progress));
            progress.accept(82, "准备原版音效和音乐");
            int tracks = Resources.audio(root.resolve("assets"));
            progress.accept(95, "已校验 " + tracks + " 项音频，正在生成启动配置");
            Files.writeString(stage.resolve(id + ".json"), VersionProfile.create(id, runtime, libraries, platform));
            if (installResourcePack) {
                progress.accept(98, "检查共享目录并安装 MITE 资源包");
                Resources.installPack(root, kit);
            }
            Files.move(stage, destination);
            progress.accept(100, "安装完成，请在启动器中选择 Java " + runtime.javaVersion() + "+");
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
