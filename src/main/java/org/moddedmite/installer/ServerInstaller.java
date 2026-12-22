package org.moddedmite.installer;

import dev.mite.patcher.MitePatcher;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.zip.*;

record ServerInstaller(Optional<Path> localServer, Path destination, String version, boolean legacy, Path minecraft) {
    private static final String SERVER_URL = "https://launcher.mojang.com/v1/objects/"
            + "050f93c1f3fe9e2052398f7bd6aca10c63d64a87/server.jar";
    private static final String SERVER_SHA256 = "81841a2fedfe0ce19983156a06fa5294335284beeb95c8ca872d3c1a5fcf5774";
    private static final String GAME = "MITE-HDS.jar";

    private static boolean emptyDirectory(Path dir) throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return false;
        try (var entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        }
    }

    Path install(BiConsumer<Integer, String> progress) throws IOException, InterruptedException {
        Path target = destination.toAbsolutePath().normalize();
        if (!version.matches("[0-9]+(\\.[0-9]+){2}")) throw new IOException("无效的 FishLoader 版本");
        boolean existing = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
        if (target.getParent() == null || existing && !emptyDirectory(target))
            throw new IOException("目标文件夹已存在且非空，请更换服务端名称或选择其他空目录");
        Path work = Files.createTempDirectory(Files.createDirectories(target.getParent()), ".fish-server-");
        try {
            Path vanillaServer;
            if (localServer.isPresent()) {
                progress.accept(2, "校验本地原版 1.6.4 server.jar");
                vanillaServer = localServer.get();
                if (!Downloads.matches(vanillaServer, SERVER_SHA256))
                    throw new IOException("本地文件不是原版 1.6.4 server.jar，清空路径可从 Mojang 下载");
            } else {
                progress.accept(2, "从 Mojang 下载并校验原版 1.6.4 server.jar");
                vanillaServer = work.resolve("server.jar");
                Downloads.fetch(SERVER_URL, vanillaServer, SERVER_SHA256);
            }
            Path stage = Files.createDirectory(work.resolve("server"));
            var repo = new Maven(stage, minecraft);
            progress.accept(6, "读取 FishLoader " + version + " 服务端清单");
            String loader = Maven.FISH + version;
            repo.resolve(loader);
            var runtime = FishRuntime.read(repo.file(loader), version, FishRuntime.Side.SERVER);
            var coordinates = runtime.classpath(FishRuntime.Side.SERVER, null, legacy);

            progress.accept(12, "准备 MITE R196 补丁");
            Path kit = Resources.serverKit(minecraft, work);
            Path patched = work.resolve("patched.jar");
            Path client = ClientInstaller.vanilla(minecraft);
            if (Downloads.matches(client, ClientInstaller.VANILLA_SHA1)) {
                progress.accept(18, "使用本地 1.6.4 补齐 MITE 所需的类");
                MitePatcher.patch(client, kit, patched);
            } else {
                progress.accept(18, "从 Mojang 下载原版 1.6.4，补齐 MITE 所需的类");
                MitePatcher.downloadAndPatch(kit, patched);
            }
            progress.accept(25, "合成 MITE R196 服务端");
            assemble(vanillaServer, patched, stage.resolve(GAME));
            progress.accept(30, "准备服务端运行库 · Java " + runtime.javaVersion() + "+");
            repo.resolveAll(coordinates, progress);
            progress.accept(90, "生成启动脚本");
            writeScripts(stage, runtime, coordinates);
            if (existing) {
                if (!emptyDirectory(target)) throw new IOException("目标目录已发生变化，安装已中止");
                Files.move(stage, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(stage, target);
            }
            progress.accept(100, "服务端安装完成，启动需要 Java " + runtime.javaVersion() + "+");
            return target;
        } finally {
            try (var paths = Files.walk(work)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    // Vanilla server.jar embeds old third-party libraries. Keep game entries only.
    // R196 also references classes absent from vanilla servers (e.g. Tickable).
    private static void assemble(Path server, Path patched, Path output) throws IOException {
        try (var vanilla = new ZipFile(server.toFile());
             var mite = new ZipFile(patched.toFile());
             var out = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(output)))) {
            Set<String> names = new TreeSet<>();
            vanilla.stream().map(ZipEntry::getName).filter(name ->
                    (name.endsWith(".class") && !name.contains("/")) || name.startsWith("net/minecraft/")
                    || name.equals("achievement/map.txt") || name.equals("assets/minecraft/lang/en_US.lang")
                    || name.equals("font.txt")).filter(name -> !name.endsWith("/")).forEach(names::add);
            mite.stream().map(ZipEntry::getName).filter(name -> name.endsWith(".class")).forEach(names::add);
            for (String name : names) {
                ZipEntry original = vanilla.getEntry(name);
                ZipEntry replacement = mite.getEntry(name);
                boolean usePatch = replacement != null && (original == null || original.getCrc() != replacement.getCrc());
                ZipEntry entry = usePatch ? replacement : original;
                out.putNextEntry(new ZipEntry(name));
                try (var in = (usePatch ? mite : vanilla).getInputStream(entry)) {
                    in.transferTo(out);
                }
                out.closeEntry();
            }
        }
    }

    static void writeScripts(Path stage, FishRuntime runtime, List<String> coordinates) throws IOException {
        var paths = new ArrayList<String>();
        paths.add("libraries/" + Maven.path(Maven.FISH + runtime.loaderVersion()));
        paths.add(GAME);
        for (String coordinate : coordinates) paths.add("libraries/" + Maven.path(coordinate));
        String flags = " -Djava.awt.headless=true -Dlog.file.prefix=server -cp \"";
        String main = "\" " + runtime.mainClass().server() + " nogui";
        Path sh = stage.resolve("start.sh");
        Files.writeString(sh, """
                #!/bin/sh
                set -eu
                cd "$(dirname "$0")"
                if [ -x /usr/libexec/java_home ]; then
                    JAVA_HOME=$(/usr/libexec/java_home -F -v '%d' 2>/dev/null || echo "${JAVA_HOME:-}")
                fi
                exec "${JAVA_HOME:+$JAVA_HOME/bin/}java"%s%s%s "$@"
                """.formatted(runtime.javaVersion(), flags, String.join(":", paths), main));
        if (stage.getFileSystem().supportedFileAttributeViews().contains("posix"))
            Files.setPosixFilePermissions(sh, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.writeString(stage.resolve("start.bat"), """
                @echo off
                setlocal
                cd /d "%~dp0" || exit /b 1
                set "JAVA_EXE=java"
                if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\\bin\\java.exe"
                "%JAVA_EXE%"
                """.stripTrailing().replace("\n", "\r\n") + flags + String.join(";", paths) + main + " %*\r\n");
    }
}
