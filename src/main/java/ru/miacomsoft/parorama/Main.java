package ru.miacomsoft.parorama;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Точка входа Java GUI-приложения редактора панорам.
 * Полный аналог веб-приложения edit.html.
 */
public class Main {
    public static void main(String[] args) {
        // Установить системный Look & Feel для более нативного вида
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Используем L&F по умолчанию
        }

        SwingUtilities.invokeLater(() -> {
            PanoramaApp app = new PanoramaApp();
            app.setVisible(true);
        });
    }
}