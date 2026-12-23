package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.*;

final class Downloads {
    private Downloads() {}

    private static InputStream open(String url) throws IOException {
        var connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("User-Agent", "FishInstaller/1.0");
        return connection.getInputStream();
    }

    static byte[] metadata(String url) throws IOException {
        try (var in = open(url)) {
            byte[] data = in.readNBytes(1048577);
            if (data.length > 1048576) throw new IOException(text("metadata.large"));
            return data;
        }
    }

    static String hash(Path file, String algorithm) throws IOException {
        try {
            var digest = MessageDigest.getInstance(algorithm);
            try (var in = new DigestInputStream(Files.newInputStream(file), digest)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    static boolean matches(Path file, String expected) throws IOException {
        return Files.isRegularFile(file)
                && expected.equalsIgnoreCase(hash(file, expected.length() == 64 ? "SHA-256" : "SHA-1"));
    }

    static void fetch(String url, Path target, String expected) throws IOException {
        if (matches(target, expected)) return;
        Files.createDirectories(target.getParent());
        for (int attempt = 1; ; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            Path temp = Files.createTempFile(target.getParent(), ".fish-", ".part");
            try {
                try (var in = open(url)) {
                    Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                }
                if (!matches(temp, expected)) throw new IOException(text("checksum.failed"));
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (IOException e) {
                if (attempt == 3 || e instanceof FileNotFoundException)
                    throw new IOException(text("download.failed", url, e.getMessage()), e);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    static <T> List<T> parallel(List<Callable<T>> tasks) throws IOException, InterruptedException {
        var pool = Executors.newFixedThreadPool(6);
        try {
            var results = new java.util.ArrayList<T>();
            for (var future : pool.invokeAll(tasks)) results.add(future.get());
            return results;
        } catch (ExecutionException e) {
            throw new IOException(e.getCause().getMessage(), e.getCause());
        } finally {
            pool.shutdownNow();
        }
    }
}
