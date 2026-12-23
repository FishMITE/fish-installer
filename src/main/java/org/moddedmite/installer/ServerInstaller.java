package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.zip.*;

record ServerInstaller(Optional<Path> localServer, Path destination, String version,
                       MiteRelease release, boolean legacy, Path minecraft) {
    private static final String SERVER_URL = "https://launcher.mojang.com/v1/objects/"
            + "050f93c1f3fe9e2052398f7bd6aca10c63d64a87/server.jar";
    private static final String SERVER_SHA256 = "81841a2fedfe0ce19983156a06fa5294335284beeb95c8ca872d3c1a5fcf5774";
    static final String GAME = "MITE-HDS.jar";

    private static boolean emptyDirectory(Path dir) throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return false;
        try (var entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        }
    }

    Path install(BiConsumer<Integer, String> progress) throws IOException, InterruptedException {
        Path target = destination.toAbsolutePath().normalize();
        if (!version.matches("[0-9]+(\\.[0-9]+){2}")) throw new IOException(text("version.invalid"));
        boolean existing = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
        if (target.getParent() == null || existing && !emptyDirectory(target))
            throw new IOException(text("server.exists"));
        Path work = Files.createTempDirectory(Files.createDirectories(target.getParent()), ".fish-server-");
        try {
            Path vanillaServer;
            if (localServer.isPresent()) {
                progress.accept(2, text("server.check"));
                vanillaServer = localServer.get();
                if (!Downloads.matches(vanillaServer, SERVER_SHA256))
                    throw new IOException(text("server.wrongJar"));
            } else {
                progress.accept(2, text("server.download"));
                vanillaServer = work.resolve("server.jar");
                Downloads.fetch(SERVER_URL, vanillaServer, SERVER_SHA256);
            }
            Path stage = Files.createDirectory(work.resolve("server"));
            var repo = new Maven(stage, minecraft);
            progress.accept(6, text("server.read", version));
            String loader = Maven.FISH + version;
            repo.resolve(loader);
            var runtime = FishRuntime.read(repo.file(loader), version, FishRuntime.Side.SERVER, release);
            var coordinates = runtime.classpath(FishRuntime.Side.SERVER, null, legacy);

            progress.accept(12, text("mite.patch", release));
            Path kit = release.installer(minecraft.resolve(".fish-installer"), work);
            Path patched = work.resolve("patched.jar");
            Path client = ClientInstaller.vanilla(minecraft);
            if (Downloads.matches(client, ClientInstaller.VANILLA_SHA1)) {
                progress.accept(18, text("server.localClient"));
            } else {
                progress.accept(18, text("server.downloadClient"));
                client = work.resolve("client.jar");
                Downloads.fetch("https://launcher.mojang.com/v1/objects/" + ClientInstaller.VANILLA_SHA1
                        + "/client.jar", client, "f4513e51c766cdd1d32ca8acd0835d7e16e2851ebea3f2a3b4ce5ae696baf3ae");
            }
            release.patch(client, kit, patched);
            progress.accept(25, text("server.patch", release));
            assemble(vanillaServer, patched, stage.resolve(GAME));
            progress.accept(30, text("server.libs", runtime.javaVersion()));
            repo.resolveAll(coordinates, progress);
            progress.accept(90, text("server.scripts"));
            writeScripts(stage, runtime, coordinates);
            if (existing) {
                if (!emptyDirectory(target)) throw new IOException(text("server.changed"));
                Files.move(stage, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(stage, target);
            }
            progress.accept(100, text("server.done", runtime.javaVersion()));
            return target;
        } finally {
            try (var paths = Files.walk(work)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    // Vanilla server.jar embeds old third-party libraries. Keep game entries only.
    // MITE also references classes absent from vanilla servers (e.g. Tickable).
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

    static String launchArguments(FishRuntime runtime, List<String> coordinates, String separator) {
        var paths = new ArrayList<String>();
        paths.add("libraries/" + Maven.path(Maven.FISH + runtime.loaderVersion()));
        paths.add(GAME);
        for (String coordinate : coordinates) paths.add("libraries/" + Maven.path(coordinate));
        return "-cp \"" + String.join(separator, paths) + "\" " + runtime.mainClass().server();
    }

    static void writeScripts(Path stage, FishRuntime runtime, List<String> coordinates) throws IOException {
        String flags = " -Djava.awt.headless=true -Dlog.file.prefix=server ";
        Path sh = stage.resolve("start.sh");
        Files.writeString(sh, """
                #!/bin/sh
                set -eu
                cd "$(dirname "$0")"
                if [ -x /usr/libexec/java_home ]; then
                    JAVA_HOME=$(/usr/libexec/java_home -F -v '%d' 2>/dev/null || echo "${JAVA_HOME:-}")
                fi
                exec "${JAVA_HOME:+$JAVA_HOME/bin/}java"%s%s nogui "$@"
                """.formatted(runtime.javaVersion(), flags, launchArguments(runtime, coordinates, ":")));
        if (stage.getFileSystem().supportedFileAttributeViews().contains("posix"))
            Files.setPosixFilePermissions(sh, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.writeString(stage.resolve("start.bat"), """
                @echo off
                setlocal
                cd /d "%~dp0" || exit /b 1
                set "JAVA_EXE=java"
                if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\\bin\\java.exe"
                "%JAVA_EXE%"
                """.stripTrailing().replace("\n", "\r\n") + flags + launchArguments(runtime, coordinates, ";") + " nogui %*\r\n");
    }
}
