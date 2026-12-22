package org.moddedmite.installer;

import java.nio.file.Path;

final class InstallPaths {
    private InstallPaths() {}

    static Path namedDirectory(Path parent, String id, String label) {
        if (!id.matches("[\\p{L}0-9_][-\\p{L}0-9_ .+]{0,99}") || id.endsWith(".") || id.endsWith(" ")
                || id.matches("(?i)(CON|AUX|PRN|NUL|COM[1-9]|LPT[1-9])(\\..*)?"))
            throw new IllegalArgumentException(label + "无效，请使用文字、数字、空格、点、横线或下划线");
        return parent.resolve(id);
    }
}
