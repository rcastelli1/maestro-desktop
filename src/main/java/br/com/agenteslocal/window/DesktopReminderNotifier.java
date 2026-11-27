package br.com.agenteslocal.window;

import javafx.application.Platform;

import javax.imageio.ImageIO;
import java.awt.AWTException;
import java.awt.EventQueue;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.io.IOException;
import java.io.InputStream;

/** Shows card reminders through the Windows notification area. */
public final class DesktopReminderNotifier implements AutoCloseable {
    private final Runnable openMaestro;
    private TrayIcon icon;
    private boolean unavailable;

    public DesktopReminderNotifier(Runnable openMaestro) {
        this.openMaestro = openMaestro;
    }

    public void show(String cardTitle, String message) {
        EventQueue.invokeLater(() -> {
            if (!ensureIcon()) return;
            icon.displayMessage(shorten(cardTitle, 64), shorten(message, 240), TrayIcon.MessageType.INFO);
        });
    }

    private boolean ensureIcon() {
        if (unavailable) return false;
        if (icon != null) return true;
        if (!SystemTray.isSupported()) {
            unavailable = true;
            return false;
        }
        try (InputStream image = getClass().getResourceAsStream("/brand/maestro-icon.png")) {
            if (image == null) throw new IOException("Ícone do Maestro não encontrado.");
            icon = new TrayIcon(ImageIO.read(image), "Maestro");
            icon.setImageAutoSize(true);
            icon.addActionListener(event -> Platform.runLater(openMaestro));
            SystemTray.getSystemTray().add(icon);
            return true;
        } catch (IOException | AWTException | RuntimeException failure) {
            icon = null;
            unavailable = true;
            System.err.println("Maestro: notificações do sistema indisponíveis: " + failure.getMessage());
            return false;
        }
    }

    private String shorten(String value, int limit) {
        String normalized = value == null ? "" : value.strip();
        return normalized.length() <= limit ? normalized : normalized.substring(0, limit - 1) + "…";
    }

    @Override public void close() {
        EventQueue.invokeLater(() -> {
            if (icon != null && SystemTray.isSupported()) SystemTray.getSystemTray().remove(icon);
            icon = null;
        });
    }
}
