package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;
import static org.moddedmite.installer.FishRuntime.Side.*;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/** Update the loader references in an installed profile, leaving the game and user data in place. */
record LoaderUpdate(Path directory, FishRuntime.Side side, MiteRelease release, FishRuntime current,
                    String platform, boolean legacy, Map<String, String> originals) {
    private static final String VERSION = "[0-9]{1,9}(?:\\.[0-9]{1,9}){2}";
    private static final Pattern SERVER_LOADER = Pattern.compile(
            "-cp \"libraries/org/moddedmite/fishloader/(" + VERSION + ")/fishloader-\\1\\.jar[:;]");
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static LoaderUpdate inspect(Path selected) throws IOException {
        Path dir = selected.toAbsolutePath().normalize();
        if (dir.getParent() == null || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS))
            throw new IOException(text("update.invalid"));
        if (Files.isRegularFile(dir.resolve(ServerInstaller.GAME))) return server(dir);
        try {
            Path instance = ClientInstaller.minecraft(dir);
            if (PrismInstance.matches(instance)) {
                PrismInstance.inspect(instance);
                return client(instance.resolve("patches"), true);
            }
            if (!dir.getParent().endsWith("versions")) throw new IOException(text("update.invalid"));
            return client(dir, false);
        } catch (JsonParseException | IllegalStateException | ClassCastException | NullPointerException e) {
            throw new IOException(text("update.invalid"), e);
        }
    }

    private static String read(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException(text("update.invalid"));
        return Files.readString(path);
    }

    private static LoaderUpdate client(Path dir, boolean prism) throws IOException {
        String id = prism ? "net.minecraft" : dir.getFileName().toString();
        String source = read(dir.resolve(id + ".json"));
        var profile = JsonParser.parseString(source).getAsJsonObject();
        if (!id.equals(profile.get(prism ? "uid" : "id").getAsString()) || profile.has("inheritsFrom"))
            throw new IOException(text("update.invalid"));
        var names = new HashSet<String>();
        String version = null;
        for (var item : profile.getAsJsonArray("libraries")) {
            String name = item.getAsJsonObject().get("name").getAsString();
            names.add(name);
            if (name.startsWith(Maven.FISH) && name.substring(Maven.FISH.length()).matches(VERSION)) {
                if (version != null) throw new IOException(text("update.invalid"));
                version = name.substring(Maven.FISH.length());
            }
        }
        if (version == null) throw new IOException(text("update.invalid"));
        var release = MiteRelease.detect(prism ? dir.getParent().resolve(PrismInstance.GAME) : dir.resolve(id + ".jar"));
        var runtime = installed(clientRoot(dir, prism), version, CLIENT, release);
        if (!runtime.mainClass().client().equals(profile.get("mainClass").getAsString())
                || !names.contains(runtime.lwjgl3().compatibility()))
            throw new IOException(text("update.invalid"));
        String platform = runtime.lwjgl3().natives().entrySet().stream()
                .filter(e -> !e.getValue().isEmpty() && names.containsAll(e.getValue()))
                .map(Map.Entry::getKey).findFirst().orElseThrow(() -> new IOException(text("update.invalid")));
        boolean legacy = runtime.legacyLibraries().stream().anyMatch(names::contains);
        return new LoaderUpdate(dir, CLIENT, release, runtime, platform, legacy, Map.of(id + ".json", source));
    }

    private static Path clientRoot(Path dir, boolean prism) {
        return prism ? PrismInstance.shared(dir.getParent()) : dir.getParent().getParent();
    }

    private boolean prism() {
        return directory.endsWith("patches") && originals.containsKey(PrismInstance.PATCH);
    }

    private static LoaderUpdate server(Path dir) throws IOException {
        String sh = read(dir.resolve("start.sh"));
        String bat = read(dir.resolve("start.bat"));
        var matcher = SERVER_LOADER.matcher(sh);
        if (!matcher.find()) throw new IOException(text("update.invalid"));
        var release = MiteRelease.detect(dir.resolve(ServerInstaller.GAME));
        var runtime = installed(dir, matcher.group(1), SERVER, release);
        for (boolean legacy : List.of(false, true)) {
            var libs = runtime.classpath(SERVER, null, legacy);
            if (sh.contains(ServerInstaller.launchArguments(runtime, libs, ":"))
                    && bat.contains(ServerInstaller.launchArguments(runtime, libs, ";")))
                return new LoaderUpdate(dir, SERVER, release, runtime, null, legacy,
                        Map.of("start.sh", sh, "start.bat", bat));
        }
        throw new IOException(text("update.scripts"));
    }

    private static FishRuntime installed(Path root, String version, FishRuntime.Side side, MiteRelease release)
            throws IOException {
        Path file = root.resolve("libraries").resolve(Maven.path(Maven.FISH + version));
        if (!Files.isRegularFile(file)) throw new IOException(text("update.missing", version));
        return FishRuntime.read(file, version, side, release);
    }

    String version() { return current.loaderVersion(); }

    void checkTarget(String target) throws IOException {
        if (!target.matches(VERSION)) throw new IOException(text("version.invalid"));
        if (Maven.VERSION_ORDER.compare(target, version()) < 0)
            throw new IOException(text("update.older", version(), target));
    }

    void apply(String target, BiConsumer<Integer, String> progress) throws IOException, InterruptedException {
        checkTarget(target);
        progress.accept(5, text("update.preparing", release, version(), target));
        var repo = new Maven(side == SERVER ? directory : clientRoot(directory, prism()));
        String loader = Maven.FISH + target;
        var main = repo.resolve(loader);
        var next = FishRuntime.read(repo.file(loader), target, side, release);
        var coordinates = next.classpath(side, platform, legacy);
        progress.accept(30, text("update.libraries"));
        var libraries = new ArrayList<Maven.Library>();
        libraries.add(main);
        libraries.addAll(repo.resolveAll(coordinates, progress));
        var replacements = changes(next, libraries);
        if (replacements.isEmpty()) {
            progress.accept(100, text("update.current", target));
            return;
        }
        progress.accept(90, text("update.saving"));
        Path backup = commit(directory, originals, replacements, version());
        progress.accept(95, text("update.backup", backup));
        progress.accept(100, text("update.done", target, next.javaVersion()));
    }

    Map<String, String> changes(FishRuntime next, List<Maven.Library> libraries) throws IOException {
        Map<String, String> replacements = new LinkedHashMap<>();
        if (side == CLIENT) {
            String file = prism() ? PrismInstance.PATCH : directory.getFileName() + ".json";
            replacements.put(file, updateProfile(originals.get(file), next, libraries));
        } else {
            var coordinates = next.classpath(SERVER, null, legacy);
            var old = current.classpath(SERVER, null, legacy);
            for (String file : List.of("start.sh", "start.bat")) {
                String separator = file.equals("start.sh") ? ":" : ";";
                String script = originals.get(file).replace(ServerInstaller.launchArguments(current, old, separator),
                        ServerInstaller.launchArguments(next, coordinates, separator));
                if (file.equals("start.sh")) script = script.replace("java_home -F -v '" + current.javaVersion() + "'",
                        "java_home -F -v '" + next.javaVersion() + "'");
                replacements.put(file, script);
            }
        }
        replacements.entrySet().removeIf(e -> originals.get(e.getKey()).equals(e.getValue()));
        return replacements;
    }

    private String updateProfile(String source, FishRuntime next, List<Maven.Library> libraries) throws IOException {
        var profile = JsonParser.parseString(source).getAsJsonObject();
        var managed = new HashSet<>(current.classpath(CLIENT, platform, legacy));
        managed.add(Maven.FISH + version());
        Set<String> modules = new HashSet<>();
        for (var lib : libraries) modules.add(FishRuntime.module(lib.name()));
        for (var lib : next.bundledLibraries()) modules.add(FishRuntime.module(lib));
        var result = JSON.toJsonTree(libraries).getAsJsonArray();
        for (var library : profile.getAsJsonArray("libraries")) {
            String name = library.getAsJsonObject().get("name").getAsString();
            if (!managed.contains(name)) {
                if (!modules.add(FishRuntime.module(name)))
                    throw new IOException(text("runtime.conflict", name));
                result.add(library);
            }
        }
        // Older R196 profiles used the launcher's default directory, which can be isolated.
        boolean packChanged = addSharedPack(profile);
        if (!packChanged && profile.get("libraries").equals(result) && version().equals(next.loaderVersion()))
            return source;
        profile.add("libraries", result);
        profile.addProperty("mainClass", next.mainClass().client());
        if (prism())
            profile.add("compatibleJavaMajors", JSON.toJsonTree(List.of(next.javaVersion())));
        else if (current.javaVersion() != next.javaVersion())
            profile.add("javaVersion", JSON.toJsonTree(VersionProfile.javaVersion(next)));
        return JSON.toJson(profile);
    }

    private boolean addSharedPack(JsonObject profile) throws IOException {
        if (release != MiteRelease.R196 || !profile.has("arguments")) return false;
        var game = profile.getAsJsonObject("arguments").getAsJsonArray("game");
        if (game == null) return false;
        for (var argument : game) {
            if (argument.isJsonPrimitive() && argument.getAsString().startsWith("--resourcePackDir")) return false;
        }
        Path shared = directory.getParent().getParent().resolve(release.packDirectory);
        if (!Files.isRegularFile(shared.resolve(Resources.PACK))
                && !Files.isDirectory(shared.resolve("MITE Resource Pack 1.6.4"))) return false;
        Path local = directory.resolve("resourcepacks");
        if (Files.exists(local)) {
            try (var files = Files.list(local)) {
                if (files.findAny().isPresent()) return false;
            }
        }
        game.add("--resourcePackDir");
        game.add(VersionProfile.packPath(release));
        return true;
    }

    // Keep the old launch files (including permissions) for both rollback and manual recovery.
    static Path commit(Path dir, Map<String, String> originals, Map<String, String> changes, String version)
            throws IOException {
        Path backup = Files.createTempDirectory(dir, ".fish-backup-" + version + "-");
        List<String> written = new ArrayList<>();
        try {
            for (String name : originals.keySet()) {
                Path source = dir.resolve(name);
                if (!read(source).equals(originals.get(name))) throw new IOException(text("update.changed"));
                Files.copy(source, backup.resolve(name), StandardCopyOption.COPY_ATTRIBUTES);
            }
            for (var change : changes.entrySet()) {
                String name = change.getKey();
                Path target = dir.resolve(name);
                if (!read(target).equals(originals.get(name))) throw new IOException(text("update.changed"));
                replace(backup.resolve(name), target, change.getValue());
                written.add(name);
            }
            return backup;
        } catch (IOException e) {
            for (String name : written) {
                try {
                    replace(backup.resolve(name), dir.resolve(name), originals.get(name));
                } catch (IOException failure) {
                    e.addSuppressed(failure);
                }
            }
            throw new IOException(text("update.failed", e.getMessage(), backup), e);
        }
    }

    private static void replace(Path original, Path target, String content) throws IOException {
        Path temp = Files.createTempFile(target.getParent(), ".fish-update-", ".tmp");
        try {
            Files.copy(original, temp, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            Files.writeString(temp, content);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
