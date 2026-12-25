package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileSystemView;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Панель навигации по файловой системе (одна панель со списком файлов/каталогов).
 *
 * Состав:
 *   ┌────────────────────────────────────────────────────────────┐
 *   │ ↑  ↻  ⚙   [текущий путь: E:\...\img\Tailand_2024]          │
 *   ├────────────────────────────────────────────────────────────┤
 *   │  Фильтр: [____________]                                    │
 *   │  ┌──────────────────────────────────────────────────────┐  │
 *   │  │ ..  (в корне диска — список других дисков)           │  │
 *   │  │ Phuket/                                              │  │
 *   │  │ PIC_20240604_174759.jpg                              │  │
 *   │  │ ...                                                  │  │
 *   │  └──────────────────────────────────────────────────────┘  │
 *   │  ┌──────────────────────────────────────────────────────┐  │
 *   │  │      ImagePreviewPanel (превью)                      │  │
 *   │  └──────────────────────────────────────────────────────┘  │
 *   └───────────────┴────────────────────────────────────────────┘
 *
 * События (Listener):
 *   onFileSelected(File)  — одиночный выбор файла (для превью);
 *   onFileActivated(File) — двойной клик по файлу (открыть панораму).
 */
public class FileBrowserPanel extends JPanel {

    public interface Listener {
        void onFileSelected(File file);
        void onFileActivated(File file);
    }

    // ---- Настройки ----
    private final AppSettings settings = AppSettings.get();

    // ---- UI ----
    private JTextField pathField;
    private JTextField filterField;
    private DefaultListModel<FileItem> listModel;
    private JList<FileItem> fileList;
    private ImagePreviewPanel previewPanel;

    // ---- Состояние ----
    private File currentDir;
    private Listener listener;

    public FileBrowserPanel() {
        initUI();

        // Запускаемся в последнем каталоге (или в home)
        String last = settings.lastBrowserDir;
        File start = (last != null && !last.isEmpty()) ? new File(last) : null;
        if (start == null || !start.exists() || !start.isDirectory()) {
            start = new File(System.getProperty("user.home"));
        }
        navigateTo(start);
    }

    public void setListener(Listener l) { this.listener = l; }

    /** Текущий каталог (для внешних потребителей). */
    public File getCurrentDir() { return currentDir; }

    /** Перечитать текущий каталог (например, после склейки/удаления). */
    public void reloadCurrent() {
        if (fileList != null) fileList.clearSelection();
        if (previewPanel != null) previewPanel.setImage(null);
        refreshFileList();
    }

