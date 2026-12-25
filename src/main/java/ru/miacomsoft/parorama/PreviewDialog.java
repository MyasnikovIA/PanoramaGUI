package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.net.URI;

/**
 * Модальное окно предпросмотра целевой панорамы — аналог viewer_preview.html.
 *
 * Логика:
 *  - Загружает панораму из URL (http(s)://...) или локального файла
 *  - Показывает координаты центра/курсора
 *  - Двойной клик → фиксирует текущее направление камеры (pitch, yaw)
 *    как targetPitch / targetYaw и закрывает окно
 *  - Кнопка «Отмена» / Esc → закрывает без изменений
 *
 * Использование из HotSpotDialog:
 *   PreviewDialog pd = new PreviewDialog(owner, url, initPitch, initYaw);
 *   pd.setVisible(true);
 *   if (pd.isConfirmed()) {
 *       targetPitch = pd.getSelectedPitch();
 *       targetYaw   = pd.getSelectedYaw();
 *   }
 */
public class PreviewDialog extends JDialog {

    private final String url;

    private PanoramaViewer viewer;
    private JLabel infoLabel;
    private JButton confirmBtn;
    private JButton cancelBtn;

    // Результат
    private boolean confirmed = false;
    private double selectedPitch;
    private double selectedYaw;

    public PreviewDialog(Frame owner, String url, double initPitch, double initYaw) {
        super(owner, "Предпросмотр панорамы", true);
        this.url = url == null ? "" : url.trim();
        this.selectedPitch = initPitch;
        this.selectedYaw = initYaw;

        initUI(initPitch, initYaw);
        loadPanoramaAsync();

        setSize(960, 620);
        setLocationRelativeTo(owner);
    }

    // =====================================================================
    // UI
    // =====================================================================

    private void initUI(double initPitch, double initYaw) {
        JPanel root = new JPanel(new BorderLayout());
        setContentPane(root);

        // ---- Панорама ----
        viewer = new PanoramaViewer();
        viewer.setListener(new PanoramaViewer.Listener() {
            @Override
            public void onDoubleClick(double pitch, double yaw, int sx, int sy) {
                // Двойной клик = зафиксировать направление камеры
                selectedPitch = viewer.getPitch();
                selectedYaw = viewer.getYaw();
                confirmed = true;
                dispose();
            }

            @Override
            public void onHotSpotClick(HotSpot hs) { /* игнорируем */ }

            @Override
            public void onHotSpotContextMenu(HotSpot hs, double p, double y, int sx, int sy) { /* игнорируем */ }

            @Override
            public void onSceneContextMenu(double p, double y, int sx, int sy) { /* игнорируем */ }

            @Override
            public void onViewChanged() {
                updateInfo();
            }
        });

        root.add(viewer, BorderLayout.CENTER);

        // ---- Верхняя строка с URL ----
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setBorder(new EmptyBorder(6, 8, 6, 8));
        top.add(new JLabel("URL панорамы:"), BorderLayout.WEST);
        JTextField urlField = new JTextField(this.url);
        urlField.setEditable(false);
        top.add(urlField, BorderLayout.CENTER);
        root.add(top, BorderLayout.NORTH);

        // ---- Нижняя панель: инфо + кнопки ----
        JPanel bottom = new JPanel(new BorderLayout(6, 0));
        bottom.setBorder(new EmptyBorder(6, 8, 6, 8));

        infoLabel = new JLabel();
        infoLabel.setForeground(new Color(60, 60, 60));
        bottom.add(infoLabel, BorderLayout.WEST);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JLabel hint = new JLabel("Двойной клик — выбрать направление");
        hint.setForeground(new Color(0, 120, 0));
        hint.setFont(hint.getFont().deriveFont(Font.ITALIC, 11f));
        confirmBtn = new JButton("Выбрать текущее направление");
        confirmBtn.setEnabled(false); // активируется после загрузки
        cancelBtn = new JButton("Отмена");
        btns.add(hint);
        btns.add(confirmBtn);
        btns.add(cancelBtn);

        bottom.add(btns, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);

        // ---- Слушатели ----
        confirmBtn.addActionListener(e -> {
            // Подтверждает ТЕКУЩЕЕ направление камеры
            selectedPitch = viewer.getPitch();
            selectedYaw = viewer.getYaw();
            confirmed = true;
            dispose();
        });

        cancelBtn.addActionListener(e -> dispose());

        // Esc = отмена
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        // Enter = подтвердить (если загружено)
        getRootPane().registerKeyboardAction(
                (ActionEvent e) -> {
                    if (confirmBtn.isEnabled()) confirmBtn.doClick();
                },
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        updateInfo();
    }

    // =====================================================================
    // Загрузка панорамы
    // =====================================================================

    private void loadPanoramaAsync() {
        SwingWorker<Object, Void> worker = new SwingWorker<>() {
            @Override
            protected Object doInBackground() {
                try {
                    if (isHttpUrl(url)) {
                        viewer.loadPanoramaFromUrl(url);
                    } else {
                        File f = new File(url);
                        if (!f.exists() && !f.isAbsolute()) {
                            // Пробуем относительно текущего рабочего каталога
                            f = new File(System.getProperty("user.dir"), url);
                        }
                        if (!f.exists()) {
                            throw new java.io.FileNotFoundException("Файл не найден: " + url);
                        }
                        viewer.loadPanorama(f);
                    }
                    return null;
                } catch (Exception ex) {
                    return ex;
                }
            }

            @Override
            protected void done() {
                Object res;
                try {
                    res = super.get();
                } catch (Exception ex) {
                    res = ex;
                }

                if (res instanceof Exception) {
                    Exception ex = (Exception) res;
                    showError("Не удалось загрузить панораму:\n" + ex.getMessage());
                    confirmBtn.setEnabled(false);
                    return;
                }

                // Устанавливаем начальное направление
                viewer.setView(selectedYaw, selectedPitch, 100.0);
                confirmBtn.setEnabled(true);
                updateInfo();
            }
        };
        worker.execute();
    }

    private void showError(String message) {
        JLabel err = new JLabel(
                "<html><div style='padding:10px;color:#b00'>"
                        + message.replace("\n", "<br>")
                        + "</div></html>",
                SwingConstants.CENTER);
        viewer.removeAll();
        viewer.setLayout(new BorderLayout());
        viewer.add(err, BorderLayout.CENTER);
        viewer.revalidate();
        viewer.repaint();
    }

    // =====================================================================
    // Информация о координатах
    // =====================================================================

    private void updateInfo() {
        if (infoLabel == null || viewer == null) return;
        infoLabel.setText(String.format(
                "Yaw: %.2f°   Pitch: %.2f°   HFOV: %.1f°",
                viewer.getYaw(), viewer.getPitch(), viewer.getHfov()));
    }

    // =====================================================================
    // Публичный API для HotSpotDialog
    // =====================================================================

    /** true, если пользователь подтвердил выбор направления (двойной клик или кнопка). */
    public boolean isConfirmed() { return confirmed; }

    /** Направление (pitch), зафиксированное пользователем. */
    public double getSelectedPitch() { return selectedPitch; }

    /** Направление (yaw), зафиксированное пользователем. */
    public double getSelectedYaw() { return selectedYaw; }

    // =====================================================================
    // Утилиты
    // =====================================================================

    private static boolean isHttpUrl(String s) {
        if (s == null) return false;
        try {
            URI u = URI.create(s);
            String scheme = u.getScheme();
            return scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (Exception e) {
            return false;
        }
    }
}