import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.util.Locale;

/**
 * Mini reproductor flotante que aparece junto a la bandeja del sistema
 * (como el control de medios de Windows / la notificación de Android).
 */
public class MiniFlyout {

    /** Acciones que el mini reproductor le pide al reproductor principal. */
    public interface Actions {
        void previous();

        void playPause();

        void next();

        void open();

        void seek(double seconds);

        void favorite();

        void addToList();

        void cycleMode();
    }

    private static final double W = 372, H = 320;
    private static final Color GOLD = Color.web("#F6C453");

    private final Stage stage;
    private final Label title = new Label("Nada en reproducción");
    private final Label artist = new Label("Agrega música para empezar");
    private final Label elapsed = new Label("0:00");
    private final Label total = new Label("0:00");
    private final Slider seek = new Slider(0, 1, 0);
    private final Pane playIcon = Icons.make(Icons.PLAY, 30, Icons.ON_ACCENT);
    private final Pane starIcon = Icons.make(Icons.STAR_OUTLINE, 22, Icons.LIGHT);
    private final Pane modeIcon = Icons.make(Icons.ORDER, 22, Icons.LIGHT);
    private final Button modeBtn;
    private final ImageView coverView = new ImageView();
    private final Label coverNote = new Label("♪");
    private final Label toast = new Label();
    private SequentialTransition toastAnim;

    private boolean dragging = false;
    private boolean hadFocus = false;
    private long lastHide = 0;

