import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/** Descarga la música de otro dispositivo a una carpeta del PC (que luego se agrega a las carpetas guardadas). */
public final class DownloadDialog {

    private final Stage stage = new Stage();
    private final Label destLabel = new Label();
    private final Label status = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final Button start = new Button("⬇  Descargar");
    private final Button change = new Button("Cambiar carpeta…");
    private final Button close = new Button("Cancelar");

    private final List<RemoteSources.RemoteTrack> tracks;
    private final Consumer<File> onDone;
    private Path dest;
    private volatile boolean cancelled = false;
    private boolean running = false;

    public static void show(Stage owner, String cssUrl, String deviceName,
                            List<RemoteSources.RemoteTrack> tracks, Path defaultDir, Consumer<File> onDone) {
        new DownloadDialog(owner, cssUrl, deviceName, tracks, defaultDir, onDone);
    }

    private DownloadDialog(Stage owner, String cssUrl, String deviceName,
                           List<RemoteSources.RemoteTrack> tracks, Path defaultDir, Consumer<File> onDone) {
        this.tracks = tracks;
        this.onDone = onDone;
        this.dest = defaultDir;
        if (owner != null && owner.isShowing()) stage.initOwner(owner);
        stage.setTitle("Descargar música a este equipo");
        stage.setAlwaysOnTop(true);

        Label head = new Label("Descargar " + tracks.size() + (tracks.size() == 1 ? " canción" : " canciones")
                + " de «" + deviceName + "»");
        head.setTextFill(Color.web("#E6E1E5"));
        head.setFont(Font.font("System", 16));
        head.setWrapText(true);

        Label info = new Label("Se guardarán en esta carpeta, que se agregará automáticamente a tus carpetas "
                + "de música para que aparezcan en la biblioteca:");
        info.setTextFill(Color.web("#CAC4D0"));
        info.setFont(Font.font(12));
        info.setWrapText(true);

        destLabel.setTextFill(Color.web("#D0BCFF"));
        destLabel.setFont(Font.font(13));
        destLabel.setWrapText(true);
        destLabel.setText(dest.toString());

        change.getStyleClass().add("chip");
        start.getStyleClass().add("chip");
        close.getStyleClass().add("chip");
        change.setOnAction(e -> chooseFolder());
        start.setOnAction(e -> startDownload());
        close.setOnAction(e -> stage.close());

        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(false);
        status.setTextFill(Color.web("#CAC4D0"));
        status.setFont(Font.font(12));
        status.setWrapText(true);
        status.setTextAlignment(TextAlignment.LEFT);

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox buttons = new HBox(10, start, change, sp, close);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(12, head, info, destLabel, buttons, bar, status);
        box.setPadding(new Insets(22));
        box.getStyleClass().add("root-pane");

        Scene sc = new Scene(box, 560, 300);
        sc.getStylesheets().add(cssUrl);
        stage.setScene(sc);
        stage.setOnHidden(e -> cancelled = true);
        stage.show();
    }

    private void chooseFolder() {
        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle("Elige dónde guardar la música");
        Path p = dest;
        while (p != null && !Files.isDirectory(p)) p = p.getParent();
        if (p != null) dc.setInitialDirectory(p.toFile());
        File f = dc.showDialog(stage);
        if (f != null) {
            dest = f.toPath();
            destLabel.setText(dest.toString());
        }
    }

    private void startDownload() {
        if (running) return;
        running = true;
        cancelled = false;
        start.setDisable(true);
        change.setDisable(true);
        close.setText("Detener");
        close.setOnAction(e -> cancelled = true);
        bar.setVisible(true);
        bar.setProgress(0);
        Path target = dest;
        int n = tracks.size();

        Thread t = new Thread(() -> {
            int ok = 0, skipped = 0, failed = 0;
            for (int i = 0; i < n && !cancelled; i++) {
                RemoteSources.RemoteTrack tr = tracks.get(i);
                String base = fileBase(tr);
                int idx = i;
                Platform.runLater(() -> {
                    bar.setProgress((double) idx / n);
                    status.setText("Descargando " + (idx + 1) + " de " + n + " · " + tr.title());
                });
                try {
                    if (existing(target, base)) {
                        skipped++;
                        continue;
                    }
                    RemoteCache.downloadTo(tr.url(), target, base, false, () -> cancelled, null);
                    ok++;
                } catch (CancellationException ce) {
                    break;
                } catch (Exception ex) {
                    failed++;
                }
            }
            int fOk = ok, fSkipped = skipped, fFailed = failed;
            boolean wasCancelled = cancelled;
            Platform.runLater(() -> finish(target, fOk, fSkipped, fFailed, wasCancelled, n));
        }, "descargar-musica");
        t.setDaemon(true);
        t.start();
    }

    private void finish(Path target, int ok, int skipped, int failed, boolean wasCancelled, int n) {
        running = false;
        bar.setProgress(wasCancelled ? bar.getProgress() : 1);
        StringBuilder sb = new StringBuilder(wasCancelled ? "Detenido. " : "Listo. ");
        sb.append(ok).append(" descargadas");
        if (skipped > 0) sb.append(", ").append(skipped).append(" ya estaban");
        if (failed > 0) sb.append(", ").append(failed).append(" con error");
        sb.append(".");
        if (ok + skipped > 0) sb.append(" La carpeta se agregó a tu biblioteca.");
        status.setText(sb.toString());
        close.setText("Cerrar");
        close.setOnAction(e -> stage.close());
        if (ok + skipped > 0) onDone.accept(target.toFile());
    }

    // ---------- Nombres de archivo ----------
    private static String fileBase(RemoteSources.RemoteTrack t) {
        String title = t.title() == null || t.title().isBlank() ? "Pista" : t.title();
        String artist = t.artist();
        String base = artist != null && !artist.isBlank() && !artist.equalsIgnoreCase("Artista desconocido")
                ? artist + " - " + title : title;
        return sanitize(base);
    }

    static String sanitize(String s) {
        String r = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("\\s+", " ").trim();
        if (r.length() > 120) r = r.substring(0, 120).trim();
        while (r.endsWith(".") || r.endsWith(" ")) r = r.substring(0, r.length() - 1);
        return r.isEmpty() ? "Pista" : r;
    }

    private static boolean existing(Path dir, String base) {
        for (String ext : new String[]{".mp3", ".m4a", ".aac", ".wav", ".aiff", ".aif"}) {
            Path p = dir.resolve(base + ext);
            try {
                if (Files.isRegularFile(p) && Files.size(p) > 0) return true;
            } catch (java.io.IOException ignored) {
            }
        }
        return false;
    }
}
