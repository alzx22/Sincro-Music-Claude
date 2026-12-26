import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Ventana para buscar dispositivos de la red (teléfono, NAS...), explorar su música
 * e importarla al reproductor. La música se reproduce por la red, sin copiarla.
 */
public final class RemoteDialog {

    private final Stage stage = new Stage();
    private final BiConsumer<RemoteSources.Source, List<RemoteSources.RemoteTrack>> onImport;
    private final BiConsumer<String, List<RemoteSources.RemoteTrack>> onDownload;

    private final ListView<RemoteSources.Device> deviceList = new ListView<>();
    private final ListView<RemoteSources.Entry> entryList = new ListView<>();
    private final Label pathLabel = new Label("");
    private final Label status = new Label("");
    private final Button searchBtn = new Button("🔍 Buscar dispositivos");
    private final Button upBtn = new Button("⬆ Subir");
    private final Button importBtn = new Button("Importar esta carpeta");
    private final Button downloadBtn = new Button("⬇ Descargar a mi PC");
    private final Button cancelBtn = new Button("Cancelar");
    private final ProgressBar busy = new ProgressBar(-1);
    private final TextField manual = new TextField();

    private final Deque<String[]> path = new ArrayDeque<>(); // pila: {id, título}
    private RemoteSources.Provider provider;
    private volatile boolean cancelled = false;
    private boolean importing = false;

    public static void show(Stage owner, String cssUrl,
                            BiConsumer<RemoteSources.Source, List<RemoteSources.RemoteTrack>> onImport,
                            BiConsumer<String, List<RemoteSources.RemoteTrack>> onDownload) {
        new RemoteDialog(owner, cssUrl, onImport, onDownload);
    }

