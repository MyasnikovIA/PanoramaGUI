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
import java.nio.file.StandardCopyOption;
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
    private final List<File> fileClipboard = new ArrayList<>();
    private boolean clipboardMove = false;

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
        if (previewPanel != null) previewPanel.clearImage();
        refreshFileList();
    }

    /** Файлы, выделенные в списке (каталоги игнорируются). */
    private List<File> selectedFiles() {
        List<File> out = new ArrayList<>();
        if (fileList == null) return out;
        for (FileItem it : fileList.getSelectedValuesList()) {
            if (it != null && it.file != null && it.file.isFile()) out.add(it.file);
        }
        return out;
    }

    private void deleteSelected() {
        List<File> files = selectedFiles();
        if (files.isEmpty()) return;
        String msg = files.size() == 1
                ? "Удалить файл «" + files.get(0).getName() + "»?"
                : "Удалить выбранные файлы (" + files.size() + ")?";
        int ans = JOptionPane.showConfirmDialog(this, msg,
                "Удаление", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ans != JOptionPane.YES_OPTION) return;

        int done = 0;
        List<String> errors = new ArrayList<>();
        for (File f : files) {
            try {
                Files.delete(f.toPath());
                done++;
            } catch (IOException ex) {
                errors.add(f.getName() + ": " + ex.getMessage());
            }
        }
        if (previewPanel != null) previewPanel.clearImage();
        refreshFileList();
        if (!errors.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Удалено: " + done + ", ошибок: " + errors.size() + "\n"
                            + String.join("\n", errors),
                    "Удаление", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void renameSelected() {
        List<File> files = selectedFiles();
        if (files.size() != 1) return;
        File src = files.get(0);
        String cur = src.getName();
        String newName = (String) JOptionPane.showInputDialog(this,
                "Новое имя файла:", "Переименование",
                JOptionPane.PLAIN_MESSAGE, null, null, cur);
        if (newName == null) return;
        newName = newName.trim();
        if (newName.isEmpty() || newName.equals(cur)) return;
        if (newName.contains("/") || newName.contains("\\")) {
            JOptionPane.showMessageDialog(this, "Имя не должно содержать / и \\",
                    "Переименование", JOptionPane.WARNING_MESSAGE);
            return;
        }
        File dst = new File(src.getParentFile(), newName);
        if (dst.exists() && !dst.equals(src)) {
            int ans = JOptionPane.showConfirmDialog(this,
                    "Файл «" + newName + "» уже существует. Заменить?",
                    "Переименование", JOptionPane.YES_NO_OPTION);
            if (ans != JOptionPane.YES_OPTION) return;
        }
        try {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (previewPanel != null) previewPanel.clearImage();
            refreshFileList();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Не удалось переименовать:\n" + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void copySelected(boolean move) {
        List<File> files = selectedFiles();
        if (files.isEmpty()) return;
        fileClipboard.clear();
        fileClipboard.addAll(files);
        clipboardMove = move;
    }

    private void pasteClipboard() {
        if (fileClipboard.isEmpty()) return;
        File targetDir = currentDir;
        if (targetDir == null || !targetDir.isDirectory()) return;

        int conflicts = 0;
        for (File src : fileClipboard) {
            File dst = new File(targetDir, src.getName());
            if (dst.exists() && !dst.equals(src)) conflicts++;
        }
        boolean overwrite = false;
        if (conflicts > 0) {
            int ans = JOptionPane.showConfirmDialog(this,
                    "В каталоге уже есть " + conflicts + " файл(ов) с такими именами.\nЗаменить?",
                    "Вставка", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (ans == JOptionPane.CANCEL_OPTION || ans == JOptionPane.CLOSED_OPTION) return;
            overwrite = (ans == JOptionPane.YES_OPTION);
        }

        int done = 0, skipped = 0;
        List<String> errors = new ArrayList<>();
        for (File src : new ArrayList<>(fileClipboard)) {
            if (!src.isFile()) continue;
            File dst = new File(targetDir, src.getName());
            if (dst.equals(src)) { skipped++; continue; }
            if (dst.exists() && !overwrite) { skipped++; continue; }
            try {
                if (clipboardMove) {
                    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                done++;
            } catch (IOException ex) {
                errors.add(src.getName() + ": " + ex.getMessage());
            }
        }
        if (clipboardMove) {
            fileClipboard.clear();
            clipboardMove = false;
        }
        if (previewPanel != null) previewPanel.clearImage();
        refreshFileList();

        if (!errors.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Готово: " + done + ", пропущено: " + skipped
                            + ", ошибок: " + errors.size() + "\n" + String.join("\n", errors),
                    "Вставка", JOptionPane.WARNING_MESSAGE);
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
        fileList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        fileList.setCellRenderer(new FileListRenderer());

        fileList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            FileItem item = fileList.getSelectedValue();
            if (item == null) {
                previewPanel.clearImage();
                return;
            }
            if (item.file.isFile()) {
                previewPanel.setImage(item.file);
                if (listener != null) listener.onFileSelected(item.file);
            } else {
                previewPanel.clearImage();
            }
        });

        fileList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int idx = fileList.locationToIndex(e.getPoint());
                    if (idx < 0 || idx >= listModel.size()) return;
                    FileItem item = listModel.get(idx);
                    if (item.file.isDirectory()) {
                        navigateTo(item.file);
                    } else if (item.file.isFile() && listener != null) {
                        listener.onFileActivated(item.file);
                    }
                }
            }
        });

        // Контекстное меню: переименование, удаление, копирование/перемещение/вставка, склейка
        fileList.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { maybeShowPopup(e); }
            @Override public void mouseReleased(MouseEvent e) { maybeShowPopup(e); }

            private void maybeShowPopup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int idx = fileList.locationToIndex(e.getPoint());
                if (idx >= 0 && !fileList.isSelectedIndex(idx)) {
                    fileList.setSelectedIndex(idx);
                }
                List<File> files = selectedFiles();

                JPopupMenu menu = new JPopupMenu();

                JMenuItem renameItem = new JMenuItem("Переименовать…");
                renameItem.setEnabled(files.size() == 1);
                renameItem.addActionListener(ev -> renameSelected());
                menu.add(renameItem);

                JMenuItem deleteItem = new JMenuItem(files.size() > 1
                        ? "Удалить файлы (" + files.size() + ")" : "Удалить файл");
                deleteItem.setEnabled(!files.isEmpty());
                deleteItem.addActionListener(ev -> deleteSelected());
                menu.add(deleteItem);

                menu.addSeparator();

                JMenuItem copyItem = new JMenuItem("Копировать");
                copyItem.setEnabled(!files.isEmpty());
                copyItem.addActionListener(ev -> copySelected(false));
                menu.add(copyItem);

                JMenuItem moveItem = new JMenuItem("Переместить");
                moveItem.setEnabled(!files.isEmpty());
                moveItem.addActionListener(ev -> copySelected(true));
                menu.add(moveItem);

                JMenuItem pasteItem = new JMenuItem(clipboardMove
                        ? "Вставить (переместить)" : "Вставить");
                pasteItem.setEnabled(!fileClipboard.isEmpty());
                pasteItem.addActionListener(ev -> pasteClipboard());
                menu.add(pasteItem);

                menu.addSeparator();

                JMenuItem stitchItem = new JMenuItem("Склеить панораму (2 объектива)…");
                stitchItem.setEnabled(files.size() == 1 && isImageFile(files.get(0)));
                stitchItem.addActionListener(ev -> {
                    if (files.size() == 1) openStitchDialog(files.get(0));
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
