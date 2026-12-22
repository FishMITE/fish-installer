package org.moddedmite.installer;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import java.awt.*;
import java.nio.file.*;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

final class InstallerFrame extends JFrame {
    static final Color ACCENT = new Color(0x91CCFF);
    private static final Color ACCENT_TEXT = new Color(0x236CA6);
    private static final Color MUTED = new Color(0x516478);
    private static final Color ERROR = new Color(0xB93832);
    private final JRadioButton client = new JRadioButton("客户端", true);
    private final JRadioButton server = new JRadioButton("服务端");
    private final JTextField serverJar = new JTextField();
    private final JTextField serverDir = new JTextField(Path.of(System.getProperty("user.home"), "Documents").toString(), 28);
    private final JTextField serverName = new JTextField("FishServer");
    private final JButton chooseJar = new JButton("浏览…");
    private final JButton chooseDir = new JButton("浏览…");
    private final JPanel options = new JPanel(new GridLayout(0, 1));
    private final JLabel hint = new JLabel("安装到 .minecraft/resourcepacks/");
    private final JTextField folder = new JTextField(ClientInstaller.defaultRoot().toString(), 28);
    private final JComboBox<String> versions = new JComboBox<>();
    private final JTextField name = new JTextField();
    private final JButton browse = new JButton("浏览…");
    private final JButton refresh = new JButton("刷新");
    private final JButton install = new JButton("安装客户端");
    private final JCheckBox legacy = new JCheckBox("加载旧模组兼容库");
    private final JCheckBox resourcePack = new JCheckBox("安装 MITE 资源包", true);
    private final JLabel detection = new JLabel();
    private final JLabel status = new JLabel();
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JTextArea log = new JTextArea(7, 42);
    private final JPanel form = new JPanel(new GridBagLayout());
    private boolean busy;
    private String lastDefault = "";

