package org.moddedmite.installer;

import com.formdev.flatlaf.FlatLightLaf;
import javax.swing.*;
import java.awt.Color;
import java.nio.file.*;
import java.util.Optional;

public final class Main {
    public static void main(String[] args) throws Exception {
        if (args.length == 3 && "--install".equals(args[0])) {
            Path root = ClientInstaller.minecraft(Path.of(args[1]));
            var job = new ClientInstaller(root, args[2], ClientInstaller.defaultId(args[2]), false, true);
            System.out.println(job.install((n, message) -> System.out.println(n + "%  " + message)));
            return;
        }
        if ((args.length == 3 || args.length == 4) && "--server".equals(args[0])) {
            Optional<Path> local = args.length == 4 ? Optional.of(Path.of(args[1])) : Optional.empty();
            var job = new ServerInstaller(local, Path.of(args[args.length - 2]), args[args.length - 1],
                    false, ClientInstaller.defaultRoot());
            System.out.println(job.install((n, message) -> System.out.println(n + "%  " + message)));
            return;
        }
        if (args.length != 0) {
            System.err.println("服务端: java -jar fish-installer.jar --server [server.jar] <安装目录> <FishLoader 版本>");
            System.err.println("用法: java -jar fish-installer.jar [--install <游戏目录> <FishLoader 版本>]");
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
