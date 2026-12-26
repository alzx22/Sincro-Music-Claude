import java.awt.AWTException;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.geom.Ellipse2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Icono en la bandeja del sistema (zona de notificaciones) con controles de
 * reproducción. No usa clases de JavaFX; las acciones se pasan como Runnable.
 */
public class TrayManager {

    private final Runnable onPrev, onPlayPause, onNext, onShow, onExit, onClick;
    private final MenuItem nowPlaying = new MenuItem("Nada en reproducción");
    private final MenuItem playPause = new MenuItem("Reproducir");
    private TrayIcon icon;
    private volatile boolean installed = false;
    private String tooltip = "Reproductor";

    public TrayManager(Runnable onPrev, Runnable onPlayPause, Runnable onNext,
                       Runnable onShow, Runnable onExit, Runnable onClick) {
        this.onPrev = onPrev;
        this.onPlayPause = onPlayPause;
        this.onNext = onNext;
        this.onShow = onShow;
        this.onExit = onExit;
        this.onClick = onClick;
    }

    public static boolean supported() {
        return SystemTray.isSupported();
    }

    /** true solo si el icono quedó realmente puesto en la bandeja. */
    public boolean isInstalled() {
        return installed;
    }

    public void install() {
        EventQueue.invokeLater(() -> {
            PopupMenu menu = new PopupMenu();
            nowPlaying.setEnabled(false);
            menu.add(nowPlaying);
            menu.addSeparator();
            menu.add(item("Anterior", onPrev));
            playPause.addActionListener(e -> onPlayPause.run());
            menu.add(playPause);
            menu.add(item("Siguiente", onNext));
            menu.addSeparator();
            menu.add(item("Mostrar reproductor", onShow));
            menu.add(item("Salir", onExit));

            icon = new TrayIcon(createImage(), tooltip, menu);
            icon.setImageAutoSize(true);
            // Clic izquierdo = mini reproductor; clic derecho = menú de texto
            icon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) onClick.run();
                }
            });
            try {
                SystemTray.getSystemTray().add(icon);
                installed = true;
            } catch (AWTException ex) {
                icon = null;
            }
        });
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem mi = new MenuItem(text);
        mi.addActionListener(e -> action.run());
        return mi;
    }

    /** Muestra el título de la canción en el menú y en el texto del icono. */
    public void setTrack(String text) {
        EventQueue.invokeLater(() -> {
            String t = (text == null || text.isBlank()) ? "Nada en reproducción" : text;
            nowPlaying.setLabel(cut(t, 60));
            tooltip = cut(t, 120);
            if (icon != null) icon.setToolTip(tooltip);
        });
    }

    public void setPlaying(boolean playing) {
        EventQueue.invokeLater(() -> playPause.setLabel(playing ? "Pausar" : "Reproducir"));
    }

    /** Globo de aviso de Windows. */
    public void notifyUser(String title, String message) {
        EventQueue.invokeLater(() -> {
            if (icon != null) icon.displayMessage(title, message, TrayIcon.MessageType.INFO);
        });
    }

    public void remove() {
        if (icon != null) {
            SystemTray.getSystemTray().remove(icon);
            icon = null;
            installed = false;
        }
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static BufferedImage createImage() {
        int n = 64;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(0x6750A4), n, n, new Color(0x7D5260)));
        g.fill(new RoundRectangle2D.Float(2, 2, 60, 60, 22, 22));
        g.setColor(new Color(0xEADDFF));
        g.fill(new Ellipse2D.Float(14, 38, 20, 14));
        g.fillRect(30, 12, 5, 34);
        g.fillPolygon(new int[]{35, 50, 50, 35}, new int[]{12, 22, 32, 24}, 4);
        g.dispose();
        return img;
    }
}