    private void deleteFile(File file) {
        if (file == null || !file.isFile()) return;
        int ans = JOptionPane.showConfirmDialog(this,
                "Удалить файл «" + file.getName() + "»?",
                "Удаление файла", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ans != JOptionPane.YES_OPTION) return;
        try {
            Files.delete(file.toPath());
            if (previewPanel != null) previewPanel.setImage(null);
            refreshFileList();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Не удалось удалить файл:\n" + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openStitchDialog(File file) {
        StitchDialog dlg = new StitchDialog(
                SwingUtilities.getWindowAncestor(this), file, this::reloadCurrent);
        dlg.setVisible(true);
    }

    // =====================================================================
    // UI
    // =====================================================================

    private void initUI() {
        setLayout(new BorderLayout());

        add(buildNavigationBar(), BorderLayout.NORTH);
        add(buildFileListPanel(), BorderLayout.CENTER);
    }

    private JPanel buildNavigationBar() {
        JPanel bar = new JPanel(new BorderLayout(4, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        JButton upBtn = new JButton("↑");
        upBtn.setToolTipText("На уровень вверх");
        upBtn.addActionListener(e -> navigateUp());

        JButton refreshBtn = new JButton("↻");
        refreshBtn.setToolTipText("Обновить");
        refreshBtn.addActionListener(e -> refreshFileList());

        JButton settingsBtn = new JButton("⚙");
        settingsBtn.setToolTipText("Настройки привязки URL ↔ локальный путь");
        settingsBtn.addActionListener(e -> openSettingsDialog());

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        left.add(upBtn);
        left.add(refreshBtn);
        left.add(settingsBtn);

        pathField = new JTextField();
        pathField.setEditable(false);
        pathField.setBackground(new Color(245, 245, 245));

        bar.add(left, BorderLayout.WEST);
        bar.add(pathField, BorderLayout.CENTER);
        return bar;
    }

    private JComponent buildFileListPanel() {
        JPanel panel = new JPanel(new BorderLayout(2, 2));

        // Фильтр
        JPanel filterRow = new JPanel(new BorderLayout(4, 0));
        filterRow.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        filterRow.add(new JLabel("Фильтр:"), BorderLayout.WEST);
        filterField = new JTextField();
        filterField.setToolTipText("Например: *.jpg  или  PIC,  или  jpg,png");
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refreshFileList(); }
            @Override public void removeUpdate(DocumentEvent e) { refreshFileList(); }
            @Override public void changedUpdate(DocumentEvent e) { refreshFileList(); }
        });
        filterRow.add(filterField, BorderLayout.CENTER);
        panel.add(filterRow, BorderLayout.NORTH);

        // Список
        listModel = new DefaultListModel<>();
        fileList = new JList<>(listModel);
        fileList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        fileList.setCellRenderer(new FileListRenderer());

        fileList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            FileItem item = fileList.getSelectedValue();
            if (item == null) {
                previewPanel.setImage(null);
                return;
            }
            if (item.file.isFile()) {
                previewPanel.setImage(item.file);
                if (listener != null) listener.onFileSelected(item.file);
            } else {
                previewPanel.setImage(null);
            }
        });

        fileList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    FileItem item = fileList.getSelectedValue();
                    if (item == null) return;
                    if (item.file.isDirectory()) {
                        navigateTo(item.file);
                    } else if (item.file.isFile() && listener != null) {
                        listener.onFileActivated(item.file);
                    }
                }
            }
        });

        // Контекстное меню: удаление файла и склейка панорамы
        fileList.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { maybeShowPopup(e); }
            @Override public void mouseReleased(MouseEvent e) { maybeShowPopup(e); }

            private void maybeShowPopup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int idx = fileList.locationToIndex(e.getPoint());
                if (idx >= 0) fileList.setSelectedIndex(idx);
                FileItem item = fileList.getSelectedValue();

                JPopupMenu menu = new JPopupMenu();

                JMenuItem deleteItem = new JMenuItem("Удалить файл");
                deleteItem.setEnabled(item != null && item.file.isFile());
                deleteItem.addActionListener(ev -> {
                    if (item != null) deleteFile(item.file);
                });
                menu.add(deleteItem);

                JMenuItem stitchItem = new JMenuItem("Склеить панораму (2 объектива)…");
                stitchItem.setEnabled(item != null && item.file.isFile() && isImageFile(item.file));
                stitchItem.addActionListener(ev -> {
                    if (item != null) openStitchDialog(item.file);
                });
                menu.add(stitchItem);

                menu.show(fileList, e.getX(), e.getY());
            }
        });

        JScrollPane listScroll = new JScrollPane(fileList);

        previewPanel = new ImagePreviewPanel();

        JSplitPane inner = new JSplitPane(JSplitPane.VERTICAL_SPLIT, listScroll, previewPanel);
        inner.setResizeWeight(0.72);
        inner.setDividerLocation(320);

        panel.add(inner, BorderLayout.CENTER);
        return panel;
    }

    // =====================================================================
    // Навигация
    // =====================================================================

    public void navigateTo(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            // Выбранный диск/каталог не отвечает: не запоминаем его,
            // а сбрасываемся на каталог по умолчанию.
            File fallback = new File(System.getProperty("user.home"));
            if (fallback.exists() && fallback.isDirectory()) {
                setCurrentDir(fallback);
            }
            return;
        }
        setCurrentDir(dir);
    }

    private void setCurrentDir(File dir) {
        currentDir = dir;
        pathField.setText(dir.getAbsolutePath());
        settings.lastBrowserDir = dir.getAbsolutePath();
        settings.save();
        refreshFileList();
    }

    private void navigateUp() {
        if (currentDir == null) return;
        File parent = currentDir.getParentFile();
        if (parent != null) {
            navigateTo(parent);
        }
    }

    private void refreshFileList() {
        if (currentDir == null) return;
        listModel.clear();

        File parent = currentDir.getParentFile();
        if (parent != null) {
            listModel.addElement(new FileItem(parent, "..", true));
        } else {
            // Корень диска: предлагаем переключиться на другие диски.
            addDriveItems();
        }

        File[] children = currentDir.listFiles();
        if (children == null) return;

        String filter = filterField.getText();
        List<File> dirs = new ArrayList<>();
        List<File> files = new ArrayList<>();
        for (File f : children) {
            if (f.isHidden()) continue;
            if (f.isDirectory()) {
                if (matchesFilter(f, filter)) dirs.add(f);
            } else if (isImageFile(f)) {
                // Показываем только изображения
                if (matchesFilter(f, filter)) files.add(f);
            }
        }
        Comparator<File> cmp = Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER);
        dirs.sort(cmp);
        files.sort(cmp);

        for (File d : dirs)  listModel.addElement(new FileItem(d, d.getName(), false));
        for (File f : files) listModel.addElement(new FileItem(f, f.getName(), false));
    }

    /** true, если файл — изображение (по расширению). */
    private static boolean isImageFile(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".bmp") || n.endsWith(".gif") || n.endsWith(".webp");
    }

    /** Добавляет в список записи для переключения на другие диски. */
    private void addDriveItems() {
        for (File root : File.listRoots()) {
            if (root == null || root.equals(currentDir)) continue;
            listModel.addElement(new FileItem(root, root.getPath(), false));
        }
    }

    /**
     * Простой фильтр по имени файла:
     *   "*.jpg"        → оканчивается на ".jpg"
     *   "jpg,png"      → содержит "jpg" или "png"
     *   "PIC_2024"     → содержит подстроку (без учёта регистра)
     *   ""             → пропускает всё
     * Для каталогов: если фильтр задан и не подходит имя каталога —
     * каталог всё равно показывается (нужно, чтобы можно было зайти внутрь).
     */
    private boolean matchesFilter(File f, String filter) {
        if (filter == null || filter.trim().isEmpty()) return true;
        String fl = filter.trim().toLowerCase();
        String name = f.getName().toLowerCase();

        if (f.isDirectory()) return true; // каталоги не фильтруем

        // Список через запятую
        if (fl.contains(",")) {
            for (String part : fl.split(",")) {
                part = part.trim();
                if (part.isEmpty()) continue;
                if (part.startsWith("*")) {
                    if (name.endsWith(part.substring(1))) return true;
                } else if (name.contains(part)) {
                    return true;
                }
            }
            return false;
        }

        if (fl.startsWith("*")) return name.endsWith(fl.substring(1));
        return name.contains(fl);
    }

    // =====================================================================
    // Диалог настроек
    // =====================================================================

    private void openSettingsDialog() {
        SettingsDialog dlg = new SettingsDialog(SwingUtilities.getWindowAncestor(this));
        dlg.setVisible(true);
    }

    // =====================================================================
    // Вспомогательные классы
    // =====================================================================

    /** Обёртка над File с «красивым» именем и флагом «..». */
    static class FileItem {
        final File file;
        final String displayName;
        final boolean isParent;
        FileItem(File file, String displayName, boolean isParent) {
            this.file = file;
            this.displayName = displayName;
            this.isParent = isParent;
        }
    }

    /** Рендерер списка файлов. */
    static class FileListRenderer extends DefaultListCellRenderer {
        private final FileSystemView fsv = FileSystemView.getFileSystemView();

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof FileItem) {
                FileItem item = (FileItem) value;
                setText(item.displayName);
                if (!item.isParent) {
                    try { setIcon(fsv.getSystemIcon(item.file)); } catch (Exception ignored) {}
                } else {
                    setIcon(UIManager.getIcon("FileView.upFolderIcon"));
                }
            }
            return this;
        }
    }
}
