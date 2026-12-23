package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import javax.xml.parsers.DocumentBuilderFactory;

final class Maven {
    static final String RELEASES = "https://maven.limingzxc.top/repository/maven-releases/";
    static final String FISH = "org.moddedmite:fishloader:";
    private static final String CENTRAL = "https://repo.maven.apache.org/maven2/";
    private static final String MOJANG = "https://libraries.minecraft.net/";
    private final Properties checksums = new Properties();
    private final Path libraries;

    private final Path localLibraries;

    Maven(Path minecraft) throws IOException {
        this(minecraft, minecraft);
    }

    Maven(Path minecraft, Path cache) throws IOException {
        localLibraries = cache.resolve("libraries");
        libraries = minecraft.resolve("libraries");
        try (var in = Maven.class.getResourceAsStream("/checksums.properties")) {
            checksums.load(in);
        }
    }

    static List<String> versions() throws Exception {
        return parseVersions(Downloads.metadata(RELEASES + "org/moddedmite/fishloader/maven-metadata.xml"));
    }

    static final Comparator<String> VERSION_ORDER = Comparator.comparing(
            (String s) -> Arrays.stream(s.split("\\.")).mapToInt(Integer::parseInt).toArray(), Arrays::compare);

    static List<String> parseVersions(byte[] xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        var nodes = doc.getElementsByTagName("version");
        List<String> versions = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            String v = nodes.item(i).getTextContent().trim();
            if (v.matches("[0-9]+(\\.[0-9]+){2}")) versions.add(v);
        }
        versions.sort(VERSION_ORDER.reversed());
        if (versions.isEmpty()) throw new IOException(text("maven.empty"));
        return versions;
    }

    static String path(String coordinate) {
        String[] parts = coordinate.split(":", -1);
        if (parts.length < 3 || parts.length > 4 || Arrays.stream(parts).anyMatch(
                p -> !p.matches("[A-Za-z0-9_][A-Za-z0-9_.+-]*") || p.contains("..") || p.endsWith(".")))
            throw new IllegalArgumentException(text("maven.invalid", coordinate));
        return parts[0].replace('.', '/') + "/" + parts[1] + "/" + parts[2] + "/"
                + parts[1] + "-" + parts[2] + (parts.length == 4 ? "-" + parts[3] : "") + ".jar";
    }

    private static String repository(String coordinate) {
        String group = coordinate.split(":")[0];
        return switch (group) {
            case "org.moddedmite" -> RELEASES;
            case "argo", "com.paulscode", "com.mojang", "oshi-project" -> MOJANG;
            case "net.fabricmc" -> "https://maven.fabricmc.net/";
            default -> CENTRAL;
        };
    }

    record Artifact(String path, String url, String sha1, long size) {}
    record Library(String name, Map<String, Artifact> downloads) {}

    Path file(String coordinate) {
        return libraries.resolve(path(coordinate));
    }

    List<Library> resolveAll(List<String> coordinates, BiConsumer<Integer, String> progress)
            throws IOException, InterruptedException {
        var completed = new AtomicInteger();
        List<Callable<Library>> tasks = new ArrayList<>();
        for (String coordinate : coordinates) tasks.add(() -> {
            var library = resolve(coordinate);
            synchronized (completed) {
                int n = completed.incrementAndGet();
                progress.accept(30 + n * 50 / coordinates.size(), n + "/" + coordinates.size() + "  " + coordinate);
            }
            return library;
        });
        return Downloads.parallel(tasks);
    }

    Library resolve(String coordinate) throws IOException {
        String path = path(coordinate);
        String url = repository(coordinate) + path;
        Path file = libraries.resolve(path);
        String expected = checksums.getProperty(path);
        if (expected == null) {
            expected = new String(Downloads.metadata(url + ".sha1"), StandardCharsets.US_ASCII).trim().split("\\s+")[0];
            if (!expected.matches("[a-fA-F0-9]{40}")) throw new IOException(text("maven.sha1", url));
        }
        Path local = localLibraries.resolve(path);
        if (!file.equals(local) && Downloads.matches(local, expected)) {
            Files.createDirectories(file.getParent());
            Files.copy(local, file);
        }
        Downloads.fetch(url, file, expected);
        var artifact = new Artifact(path, url, Downloads.hash(file, "SHA-1"), Files.size(file));
        return new Library(coordinate, Map.of("artifact", artifact));
    }
}
