package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

import com.formdev.flatlaf.FlatLightLaf;
import javax.swing.*;
import java.awt.Color;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Optional;

public final class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "--lang".equals(args[0])) {
            if (args.length < 2 || !("en".equalsIgnoreCase(args[1]) || "zh".equalsIgnoreCase(args[1]))) {
                System.err.println(text("lang.invalid"));
                System.exit(2);
                return;
            }
            Language.valueOf(args[1].toUpperCase(java.util.Locale.ROOT)).select();
            args = Arrays.copyOfRange(args, 2, args.length);
        }
        boolean rtx = args.length >= 3 && ("--install".equals(args[0]) || "--update".equals(args[0]))
                && "--rtx".equals(args[args.length - 1]);
        if (rtx) args = Arrays.copyOf(args, args.length - 1);
        if ((args.length == 2 || args.length == 3) && "--update".equals(args[0])) {
            var update = LoaderUpdate.inspect(Path.of(args[1]));
            String target = args.length == 3 ? args[2] : Maven.versions().get(0);
            update.apply(target, rtx, (n, message) -> System.out.println(n + "%  " + message));
            return;
        }
        MiteRelease release = MiteRelease.R196;
        if (args.length >= 5 && "--mite".equals(args[args.length - 2])) {
            try {
                release = MiteRelease.parse(args[args.length - 1]);
            } catch (IllegalArgumentException ex) {
                System.err.println(ex.getMessage());
                System.exit(2);
            }
            args = Arrays.copyOf(args, args.length - 2);
        }
        if (args.length == 3 && "--install".equals(args[0])) {
            Path root = ClientInstaller.minecraft(Path.of(args[1]));
            var job = new ClientInstaller(root, args[2], release, release.defaultId(args[2]), false, true, rtx);
            System.out.println(job.install((n, message) -> System.out.println(n + "%  " + message)));
            return;
        }
        if ((args.length == 3 || args.length == 4) && "--server".equals(args[0])) {
            Optional<Path> local = args.length == 4 ? Optional.of(Path.of(args[1])) : Optional.empty();
            var job = new ServerInstaller(local, Path.of(args[args.length - 2]), args[args.length - 1],
                    release, false, ClientInstaller.defaultRoot());
            System.out.println(job.install((n, message) -> System.out.println(n + "%  " + message)));
            return;
        }
        if (args.length != 0) {
            System.err.println(text("usage.client"));
            System.err.println(text("usage.server"));
            System.err.println(text("usage.update"));
            System.exit(2);
        }
        SwingUtilities.invokeLater(() -> {
            FlatLightLaf.setup();
            UIManager.put("Component.arc", 10);
            UIManager.put("Button.arc", 10);
            UIManager.put("TextComponent.arc", 10);
            UIManager.put("Component.focusColor", new Color(0xCDE7FF));
            UIManager.put("Component.focusedBorderColor", InstallerFrame.ACCENT);
            new InstallerFrame().setVisible(true);
        });
    }
}