    InstallerFrame() {
        super("Fish Installer");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        var base = new JPanel(new BorderLayout(0, 18));
        base.setBorder(new EmptyBorder(22, 26, 22, 26));
        setContentPane(base);
        base.add(header(), BorderLayout.NORTH);
        base.add(form, BorderLayout.CENTER);
        var group = new ButtonGroup();
        group.add(client);
        group.add(server);
        client.addActionListener(e -> showForm());
        server.addActionListener(e -> showForm());
        serverJar.putClientProperty("JTextField.placeholderText", "选择已有1.6.4 server.jar");
        serverJar.putClientProperty("JTextField.showClearButton", true);
        hint.setForeground(MUTED);
        detection.setPreferredSize(new Dimension(0, detection.getFontMetrics(detection.getFont()).getHeight()));
        options.setVisible(false);
        JButton advanced = new JButton("高级选项 ▸");
        advanced.addActionListener(e -> {
            options.setVisible(!options.isVisible());
            advanced.setText(options.isVisible() ? "高级选项 ▾" : "高级选项 ▸");
            pack();
        });
        showForm();

        var footer = new JPanel(new BorderLayout(0, 10));
        base.add(footer, BorderLayout.SOUTH);
        var info = new JPanel(new BorderLayout(0, 8));
        info.add(status);
        info.add(progress, BorderLayout.SOUTH);
        progress.setForeground(ACCENT);
        footer.add(info, BorderLayout.NORTH);
        var actions = new JPanel(new BorderLayout());
        var secondary = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        var details = new JButton("查看日志");
        secondary.add(advanced);
        secondary.add(Box.createHorizontalStrut(8));
        secondary.add(details);
        actions.add(secondary);
        actions.add(install, BorderLayout.EAST);
        install.setBackground(ACCENT);
        install.setForeground(new Color(0x123B60));
        install.putClientProperty("FlatLaf.style", "font: bold; minimumWidth: 136; minimumHeight: 36");
        footer.add(actions);
        log.setEditable(false);
        log.setLineWrap(true);
        var scroll = new JScrollPane(log);
        scroll.setVisible(false);
        footer.add(scroll, BorderLayout.SOUTH);
        details.addActionListener(e -> {
            scroll.setVisible(!scroll.isVisible());
            details.setText(scroll.isVisible() ? "收起日志" : "查看日志");
            pack();
        });
        browse.addActionListener(e -> chooseFolder());
        chooseJar.addActionListener(e -> chooseServerPath(true));
        chooseDir.addActionListener(e -> chooseServerPath(false));
        install.addActionListener(e -> install());
        refresh.addActionListener(e -> loadVersions());
        versions.addActionListener(e -> {
            if (versions.getSelectedItem() == null) return;
            String next = ClientInstaller.defaultId((String) versions.getSelectedItem());
            if (name.getText().equals(lastDefault) || name.getText().isBlank()) name.setText(next);
            lastDefault = next;
            updateState();
        });
        var listener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { updateState(); }
            public void removeUpdate(DocumentEvent e) { updateState(); }
            public void changedUpdate(DocumentEvent e) { updateState(); }
        };
        for (var field : List.of(folder, serverJar, serverDir, serverName)) field.getDocument().addDocumentListener(listener);
        loadVersions();
        pack();
        setMinimumSize(new Dimension(Math.max(560, getWidth()), getHeight()));
        setLocationRelativeTo(null);
    }

    private JPanel header() {
        var panel = new JPanel(new BorderLayout(14, 0));
        var icon = new ImageIcon(InstallerFrame.class.getResource("/assets/fishloader/icon.png")).getImage();
        setIconImage(icon);
        if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE))
            Taskbar.getTaskbar().setIconImage(icon);
        // Keep the 16 × 16 pixel art aligned at 3× scale.
        var mark = new JLabel(new ImageIcon(icon.getScaledInstance(48, 48, Image.SCALE_REPLICATE)));
        panel.add(mark, BorderLayout.WEST);
        var title = new JLabel("Fish Installer");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        var badges = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        badges.add(versionBadge("Minecraft 1.6.4", 0xD7EBFF, 0x185987));
        badges.add(Box.createHorizontalStrut(6));
        badges.add(versionBadge("MITE R196", 0xE1E4FC, 0x424E93));
        var modes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 14));
        modes.add(client);
        modes.add(server);
        panel.add(modes, BorderLayout.EAST);
        var text = new JPanel(new BorderLayout(0, 4));
        text.add(title, BorderLayout.NORTH);
        text.add(badges);
        panel.add(text);
        return panel;
    }

    private static JPanel versionBadge(String text, int background, int foreground) {
        var badge = new JPanel(new FlowLayout(FlowLayout.CENTER, 9, 3));
        badge.putClientProperty("FlatLaf.style", "arc: 24");
        badge.setBackground(new Color(background));
        var label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 12f));
        label.setForeground(new Color(foreground));
        badge.add(label);
        return badge;
    }

    private void row(int y, String label, JComponent field, JButton button) {
        var c = new GridBagConstraints();
        c.gridy = y;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(4, 0, 4, 12);
        form.add(new JLabel(label), c);
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridwidth = button == null ? 2 : 1;
        c.insets = new Insets(4, 0, 4, 0);
        if (field instanceof JTextField || field instanceof JComboBox<?>)
            field.setPreferredSize(new Dimension(field.getPreferredSize().width, 34));
        form.add(field, c);
        if (button != null) {
            c.weightx = 0;
            c.insets = new Insets(4, 8, 4, 0);
            button.putClientProperty("FlatLaf.style", "minimumHeight: 32");
            form.add(button, c);
        }
    }

    private String installLabel() {
        return server.isSelected() ? "安装服务端" : "安装客户端";
    }

    private void showForm() {
        boolean dedicated = server.isSelected();
        form.removeAll();
        row(0, dedicated ? "安装目录" : "游戏目录", dedicated ? serverDir : folder, dedicated ? chooseDir : browse);
        row(1, "", detection, null);
        row(2, "FishLoader", versions, refresh);
        row(3, dedicated ? "服务端名称" : "版本名称", dedicated ? serverName : name, null);
        options.removeAll();
        options.add(legacy);
        if (dedicated) {
            var source = new JPanel(new BorderLayout(8, 0));
            source.add(serverJar, BorderLayout.CENTER);
            source.add(chooseJar, BorderLayout.EAST);
            options.add(source);
        } else {
            options.add(resourcePack);
            options.add(hint);
        }
        row(4, "", options, null);
        install.setText(installLabel());
        updateState();
        if (isDisplayable()) {
            report(0, dedicated ? "服务端需要 Java 25+" : "客户端需要 Java 25+");
            form.revalidate();
            pack();
            form.repaint();
        }
    }

    private void chooseServerPath(boolean jar) {
        var field = jar ? serverJar : serverDir;
        var chooser = new JFileChooser();
        chooser.setDialogTitle(jar ? "选择原版 1.6.4 server.jar" : "选择服务端安装目录");
        chooser.setFileSelectionMode(jar ? JFileChooser.FILES_ONLY : JFileChooser.DIRECTORIES_ONLY);
        chooser.setFileHidingEnabled(false);
        if (jar) {
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Minecraft server.jar", "jar"));
            chooser.setCurrentDirectory(new java.io.File(System.getProperty("user.home"), "Downloads"));
            if (!field.getText().isBlank()) chooser.setSelectedFile(new java.io.File(field.getText()));
        } else if (!field.getText().isBlank()) {
            chooser.setCurrentDirectory(new java.io.File(field.getText()));
        }
        if (chooser.showDialog(this, jar ? "选择文件" : "选择目录") == JFileChooser.APPROVE_OPTION)
            field.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    private Path serverDestination() {
        if (serverDir.getText().isBlank()) throw new IllegalArgumentException("请选择安装目录");
        Path parent = Path.of(serverDir.getText()).toAbsolutePath().normalize();
        if (Files.exists(parent) && !Files.isDirectory(parent))
            throw new IllegalArgumentException("安装目录必须是文件夹");
        if (serverName.getText().isBlank()) throw new IllegalArgumentException("请输入服务端名称");
        return InstallPaths.namedDirectory(parent, serverName.getText().strip(), "服务端名称");
    }

    private void chooseFolder() {
        var chooser = new JFileChooser(folder.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setFileHidingEnabled(false);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            folder.setText(ClientInstaller.minecraft(chooser.getSelectedFile().toPath()).toString());
    }

    private void updateState() {
        boolean found = false;
        detection.setToolTipText(null);
        try {
            if (server.isSelected()) {
                Path target = serverDestination();
                if (!serverJar.getText().isBlank() && !Files.isRegularFile(Path.of(serverJar.getText()))) {
                    detection.setText("请在高级选项中选择或清空本地 server.jar");
                } else {
                    detection.setText("将安装到 " + target);
                    detection.setToolTipText(target.toString());
                    found = true;
                }
            } else {
                found = !folder.getText().isBlank() && Files.isRegularFile(ClientInstaller.vanilla(
                        ClientInstaller.minecraft(Path.of(folder.getText()))));
                detection.setText(found ? "已找到 Minecraft 1.6.4" : "请选择包含原版 1.6.4 的 .minecraft 或其上级目录");
            }
        } catch (InvalidPathException ex) {
            detection.setText("路径无效，请重新选择");
        } catch (IllegalArgumentException ex) {
            detection.setText(ex.getMessage());
        }
        detection.setForeground(found ? ACCENT_TEXT : ERROR);
        for (var field : List.of(client, server, serverJar, serverDir, serverName, chooseJar, chooseDir,
                folder, versions, name, browse, refresh, legacy, resourcePack)) field.setEnabled(!busy);
        install.setEnabled(!busy && found && versions.getSelectedItem() != null);
    }

    private void loadVersions() {
        report(0, "正在获取 Maven 版本列表…");
        background(false, Maven::versions, list -> {
            String previous = (String) versions.getSelectedItem();
            versions.setModel(new DefaultComboBoxModel<>(list.toArray(String[]::new)));
            versions.setSelectedIndex(previous != null && list.contains(previous) ? list.indexOf(previous) : 0);
            report(0, "已获取 " + list.size() + " 个版本，游戏需要 Java 25 或更高版本");
        });
    }

    private void install() {
        String version = (String) versions.getSelectedItem();
        progress.setValue(0);
        if (server.isSelected()) {
            Optional<Path> local = serverJar.getText().isBlank() ? Optional.empty() : Optional.of(Path.of(serverJar.getText()));
            var job = new ServerInstaller(local, serverDestination(),
                    version, legacy.isSelected(), ClientInstaller.defaultRoot());
            background(true, () -> job.install(this::publishProgress),
                    path -> JOptionPane.showMessageDialog(this, status.getText() + "\n" + path
                            + "\nmacOS / Linux 运行 start.sh，Windows 运行 start.bat", "安装完成", JOptionPane.INFORMATION_MESSAGE));
        } else {
            var job = new ClientInstaller(ClientInstaller.minecraft(Path.of(folder.getText())),
                    version, name.getText().strip(), legacy.isSelected(), resourcePack.isSelected());
            background(true, () -> job.install(this::publishProgress),
                    path -> JOptionPane.showMessageDialog(this, status.getText() + "\n刷新 HMCL 版本列表并选择\n"
                            + path.getFileName(), "安装完成", JOptionPane.INFORMATION_MESSAGE));
        }
    }

    private void publishProgress(int n, String message) {
        SwingUtilities.invokeLater(() -> report(n, message));
    }

    private void report(int n, String message) {
        if (n > 0) progress.setIndeterminate(false);
        progress.setValue(Math.max(n, n > 0 ? progress.getValue() : 0));
        status.setForeground(MUTED);
        status.setText(message.length() > 52 ? message.substring(0, 49) + "…" : message);
        log.append(message + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }

    private <T> void background(boolean installing, Callable<T> work, Consumer<T> success) {
        busy = true;
        updateState();
        install.setText(installing ? "正在安装…" : installLabel());
        setDefaultCloseOperation(installing ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
        progress.setIndeterminate(true);
        new SwingWorker<T, Void>() {
            protected T doInBackground() throws Exception { return work.call(); }
            protected void done() {
                if (!isDisplayable()) return;
                busy = false;
                install.setText(installLabel());
                progress.setIndeterminate(false);
                setDefaultCloseOperation(DISPOSE_ON_CLOSE);
                updateState();
                try {
                    success.accept(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    report(0, "操作失败 · " + cause.getMessage());
                    status.setForeground(ERROR);
                    JOptionPane.showMessageDialog(InstallerFrame.this, cause.getMessage(),
                            "操作失败", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}
