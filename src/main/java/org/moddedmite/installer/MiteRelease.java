package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import dev.mite.patcher.MitePatcher;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.*;

enum MiteRelease {
    R196(196, "1.6.4-R196", "fb7ad265d05749e0cd1e54938f6c36ecbe9ea1d4d90d4a04c519615e1e0218c3", "resourcepacks"),
    R195(195, "195", "eb892011d4df6cbf7ee0d069170630f05cc798caa5b2355a381864c1cfb0d083", "resourcepacks-R195");

    static final String KIT_ROOT = "MITE 1.6.4 Installation Files/1.6.4-MITE/";
    private static final String CLASSES = KIT_ROOT + "class/";
    private static final String R195_DIGEST = "fd7c7271f6f3d5ae8ac20c62f6e77b57f41f675ad775d05b0e695e3baa7b064c";
    final int number;
    final String packDirectory;
    private final String coordinate;
    private final String kitHash;

    MiteRelease(int number, String coordinate, String kitHash, String packDirectory) {
        this.number = number;
        this.coordinate = coordinate;
        this.kitHash = kitHash;
        this.packDirectory = packDirectory;
    }

    static MiteRelease parse(String value) {
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "195", "R195" -> R195;
            case "196", "R196" -> R196;
            default -> throw new IllegalArgumentException(text("mite.invalid"));
        };
    }

    // Both installer outputs contain the original Minecraft class from the MITE kit.
    // Identify it without executing game code or relying on the profile name.
    static MiteRelease detect(Path game) throws IOException {
        try (var jar = new ZipFile(game.toFile())) {
            var entry = jar.getEntry("atv.class");
            if (entry != null && entry.getSize() > 0 && entry.getSize() < 1_000_000) {
                var hash = HexFormat.of().formatHex(sha256().digest(read(jar, entry)));
                return switch (hash) {
                    case "60071fcaae7e6f8008b0b0698dbd831afeb5ed645957cebdb155c0ef1a418613" -> R195;
                    case "fadc513d78588002b5c8775e53e941db4a160b7afb96ca5816e99b3d501c37d6" -> R196;
                    default -> throw new IOException(text("update.game"));
                };
            }
        }
        throw new IOException(text("update.game"));
    }

    String defaultId(String version) {
        return "1.6.4-MITE-" + name() + "-FishLoader-" + version;
    }

    Path installer(Path cache, Path work) throws IOException {
        String file = "mite-installer-" + coordinate + ".zip";
        Path cached = cache.resolve(file);
        if (Downloads.matches(cached, kitHash)) return cached;
        Path target = work.resolve(file);
        Downloads.fetch(Maven.RELEASES + "org/moddedmite/mite-installer/" + coordinate + "/" + file, target, kitHash);
        return target;
    }

    void patch(Path vanilla, Path kit, Path output) throws IOException {
        if (this == R196) {
            MitePatcher.patch(vanilla, kit, output);
            MitePatcher.verify(output);
            return;
        }
        // mite-patcher 1.1.0 pins the R196 inputs and output. Apply the R195 kit's
        // class overlay separately and check its complete contents before writing.
        var files = new TreeMap<String, byte[]>();
        try (var game = new ZipFile(vanilla.toFile()); var patch = new ZipFile(kit.toFile())) {
            for (var entry : Collections.list(game.entries())) {
                if (!entry.isDirectory() && !entry.getName().startsWith("META-INF/"))
                    files.put(entry.getName(), read(game, entry));
            }
            for (var entry : Collections.list(patch.entries())) {
                String name = entry.getName();
                if (name.startsWith(CLASSES) && name.endsWith(".class"))
                    files.put(name.substring(CLASSES.length()), read(patch, entry));
            }
        }
        if (!R195_DIGEST.equals(contentDigest(files))) throw new IOException(text("mite.corrupt"));
        try (var zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(output, StandardOpenOption.CREATE_NEW)))) {
            for (var file : files.entrySet()) {
                var entry = new ZipEntry(file.getKey());
                entry.setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0));
                zip.putNextEntry(entry);
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
    }

    private static byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        try (var in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    // Same content digest as mite-patcher, independent of ZIP order and compression.
    private static String contentDigest(SortedMap<String, byte[]> files) {
        var total = sha256();
        var content = sha256();
        files.forEach((name, bytes) -> {
            total.update(name.getBytes(StandardCharsets.UTF_8));
            total.update((byte) 0);
            total.update(content.digest(bytes));
        });
        return HexFormat.of().formatHex(total.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