    private RemoteDialog(Stage owner, String cssUrl,
                         BiConsumer<RemoteSources.Source, List<RemoteSources.RemoteTrack>> onImport,
                         BiConsumer<String, List<RemoteSources.RemoteTrack>> onDownload) {
        this.onImport = onImport;
        this.onDownload = onDownload;
        if (owner != null && owner.isShowing()) stage.initOwner(owner);
        stage.setTitle("Dispositivos en la red");

        Label info = label("Conecta tu teléfono a la misma red Wi-Fi y activa en él un servidor multimedia "
                + "(DLNA/UPnP) o un servidor HTTP con tu carpeta de música. Las canciones se reproducen "
                + "por la red, sin copiarlas al PC.", "#CAC4D0", 12);
        info.setWrapText(true);

        for (Button b : List.of(searchBtn, upBtn, importBtn, downloadBtn, cancelBtn)) b.getStyleClass().add("chip");
        Button connect = new Button("Conectar");
        connect.getStyleClass().add("chip");
        busy.setPrefWidth(110);
        busy.setVisible(false);
        cancelBtn.setVisible(false);
        upBtn.setDisable(true);
        importBtn.setDisable(true);
        downloadBtn.setDisable(true);

        // --- Dispositivos ---
        searchBtn.setOnAction(e -> search());
        Region sp1 = new Region();
        HBox.setHgrow(sp1, Priority.ALWAYS);
        HBox searchRow = new HBox(10, searchBtn, busy, sp1);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        deviceList.setPrefHeight(110);
        deviceList.setMinHeight(90);
        deviceList.setPlaceholder(label("Pulsa «Buscar dispositivos»", "#938F99", 12));
        deviceList.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(RemoteSources.Device d, boolean empty) {
                super.updateItem(d, empty);
                setText(empty || d == null ? null : "📱  " + d.name + "   (" + d.ip + ")");
            }
        });
        deviceList.setOnMouseClicked(e -> {
            RemoteSources.Device d = deviceList.getSelectionModel().getSelectedItem();
            if (d != null) openProvider(RemoteSources.upnp(d));
        });

        // --- Conexión manual ---
        manual.setPromptText("O escribe la dirección de un servidor HTTP, p. ej. 192.168.1.50:8080");
        HBox.setHgrow(manual, Priority.ALWAYS);
        connect.setOnAction(e -> connectManual());
        manual.setOnAction(e -> connectManual());
        HBox manualRow = new HBox(10, manual, connect);
        manualRow.setAlignment(Pos.CENTER_LEFT);

        // --- Explorador ---
        upBtn.setOnAction(e -> {
            if (path.size() > 1) {
                path.pop();
                load();
            }
        });
        pathLabel.setTextFill(Color.web("#E6E1E5"));
        pathLabel.setFont(Font.font(13));
        HBox.setHgrow(pathLabel, Priority.ALWAYS);
        pathLabel.setMaxWidth(Double.MAX_VALUE);
        HBox pathRow = new HBox(10, upBtn, pathLabel);
        pathRow.setAlignment(Pos.CENTER_LEFT);

        entryList.setPlaceholder(label("Elige un dispositivo para ver su música", "#938F99", 12));
        entryList.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(RemoteSources.Entry en, boolean empty) {
                super.updateItem(en, empty);
                if (empty || en == null) {
                    setText(null);
                } else if (en.container()) {
                    setText("📁  " + en.title());
                } else {
                    String ar = en.track().artist();
                    setText("♪  " + en.title() + (ar == null || ar.isBlank() ? "" : "   —   " + ar));
                }
            }
        });
        entryList.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                RemoteSources.Entry en = entryList.getSelectionModel().getSelectedItem();
                if (en != null && en.container()) {
                    path.push(new String[]{en.id(), en.title()});
                    load();
                }
            }
        });
        VBox.setVgrow(entryList, Priority.ALWAYS);

        // --- Importar ---
        importBtn.setOnAction(e -> importFolder(false));
        downloadBtn.setOnAction(e -> importFolder(true));
        cancelBtn.setOnAction(e -> cancelled = true);
        status.setTextFill(Color.web("#D0BCFF"));
        status.setFont(Font.font(12));
        status.setWrapText(true);
        HBox.setHgrow(status, Priority.ALWAYS);
        status.setMaxWidth(Double.MAX_VALUE);
        Button close = new Button("Cerrar");
        close.getStyleClass().add("chip");
        close.setOnAction(e -> stage.close());
        HBox bottom = new HBox(10, importBtn, downloadBtn, cancelBtn, status, close);
        bottom.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10, info, searchRow, deviceList, manualRow, pathRow, entryList, bottom);
        box.setPadding(new Insets(20));
        box.getStyleClass().add("root-pane");

        Scene sc = new Scene(box, 760, 680);
        sc.getStylesheets().add(cssUrl);
        stage.setScene(sc);
        stage.setOnHidden(e -> cancelled = true);
        stage.show();
    }

    // ---------- Acciones ----------
    private void search() {
        setBusy(true, "Buscando dispositivos en la red…");
        Thread t = new Thread(() -> {
            List<RemoteSources.Device> found = RemoteSources.discover(4000);
            Platform.runLater(() -> {
                deviceList.getItems().setAll(found);
                setBusy(false, found.isEmpty()
                        ? "No se encontró ningún dispositivo. Revisa que el servidor esté activo en el teléfono, "
                        + "que ambos estén en la misma red Wi-Fi y que el firewall de Windows permita la app en redes privadas."
                        : found.size() + (found.size() == 1 ? " dispositivo encontrado." : " dispositivos encontrados.")
                        + " Haz clic en uno para explorarlo.");
            });
        }, "buscar-dispositivos");
        t.setDaemon(true);
        t.start();
    }

    private void connectManual() {
        String text = manual.getText() == null ? "" : manual.getText().trim();
        if (text.isEmpty()) return;
        try {
            deviceList.getSelectionModel().clearSelection();
            openProvider(RemoteSources.http(text));
        } catch (RuntimeException ex) {
            status.setText("Dirección no válida");
        }
    }

    private void openProvider(RemoteSources.Provider p) {
        provider = p;
        path.clear();
        path.push(new String[]{p.rootId(), p.name()});
        load();
    }

    private void load() {
        RemoteSources.Provider p = provider;
        String[] top = path.peek();
        if (p == null || top == null) return;
        setBusy(true, "Cargando…");
        entryList.getItems().clear();
        importBtn.setDisable(true);
        downloadBtn.setDisable(true);
        upBtn.setDisable(path.size() <= 1);
        updatePath();
        Thread t = new Thread(() -> {
            try {
                List<RemoteSources.Entry> es = p.list(top[0]);
                Platform.runLater(() -> {
                    if (p != provider) return;
                    entryList.getItems().setAll(es);
                    importBtn.setDisable(false);
                    downloadBtn.setDisable(false);
                    setBusy(false, (es.isEmpty() ? "Carpeta vacía" : es.size() + " elementos") + skippedText(p));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> setBusy(false, "No se pudo leer: " + msg(ex)));
            }
        }, "explorar-dispositivo");
        t.setDaemon(true);
        t.start();
    }

    private void importFolder(boolean download) {
        RemoteSources.Provider p = provider;
        String[] top = path.peek();
        if (p == null || top == null || importing) return;
        importing = true;
        cancelled = false;
        importBtn.setDisable(true);
        downloadBtn.setDisable(true);
        cancelBtn.setVisible(true);
        setBusy(true, "Leyendo canciones…");
        List<RemoteSources.RemoteTrack> out = new ArrayList<>();
        Thread t = new Thread(() -> {
            try {
                p.collect(top[0], tr -> {
                    out.add(tr);
                    int n = out.size();
                    if (n % 25 == 0) Platform.runLater(() -> status.setText("Leyendo… " + n + " canciones"));
                }, () -> cancelled);
                boolean wasCancelled = cancelled;
                Platform.runLater(() -> {
                    finishImport();
                    if (wasCancelled) {
                        setBusy(false, "Importación cancelada");
                    } else if (out.isEmpty()) {
                        setBusy(false, "No se encontraron canciones compatibles aquí" + skippedText(p));
                    } else if (download) {
                        onDownload.accept(p.name(), out);
                        setBusy(false, out.size() + " canciones listas para descargar" + skippedText(p));
                    } else {
                        onImport.accept(p.source(top[0], top[1]), out);
                        setBusy(false, out.size() + " canciones importadas. Ya aparecen en el reproductor."
                                + skippedText(p));
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    finishImport();
                    setBusy(false, "No se pudo importar: " + msg(ex));
                });
            }
        }, "importar-dispositivo");
        t.setDaemon(true);
        t.start();
    }

    private void finishImport() {
        importing = false;
        cancelBtn.setVisible(false);
        importBtn.setDisable(provider == null);
        downloadBtn.setDisable(provider == null);
    }

    // ---------- Utilidades ----------
    private void updatePath() {
        List<String[]> parts = new ArrayList<>(path);
        Collections.reverse(parts);
        StringBuilder sb = new StringBuilder();
        for (String[] s : parts) {
            if (sb.length() > 0) sb.append("  ›  ");
            sb.append(s[1]);
        }
        pathLabel.setText(sb.toString());
    }

    private void setBusy(boolean b, String msg) {
        busy.setVisible(b);
        searchBtn.setDisable(b && !importing);
        status.setText(msg);
    }

    private static String skippedText(RemoteSources.Provider p) {
        int n = p.skipped();
        return n > 0 ? " · " + n + " omitidas (formato no compatible, p. ej. FLAC)" : "";
    }

    private static String msg(Exception ex) {
        String m = ex.getMessage();
        return m == null || m.isBlank() ? ex.getClass().getSimpleName() : m;
    }

    private static Label label(String text, String color, double size) {
        Label l = new Label(text);
        l.setTextFill(Color.web(color));
        l.setFont(Font.font(size));
        return l;
    }
}