    public MiniFlyout(String cssUrl, Actions act) {
        // Ventana "dueña" invisible: evita que el flyout aparezca en la barra de tareas
        Stage owner = new Stage(StageStyle.UTILITY);
        owner.setOpacity(0);
        owner.setWidth(1);
        owner.setHeight(1);
        owner.setX(-32000);
        owner.setY(-32000);
        owner.setScene(new Scene(new Group(), 1, 1));
        owner.show();

        stage = new Stage(StageStyle.TRANSPARENT);
        stage.initOwner(owner);
        stage.setAlwaysOnTop(true);
        stage.setResizable(false);
        stage.setTitle("Reproductor");

        // --- Portada ---
        Rectangle bg = new Rectangle(64, 64);
        bg.setArcWidth(18);
        bg.setArcHeight(18);
        bg.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#4F378B")), new Stop(1, Color.web("#7D5260"))));
        coverNote.setTextFill(Color.web("#EADDFF"));
        coverNote.setFont(Font.font(30));
        coverView.setFitWidth(64);
        coverView.setFitHeight(64);
        coverView.setPreserveRatio(false);
        Rectangle clip = new Rectangle(64, 64);
        clip.setArcWidth(18);
        clip.setArcHeight(18);
        coverView.setClip(clip);
        coverView.setVisible(false);
        StackPane cover = new StackPane(bg, coverNote, coverView);
        cover.setMinSize(64, 64);

        // --- Título y artista (una sola línea, con "…" si no cabe) ---
        title.setFont(Font.font("System", FontWeight.BOLD, 15));
        title.setTextFill(Color.web("#E6E1E5"));
        title.setMaxWidth(190);
        artist.setFont(Font.font(12));
        artist.setTextFill(Color.web("#CAC4D0"));
        artist.setMaxWidth(190);
        VBox texts = new VBox(3, title, artist);
        texts.setAlignment(Pos.CENTER_LEFT);

        Button open = new Button("Abrir");
        open.getStyleClass().add("chip");
        open.setFocusTraversable(false);
        open.setOnAction(e -> {
            hide();
            act.open();
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(14, cover, texts, spacer, open);
        top.setAlignment(Pos.CENTER_LEFT);

        // --- Progreso ---
        seek.setFocusTraversable(false);
        seek.setOnMousePressed(e -> dragging = true);
        seek.setOnMouseReleased(e -> {
            dragging = false;
            act.seek(seek.getValue());
        });
        seek.valueProperty().addListener((o, a, b) -> paintProgress());
        seek.maxProperty().addListener((o, a, b) -> paintProgress());
        for (Label l : new Label[]{elapsed, total}) {
            l.setTextFill(Color.web("#CAC4D0"));
            l.setFont(Font.font(11));
        }
        Region sp2 = new Region();
        HBox.setHgrow(sp2, Priority.ALWAYS);
        HBox times = new HBox(elapsed, sp2, total);

        // --- Controles: fila de transporte + fila de acciones (modo / favorito / lista) ---
        Button prev = Icons.button(Icons.make(Icons.PREV, 26, Icons.LIGHT), "icon-button");
        Button next = Icons.button(Icons.make(Icons.NEXT, 26, Icons.LIGHT), "icon-button");
        Button play = Icons.button(playIcon, "fab");
        play.setStyle("-fx-min-width:58; -fx-min-height:58;");
        prev.setOnAction(e -> act.previous());
        next.setOnAction(e -> act.next());
        play.setOnAction(e -> act.playPause());

        modeBtn = Icons.button(modeIcon, "icon-button");
        Button starBtn = Icons.button(starIcon, "icon-button");
        Button plusBtn = Icons.button(Icons.make(Icons.ADD, 24, Icons.LIGHT), "icon-button");
        for (Button b : new Button[]{modeBtn, starBtn, plusBtn}) {
            b.setStyle("-fx-min-width:44; -fx-min-height:44;");
        }
        modeBtn.setOnAction(e -> act.cycleMode());
        starBtn.setOnAction(e -> act.favorite());
        plusBtn.setOnAction(e -> act.addToList());
        starBtn.setTooltip(new Tooltip("Agregar a Favoritos"));
        plusBtn.setTooltip(new Tooltip("Agregar a una lista de reproducción"));

        GridPane grid = new GridPane();
        grid.setVgap(6);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(100.0 / 3);
            cc.setHalignment(HPos.CENTER);
            grid.getColumnConstraints().add(cc);
        }
        grid.add(prev, 0, 0);
        grid.add(play, 1, 0);
        grid.add(next, 2, 0);
        grid.add(modeBtn, 0, 1);   // justo debajo de "anterior"
        grid.add(starBtn, 1, 1);
        grid.add(plusBtn, 2, 1);

        VBox card = new VBox(10, top, seek, times, grid);
        card.setPadding(new Insets(18));
        card.setMaxWidth(W - 32);
        card.setStyle("-fx-background-color:#1D1B20; -fx-background-radius:24;"
                + " -fx-border-color:#49454F; -fx-border-radius:24; -fx-border-width:1;");
        card.setEffect(new DropShadow(18, Color.rgb(0, 0, 0, 0.55)));

        // Aviso breve (como el "snackbar" de Android)
        toast.setStyle("-fx-background-color:#E6E1E5; -fx-text-fill:#1D1B20; -fx-background-radius:12;"
                + " -fx-padding:7 14; -fx-font-size:12;");
        toast.setOpacity(0);
        toast.setMouseTransparent(true);
        StackPane.setAlignment(toast, Pos.BOTTOM_CENTER);
        StackPane.setMargin(toast, new Insets(0, 0, 26, 0));

        StackPane root = new StackPane(card, toast);
        root.setPadding(new Insets(16));
        root.setAlignment(Pos.BOTTOM_CENTER);
        root.setStyle("-fx-background-color:transparent;");

        Scene scene = new Scene(root, W, H);
        scene.setFill(Color.TRANSPARENT);
        scene.getStylesheets().add(cssUrl);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) hide();
        });
        stage.setScene(scene);

        // Se cierra solo al hacer clic fuera
        stage.focusedProperty().addListener((o, was, is) -> {
            if (is) hadFocus = true;
            else if (hadFocus) hide();
        });
    }

    /** Abre el flyout junto a la bandeja; si ya está abierto, lo cierra. */
    public void toggle() {
        if (stage.isShowing()) {
            hide();
            return;
        }
        // El clic en el icono quita el foco y ya lo cerró: no reabrir al instante
        if (System.nanoTime() - lastHide < 350_000_000L) return;

        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        stage.setX(vb.getMaxX() - W - 4);
        stage.setY(vb.getMaxY() - H - 4);
        hadFocus = false;
        stage.show();
        stage.toFront();
        stage.requestFocus();
        Platform.runLater(this::paintProgress);
    }

    public void hide() {
        lastHide = System.nanoTime();
        hadFocus = false;
        stage.hide();
    }

    // ---------- Actualización desde el reproductor ----------
    public void setTrack(String t, String a, Image img) {
        title.setText(t);
        artist.setText(a);
        coverView.setImage(img);
        coverView.setVisible(img != null);
        coverNote.setVisible(img == null);
    }

    public void setPlaying(boolean playing) {
        Icons.setPath(playIcon, playing ? Icons.PAUSE : Icons.PLAY);
    }

    public void setProgress(double current, double totalSecs) {
        total.setText(fmt(totalSecs));
        elapsed.setText(fmt(current));
        if (!dragging) {
            seek.setMax(totalSecs > 0 ? totalSecs : 1);
            seek.setValue(current);
        }
    }

    /** Estrella llena (dorada) si la canción está en Favoritos. */
    public void setFavorite(boolean fav) {
        Icons.setPath(starIcon, fav ? Icons.STAR : Icons.STAR_OUTLINE);
        Icons.setColor(starIcon, fav ? GOLD : Icons.LIGHT);
    }

    /** Icono del botón cambiante (orden / repetir lista / repetir canción / aleatorio). */
    public void setMode(String svgPath, boolean highlighted, String tooltip) {
        Icons.setPath(modeIcon, svgPath);
        Icons.setColor(modeIcon, highlighted ? Icons.ACCENT : Icons.LIGHT);
        modeBtn.setTooltip(new Tooltip(tooltip));
    }

    public void toast(String msg) {
        toast.setText(msg);
        if (toastAnim != null) toastAnim.stop();
        FadeTransition in = new FadeTransition(Duration.millis(120), toast);
        in.setToValue(1);
        PauseTransition wait = new PauseTransition(Duration.seconds(2.2));
        FadeTransition out = new FadeTransition(Duration.millis(300), toast);
        out.setToValue(0);
        toastAnim = new SequentialTransition(in, wait, out);
        toastAnim.play();
    }

    private void paintProgress() {
        Node track = seek.lookup(".track");
        if (track == null) return;
        double pct = seek.getMax() > seek.getMin()
                ? (seek.getValue() - seek.getMin()) / (seek.getMax() - seek.getMin()) * 100 : 0;
        track.setStyle(String.format(Locale.US,
                "-fx-background-color: linear-gradient(to right, #D0BCFF %.1f%%, #49454F %.1f%%);", pct, pct));
    }

    private static String fmt(double secs) {
        int t = (int) Math.max(0, secs);
        return String.format("%d:%02d", t / 60, t % 60);
    }
}
