package org.moddedmite.installer;

import static org.moddedmite.installer.Language.text;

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
    private final JRadioButton client = new JRadioButton("", true);
    private final JRadioButton server = new JRadioButton();
    private final JTextField serverJar = new JTextField();
    private final JTextField serverDir = new JTextField(Path.of(System.getProperty("user.home"), "Documents").toString(), 28);
    private final JTextField serverName = new JTextField("FishServer");
    private final JButton chooseJar = new JButton();
    private final JButton chooseDir = new JButton();
    private final JPanel options = new JPanel(new GridLayout(0, 1));
    private final JLabel hint = new JLabel();
    private final JTextField folder = new JTextField(ClientInstaller.defaultRoot().toString(), 28);
    private final JComboBox<MiteRelease> releases = new JComboBox<>(MiteRelease.values());
    private final JComboBox<String> versions = new JComboBox<>();
    private final JTextField name = new JTextField();
    private final JButton browse = new JButton();
    private final JButton refresh = new JButton();
    private final JButton update = new JButton();
    private final JButton install = new JButton();
    private final JCheckBox legacy = new JCheckBox();
    private final JCheckBox resourcePack = new JCheckBox("", true);
    private final JLabel detection = new JLabel();
    private final JLabel status = new JLabel();
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JTextArea log = new JTextArea(7, 42);
    private final JPanel form = new JPanel(new GridBagLayout());
    private final JComboBox<Language> languages = new JComboBox<>(Language.values());
    private final JButton advanced = new JButton();
    private final JButton details = new JButton();
    private final JScrollPane scroll = new JScrollPane(log);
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
        serverJar.putClientProperty("JTextField.showClearButton", true);
        hint.setForeground(MUTED);
        detection.setPreferredSize(new Dimension(0, detection.getFontMetrics(detection.getFont()).getHeight()));
        options.setVisible(false);
        advanced.addActionListener(e -> {
            options.setVisible(!options.isVisible());
            updateToggleLabels();
            pack();
        });

        var footer = new JPanel(new BorderLayout(0, 10));
        base.add(footer, BorderLayout.SOUTH);
        var info = new JPanel(new BorderLayout(0, 8));
        status.setPreferredSize(new Dimension(0, status.getFontMetrics(status.getFont()).getHeight()));
        info.add(status);
        info.add(progress, BorderLayout.SOUTH);
        progress.setForeground(ACCENT);
        footer.add(info, BorderLayout.NORTH);
        var actions = new JPanel(new BorderLayout());
        var secondary = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        secondary.add(advanced);
        secondary.add(Box.createHorizontalStrut(8));
        secondary.add(details);
        actions.add(secondary);
        var primary = new JPanel(new BorderLayout(8, 0));
        primary.add(update, BorderLayout.WEST);
        primary.add(install, BorderLayout.EAST);
        actions.add(primary, BorderLayout.EAST);
        install.setBackground(ACCENT);
        install.setForeground(new Color(0x123B60));
        install.putClientProperty("FlatLaf.style", "font: bold; minimumWidth: 136; minimumHeight: 36");
        footer.add(actions);
        log.setEditable(false);
        log.setLineWrap(true);
        scroll.setVisible(false);
        footer.add(scroll, BorderLayout.SOUTH);
        details.addActionListener(e -> {
            scroll.setVisible(!scroll.isVisible());
            updateToggleLabels();
            pack();
        });
        languages.setSelectedItem(Language.current());
        languages.addActionListener(e -> {
            ((Language) languages.getSelectedItem()).select();
            applyLanguage();
        });
        applyLanguage();
        browse.addActionListener(e -> chooseFolder());
        chooseJar.addActionListener(e -> chooseServerPath(true));
        chooseDir.addActionListener(e -> chooseServerPath(false));
        install.addActionListener(e -> install());
        update.addActionListener(e -> chooseUpdate());
        refresh.addActionListener(e -> loadVersions());
        versions.addActionListener(e -> updateVersion());
        releases.addActionListener(e -> updateVersion());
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

    private void applyLanguage() {
        JComponent.setDefaultLocale(Language.current().locale);
        languages.setToolTipText(text("language"));
        languages.getAccessibleContext().setAccessibleName(text("language"));
        releases.setToolTipText(text("release.choose"));
        releases.getAccessibleContext().setAccessibleName(text("release.label"));
        client.setText(text("client"));
        server.setText(text("server"));
        for (var button : List.of(browse, chooseDir, chooseJar)) button.setText(text("browse"));
        refresh.setText(text("refresh"));
        update.setText(text("update.button"));
        update.setToolTipText(text("update.tip"));
        legacy.setText(text("legacy"));
        resourcePack.setText(text("pack"));
        hint.setText(text("pack.folder", release().packDirectory));
        serverJar.putClientProperty("JTextField.placeholderText", text("server.placeholder"));
        updateToggleLabels();
        showForm();
    }

    private void updateToggleLabels() {
        advanced.setText(text("advanced") + (options.isVisible() ? " ▾" : " ▸"));
        details.setText(scroll.isVisible() ? text("log.hide") : text("log.show"));
    }

    private MiteRelease release() {
        return (MiteRelease) releases.getSelectedItem();
    }

    private void updateVersion() {
        hint.setText(text("pack.folder", release().packDirectory));
        if (versions.getSelectedItem() == null) return;
        String next = release().defaultId((String) versions.getSelectedItem());
        if (name.getText().equals(lastDefault) || name.getText().isBlank()) name.setText(next);
        lastDefault = next;
        updateState();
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
        var renderer = new DefaultListCellRenderer();
        releases.setRenderer((list, value, index, selected, focus) ->
                renderer.getListCellRendererComponent(list, "MITE " + value, index, selected, focus));
        releases.setFont(releases.getFont().deriveFont(Font.BOLD, 12f));
        releases.setForeground(new Color(0x424E93));
        releases.setBackground(new Color(0xE1E4FC));
        releases.putClientProperty("FlatLaf.style", "arc: 24; buttonStyle: none; buttonBackground: #E1E4FC; buttonArrowColor: #424E93;"
                + " borderWidth: 0; focusWidth: 1; minimumWidth: 0; padding: 3,9,3,2");
        badges.add(releases);
        var controls = new JPanel(new BorderLayout(0, 4));
        var languageRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        languageRow.add(languages);
        controls.add(languageRow, BorderLayout.NORTH);
        var modes = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        modes.add(client);
        modes.add(server);
        controls.add(modes, BorderLayout.SOUTH);
        panel.add(controls, BorderLayout.EAST);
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
        return server.isSelected() ? text("install.server") : text("install.client");
    }

    private void showForm() {
        boolean dedicated = server.isSelected();
        form.removeAll();
        row(0, dedicated ? text("install.folder") : text("game.folder"), dedicated ? serverDir : folder, dedicated ? chooseDir : browse);
        row(1, "", detection, null);
        row(2, "FishLoader", versions, refresh);
        row(3, dedicated ? text("server.name") : text("version.name"), dedicated ? serverName : name, null);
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
            if (busy) report(0, text("versions.loading"));
            else report(0, dedicated ? text("java.server") : text("java.client"));
            form.revalidate();
            pack();
            form.repaint();
        }
    }

    private void chooseServerPath(boolean jar) {
        var field = jar ? serverJar : serverDir;
        var chooser = new JFileChooser();
        chooser.setDialogTitle(jar ? text("choose.jar") : text("choose.server"));
        chooser.setFileSelectionMode(jar ? JFileChooser.FILES_ONLY : JFileChooser.DIRECTORIES_ONLY);
        chooser.setFileHidingEnabled(false);
        if (jar) {
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Minecraft server.jar", "jar"));
            chooser.setCurrentDirectory(new java.io.File(System.getProperty("user.home"), "Downloads"));
            if (!field.getText().isBlank()) chooser.setSelectedFile(new java.io.File(field.getText()));
        } else if (!field.getText().isBlank()) {
            chooser.setCurrentDirectory(new java.io.File(field.getText()));
        }
        if (chooser.showDialog(this, jar ? text("choose.file") : text("choose.folder")) == JFileChooser.APPROVE_OPTION)
            field.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    private Path serverDestination() {
        if (serverDir.getText().isBlank()) throw new IllegalArgumentException(text("folder.missing"));
        Path parent = Path.of(serverDir.getText()).toAbsolutePath().normalize();
        if (Files.exists(parent) && !Files.isDirectory(parent))
            throw new IllegalArgumentException(text("folder.invalid"));
        if (serverName.getText().isBlank()) throw new IllegalArgumentException(text("server.missing"));
        return InstallPaths.namedDirectory(parent, serverName.getText().strip(), text("server.name"));
    }

    private void chooseFolder() {
        var chooser = new JFileChooser(folder.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setFileHidingEnabled(false);
        if (chooser.showDialog(this, text("choose.folder")) == JFileChooser.APPROVE_OPTION)
            folder.setText(ClientInstaller.minecraft(chooser.getSelectedFile().toPath()).toString());
    }

    private void updateState() {
        boolean found = false;
        boolean prism = false;
        detection.setToolTipText(null);
        try {
            if (server.isSelected()) {
                Path target = serverDestination();
                if (!serverJar.getText().isBlank() && !Files.isRegularFile(Path.of(serverJar.getText()))) {
                    detection.setText(text("server.invalidJar"));
                } else {
                    detection.setText(text("server.destination", target));
                    detection.setToolTipText(target.toString());
                    found = true;
                }
            } else {
                Path root = ClientInstaller.minecraft(Path.of(folder.getText()));
                prism = PrismInstance.matches(root);
                found = !folder.getText().isBlank() && Files.isRegularFile(ClientInstaller.vanilla(root));
                detection.setText(text(found ? (prism ? "prism.found" : "game.found") : "game.missing"));
                hint.setText(text(prism ? "prism.pack" : "pack.folder", release().packDirectory));
            }
        } catch (InvalidPathException ex) {
            detection.setText(text("path.invalid"));
        } catch (IllegalArgumentException ex) {
            detection.setText(ex.getMessage());
        }
        detection.setForeground(found ? ACCENT_TEXT : ERROR);
        for (var field : List.of(client, server, serverJar, serverDir, serverName, chooseJar, chooseDir,
                folder, releases, versions, name, browse, refresh, legacy, resourcePack)) field.setEnabled(!busy);
        name.setEnabled(!busy && !prism);
        update.setEnabled(!busy && versions.getSelectedItem() != null);
        install.setEnabled(!busy && found && versions.getSelectedItem() != null);
    }

    private void loadVersions() {
        report(0, text("versions.loading"));
        background(Task.VERSIONS, Maven::versions, list -> {
            String previous = (String) versions.getSelectedItem();
            versions.setModel(new DefaultComboBoxModel<>(list.toArray(String[]::new)));
            versions.setSelectedIndex(previous != null && list.contains(previous) ? list.indexOf(previous) : 0);
            report(0, text("versions.loaded", list.size()));
        });
    }

    private void chooseUpdate() {
        boolean dedicated = server.isSelected();
        var chooser = new JFileChooser();
        chooser.setDialogTitle(text(dedicated ? "update.chooseServer" : "update.chooseClient"));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setFileHidingEnabled(false);
        try {
            Path start = dedicated ? Path.of(serverDir.getText())
                    : ClientInstaller.minecraft(Path.of(folder.getText()));
            if (!dedicated) start = PrismInstance.matches(start) ? start.getParent() : start.resolve("versions");
            if (Files.isDirectory(start)) chooser.setCurrentDirectory(start.toFile());
        } catch (InvalidPathException ignored) {
            // The existing installation may be elsewhere.
        }
        if (chooser.showDialog(this, text("choose.folder")) != JFileChooser.APPROVE_OPTION) return;
        Path selected = chooser.getSelectedFile().toPath();
        String target = (String) versions.getSelectedItem();
        report(0, text("update.inspect"));
        background(Task.INSPECT, () -> {
            var job = LoaderUpdate.inspect(selected);
            if (dedicated != (job.side() == FishRuntime.Side.SERVER))
                throw new java.io.IOException(text("update.invalid"));
            job.checkTarget(target);
            return job;
        }, job -> {
            String message = text("update.confirm", job.directory(), job.release(), job.version(), target);
            if (JOptionPane.showConfirmDialog(this, message, text("update.title"),
                    JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
                report(0, text("update.cancelled"));
                return;
            }
            background(Task.UPDATE, () -> {
                job.apply(target, this::publishProgress);
                return job.directory();
            }, path -> JOptionPane.showMessageDialog(this, status.getText() + "\n" + path
                    + (dedicated ? "" : "\n" + text("update.refresh")), text("update.title"),
                    JOptionPane.INFORMATION_MESSAGE));
        });
    }

    private void install() {
        String version = (String) versions.getSelectedItem();
        progress.setValue(0);
        if (server.isSelected()) {
            Optional<Path> local = serverJar.getText().isBlank() ? Optional.empty() : Optional.of(Path.of(serverJar.getText()));
            var job = new ServerInstaller(local, serverDestination(),
                    version, release(), legacy.isSelected(), ClientInstaller.defaultRoot());
            background(Task.INSTALL, () -> job.install(this::publishProgress),
                    path -> JOptionPane.showMessageDialog(this, status.getText() + "\n" + path
                            + "\n" + text("server.next"), text("done"), JOptionPane.INFORMATION_MESSAGE));
        } else {
            var job = new ClientInstaller(ClientInstaller.minecraft(Path.of(folder.getText())),
                    version, release(), name.getText().strip(), legacy.isSelected(), resourcePack.isSelected());
            background(Task.INSTALL, () -> job.install(this::publishProgress),
                    path -> JOptionPane.showMessageDialog(this, status.getText() + "\n" + text(PrismInstance.matches(path) ? "prism.next" : "client.next") + "\n"
                            + path.getFileName(), text("done"), JOptionPane.INFORMATION_MESSAGE));
        }
    }

    private void publishProgress(int n, String message) {
        SwingUtilities.invokeLater(() -> report(n, message));
    }

    private void report(int n, String message) {
        if (n > 0) progress.setIndeterminate(false);
        progress.setValue(Math.max(n, n > 0 ? progress.getValue() : 0));
        status.setForeground(MUTED);
        status.setText(message);
        status.setToolTipText(message);
        log.append(message + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }

    private enum Task { VERSIONS, INSPECT, INSTALL, UPDATE }

    private <T> void background(Task task, Callable<T> work, Consumer<T> success) {
        busy = true;
        languages.setEnabled(task == Task.VERSIONS);
        updateState();
        if (task == Task.INSTALL) install.setText(text("installing"));
        if (task == Task.UPDATE) update.setText(text("update.active"));
        setDefaultCloseOperation(task == Task.INSTALL || task == Task.UPDATE ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
        progress.setIndeterminate(true);
        new SwingWorker<T, Void>() {
            protected T doInBackground() throws Exception { return work.call(); }
            protected void done() {
                if (!isDisplayable()) return;
                busy = false;
                languages.setEnabled(true);
                install.setText(installLabel());
                update.setText(text("update.button"));
                progress.setIndeterminate(false);
                setDefaultCloseOperation(DISPOSE_ON_CLOSE);
                updateState();
                try {
                    success.accept(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    report(0, text("failed") + " · " + cause.getMessage());
                    status.setForeground(ERROR);
                    JOptionPane.showMessageDialog(InstallerFrame.this, cause.getMessage(),
                            text("failed"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}
