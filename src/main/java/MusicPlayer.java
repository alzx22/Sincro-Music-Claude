import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.MapChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

/**
 * Reproductor de música de escritorio con aspecto Material (similar a Android).
 * Formatos: MP3, WAV, AAC, M4A, AIFF (los que soporta JavaFX Media).
 *
 * Novedades: panel fijo (los botones no se mueven), búsqueda, listas de reproducción,
 * atajos de teclado, silenciar, y preferencias guardadas.
 */
public class MusicPlayer extends Application {

    // =====================================================================
    //  Modelo
    // =====================================================================
    static class Track {
        final File file;        // null si la canción viene de otro dispositivo
        final String url;       // solo canciones remotas
        RemoteSources.RemoteTrack info; // datos originales (para descargar)
        String coverUrl;
        String title, artist = "Artista desconocido", album = "";
        Image cover;
        private String key;

        Track(File f) {
            this.file = f;
            this.url = null;
            String n = f.getName();
            int dot = n.lastIndexOf('.');
            this.title = dot > 0 ? n.substring(0, dot) : n;
        }

        Track(RemoteSources.RemoteTrack rt) {
            this.file = null;
            this.url = rt.url();
            this.info = rt;
            this.title = rt.title() == null || rt.title().isBlank() ? "Sin título" : rt.title();
            if (rt.artist() != null && !rt.artist().isBlank()) this.artist = rt.artist();
            if (rt.album() != null) this.album = rt.album();
            this.coverUrl = rt.cover();
        }

        boolean remote() {
            return url != null;
        }

        /** Dirección que se le pasa al reproductor (archivo local o URL de la red). */
        String uri() {
            return remote() ? url : file.toURI().toString();
        }

        /** Identificador único: ruta del archivo o URL. */
        String id() {
            return remote() ? url : file.getAbsolutePath();
        }

        String fileName() {
            return remote() ? title : file.getName();
        }

        /** Texto normalizado (sin tildes ni mayúsculas) usado por la búsqueda. */
        String searchKey() {
            if (key == null) key = norm(title + " " + artist + " " + album + " " + fileName());
            return key;
        }

        void invalidate() {
            key = null;
        }
    }

    static class Playlist {
        String name;
        final List<String> paths = new ArrayList<>();
        // Vista de un dispositivo de la red (no se guarda en listas.txt sino en fuentes.txt)
        boolean fixed;          // «Favoritos»: no se puede renombrar ni eliminar
        boolean remote;
        boolean online;
        RemoteSources.Source source;
        final List<Track> remoteTracks = new ArrayList<>();

        Playlist(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Modos de reproducción: el botón cambiante del reproductor los recorre en este orden. */
    enum Mode {
        ORDER(Icons.ORDER, "Reproducir en orden de la lista"),
        REPEAT_ALL(Icons.REPEAT, "Repetir lista"),
        REPEAT_ONE(Icons.REPEAT_ONE, "Repetir la canción actual"),
        SHUFFLE(Icons.SHUFFLE, "Reproducción aleatoria");

        final String icon, label;

        Mode(String icon, String label) {
            this.icon = icon;
            this.label = label;
        }

        Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    static String norm(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT);
    }

    private static final Set<String> EXT = Set.of(".mp3", ".wav", ".aac", ".m4a", ".aif", ".aiff");
    private static final Comparator<Track> ORDER =
            Comparator.comparing((Track t) -> t.id(), String.CASE_INSENSITIVE_ORDER);
    private static final String ACCENT = "#D0BCFF";
    private static final String FAV_NAME = "Favoritos";
    private static final Color GOLD = Color.web("#F6C453");
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final double PANEL_W = 320;

    // =====================================================================
    //  Estado
    // =====================================================================
    // Biblioteca y listas
    private final ObservableList<Track> library = FXCollections.observableArrayList();
    private final Map<String, Track> byPath = new HashMap<>();
    private final Set<String> libKeys = new HashSet<>();
    private final List<Playlist> playlists = new ArrayList<>();
    private final List<Playlist> remoteViews = new ArrayList<>(); // dispositivos de la red
    private final Playlist LIBRARY = new Playlist("Biblioteca");
    private final ObservableList<Playlist> views = FXCollections.observableArrayList();
    private Playlist currentView = LIBRARY;
    private boolean switching = false;

    // Lo que se ve (con filtro de búsqueda)
    private final ObservableList<Track> viewItems = FXCollections.observableArrayList();
    private final FilteredList<Track> shown = new FilteredList<>(viewItems, t -> true);

    // Reproducción
    private List<Track> queue = new ArrayList<>();
    private final Deque<Track> history = new ArrayDeque<>();
    private final Random random = new Random();
    private Track nowPlaying;
    private MediaPlayer player;
    private Mode mode = Mode.ORDER;
    private boolean muted = false;
    private Track plannedNext;      // canción que sonará después (se precarga si es remota)
    private long loadToken = 0;     // para ignorar cargas de canciones que ya no se quieren
    private RemoteCache cache;
    private Playlist FAVORITES;
    private boolean dragging = false;

    // Carpetas y configuración guardadas
    private final List<File> folders = new ArrayList<>();
    private Path configDir;
    private String cssUrl;
    private double cfgVolume = 0.8;
    private String cfgView = "Biblioteca";

    // Bandeja del sistema y mini reproductor
    private TrayManager tray;
    private MiniFlyout mini;
    private boolean avisoBandeja = false;

    // UI
    private Stage mainStage;
    private ListView<Track> listView;
    private TextField search;
    private ComboBox<Playlist> viewCombo;
    private Label titleLabel, artistLabel, elapsed, total, countLabel, placeholder, snack;
    private Tooltip titleTip = new Tooltip();
    private Slider seek, volume;
    private Button playBtn, modeBtn, favBtn, muteBtn;
    private Pane playIcon, modeIcon, favIcon, muteIcon;
    private SequentialTransition snackAnim;
    private StackPane coverBox;
    private ImageView coverImage;
    private Text coverNote;

    // =====================================================================
    //  Arranque
    // =====================================================================
    @Override
    public void start(Stage stage) throws IOException {
        mainStage = stage;
        configDir = resolveConfigDir();
        cssUrl = writeCss();
        loadFolders();
        loadPlaylists();
        loadConfig();
        cache = new RemoteCache(resolveCacheDir());
        Thread trimmer = new Thread(() -> cache.trim(2L * 1024 * 1024 * 1024, 30 * 60 * 1000L), "limpiar-cache");
        trimmer.setDaemon(true);
        trimmer.start();

        views.add(LIBRARY);
        views.addAll(playlists);
        loadSources();

        VBox left = buildLeftPanel();
        VBox right = buildRightPanel(stage);
        HBox content = new HBox(left, right);
        content.getStyleClass().add("root-pane");
        snack = buildSnack();
        StackPane root = new StackPane(content, snack);

        Scene scene = new Scene(root, 1100, 720);
        scene.getStylesheets().add(cssUrl);
        installShortcuts(scene);
        installDragAndDrop(scene);

        stage.setTitle("Reproductor de música");
        stage.setMinWidth(980);
        stage.setMinHeight(660);
        stage.setScene(scene);
        stage.show();
        Platform.runLater(() -> {
            refreshProgress(seek);
            refreshProgress(volume);
        });
        applyModeUi();
        updateFavUi();

        // Vista inicial (la última que se usó)
        Playlist start = findView(cfgView);
        showView(start != null ? start : LIBRARY);

        installTray(stage);
        applyModeUi();
        updateFavUi();

        // Escanear en segundo plano las carpetas guardadas y reconectar los dispositivos
        scan(new ArrayList<>(folders));
        reconnectSources();
    }

    // =====================================================================
    //  Panel izquierdo: "ahora suena" (tamaños fijos: nada se mueve)
    // =====================================================================
    private VBox buildLeftPanel() {
        coverBox = buildCover();

        titleLabel = new Label("Nada en reproducción");
        titleLabel.setFont(Font.font("System", FontWeight.BOLD, 22));
        titleLabel.setTextFill(Color.web("#E6E1E5"));
        titleLabel.setAlignment(Pos.CENTER);
        fixSize(titleLabel, PANEL_W, 32);
        Tooltip.install(titleLabel, titleTip);

        artistLabel = new Label("Agrega música para empezar");
        artistLabel.setTextFill(Color.web("#CAC4D0"));
        artistLabel.setFont(Font.font(14));
        artistLabel.setAlignment(Pos.CENTER);
        fixSize(artistLabel, PANEL_W, 20);

        seek = new Slider(0, 1, 0);
        seek.setFocusTraversable(false);
        fixSize(seek, PANEL_W, 18);
        seek.setOnMousePressed(e -> dragging = true);
        seek.setOnMouseReleased(e -> {
            dragging = false;
            if (player != null) player.seek(Duration.seconds(seek.getValue()));
        });
        trackProgress(seek);

        elapsed = smallLabel("0:00");
        total = smallLabel("0:00");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox times = new HBox(elapsed, sp, total);
        fixSize(times, PANEL_W, 18);

        // --- Fila 1: anterior / reproducir / siguiente ---
        Button prev = Icons.button(Icons.make(Icons.PREV, 30, Icons.LIGHT), "icon-button");
        Button next = Icons.button(Icons.make(Icons.NEXT, 30, Icons.LIGHT), "icon-button");
        playIcon = Icons.make(Icons.PLAY, 34, Icons.ON_ACCENT);
        playBtn = Icons.button(playIcon, "fab");
        prev.setTooltip(new Tooltip("Anterior"));
        next.setTooltip(new Tooltip("Siguiente"));
        prev.setOnAction(e -> previous());
        next.setOnAction(e -> next(false));
        playBtn.setOnAction(e -> togglePlay());

        // --- Fila 2: modo (cambiante) / favorito ★ / agregar a lista ＋ ---
        modeIcon = Icons.make(Icons.ORDER, 24, Icons.LIGHT);
        modeBtn = Icons.button(modeIcon, "icon-button");
        modeBtn.setOnAction(e -> cycleMode());
        favIcon = Icons.make(Icons.STAR_OUTLINE, 24, Icons.LIGHT);
        favBtn = Icons.button(favIcon, "icon-button");
        favBtn.setOnAction(e -> toggleFavorite());
        Button plusBtn = Icons.button(Icons.make(Icons.ADD, 26, Icons.LIGHT), "icon-button");
        plusBtn.setTooltip(new Tooltip("Agregar a una lista de reproducción"));
        plusBtn.setOnAction(e -> addNowPlayingToList());

        GridPane grid = new GridPane();
        grid.setVgap(4);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(100.0 / 3);
            cc.setHalignment(HPos.CENTER);
            grid.getColumnConstraints().add(cc);
        }
        RowConstraints r0 = new RowConstraints(72);
        RowConstraints r1 = new RowConstraints(52);
        r0.setValignment(VPos.CENTER);
        r1.setValignment(VPos.CENTER);
        grid.getRowConstraints().addAll(r0, r1);
        grid.add(prev, 0, 0);
        grid.add(playBtn, 1, 0);
        grid.add(next, 2, 0);
        grid.add(modeBtn, 0, 1);   // debajo de "anterior"
        grid.add(favBtn, 1, 1);
        grid.add(plusBtn, 2, 1);
        fixSize(grid, PANEL_W, 72 + 4 + 52);

        // --- Volumen ---
        muteIcon = Icons.make(Icons.VOLUME, 22, Icons.LIGHT);
        muteBtn = Icons.button(muteIcon, "icon-button");
        muteBtn.setStyle("-fx-min-width:40; -fx-min-height:40;");
        muteBtn.setTooltip(new Tooltip("Silenciar"));
        muteBtn.setOnAction(e -> {
            muted = !muted;
            if (player != null) player.setMute(muted);
            Icons.setPath(muteIcon, muted ? Icons.VOLUME_OFF : Icons.VOLUME);
        });
        volume = new Slider(0, 1, cfgVolume);
        volume.setFocusTraversable(false);
        volume.setPrefWidth(230);
        trackProgress(volume);
        volume.valueProperty().addListener((o, a, b) -> {
            if (player != null) player.setVolume(b.doubleValue());
        });
        volume.setOnMouseReleased(e -> saveConfig());
        HBox volBox = new HBox(8, muteBtn, volume);
        volBox.setAlignment(Pos.CENTER);
        fixSize(volBox, PANEL_W, 40);

        VBox left = new VBox(12, coverBox, titleLabel, artistLabel, seek, times, grid, volBox);
        left.setAlignment(Pos.TOP_CENTER);
        left.setPadding(new Insets(20, 28, 16, 28));
        left.setMinWidth(380);
        left.setPrefWidth(380);
        left.setMaxWidth(380);
        left.setStyle("-fx-background-color:#1D1B20;");
        return left;
    }

    private StackPane buildCover() {
        double n = 240;
        Rectangle bg = new Rectangle(n, n);
        bg.setArcWidth(48);
        bg.setArcHeight(48);
        bg.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#4F378B")), new Stop(1, Color.web("#7D5260"))));
        coverNote = new Text("♪");
        coverNote.setFill(Color.web("#EADDFF"));
        coverNote.setFont(Font.font(100));
        coverImage = new ImageView();
        coverImage.setFitWidth(n);
        coverImage.setFitHeight(n);
        coverImage.setPreserveRatio(false);
        Rectangle clip = new Rectangle(n, n);
        clip.setArcWidth(48);
        clip.setArcHeight(48);
        coverImage.setClip(clip);
        coverImage.setVisible(false);
        StackPane sp = new StackPane(bg, coverNote, coverImage);
        sp.setMinSize(n, n);
        sp.setMaxSize(n, n);
        sp.setEffect(new javafx.scene.effect.DropShadow(24, Color.rgb(0, 0, 0, 0.5)));
        return sp;
    }

    // =====================================================================
    //  Panel derecho: vistas, búsqueda y lista
    // =====================================================================
    private VBox buildRightPanel(Stage stage) {
        // Selector de vista (Biblioteca / listas)
        viewCombo = new ComboBox<>(views);
        viewCombo.setConverter(new StringConverter<Playlist>() {
            @Override
            public String toString(Playlist p) {
                return p == null ? "" : (p.fixed ? "★  " + p.name : p.name);
            }

            @Override
            public Playlist fromString(String s) {
                return null;
            }
        });
        viewCombo.setPrefWidth(180);
        viewCombo.setFocusTraversable(false);
        viewCombo.valueProperty().addListener((o, a, b) -> {
            if (!switching && b != null) showView(b);
        });

        MenuButton listsMenu = new MenuButton("Listas");
        listsMenu.getStyleClass().add("chip");
        listsMenu.setFocusTraversable(false);
        MenuItem miNew = new MenuItem("Nueva lista…");
        MenuItem miRename = new MenuItem("Renombrar lista…");
        MenuItem miDelete = new MenuItem("Eliminar lista…");
        miNew.setOnAction(e -> createPlaylistDialog(List.of(), true));
        miRename.setOnAction(e -> renameCurrentPlaylist());
        miDelete.setOnAction(e -> deleteCurrentPlaylist());
        MenuItem miDownload = new MenuItem("Descargar todo a mi PC…");
        miDownload.setOnAction(e -> downloadCurrentRemote());
        listsMenu.getItems().addAll(miNew, miRename, miDelete, new SeparatorMenuItem(), miDownload);
        listsMenu.setOnShowing(e -> {
            boolean lib = currentView == LIBRARY;
            miRename.setDisable(lib || currentView.remote || currentView.fixed);
            miDelete.setDisable(lib || currentView.fixed);
            miDelete.setText(currentView.remote ? "Olvidar dispositivo…" : "Eliminar lista…");
            miDownload.setDisable(!currentView.remote || currentView.remoteTracks.isEmpty());
        });

        MenuButton addMenu = new MenuButton("＋ Agregar");
        addMenu.getStyleClass().add("chip");
        addMenu.setFocusTraversable(false);
        MenuItem miFiles = new MenuItem("Archivos…");
        MenuItem miFolder = new MenuItem("Carpeta…");
        MenuItem miManage = new MenuItem("Administrar carpetas guardadas…");
        miFiles.setOnAction(e -> chooseFiles(stage));
        miFolder.setOnAction(e -> chooseFolder(stage));
        miManage.setOnAction(e -> manageFolders(stage));
        addMenu.getItems().addAll(miFiles, miFolder, new SeparatorMenuItem(), miManage);

        Button devices = new Button("📱 Dispositivos");
        devices.getStyleClass().add("chip");
        devices.setFocusTraversable(false);
        devices.setTooltip(new Tooltip("Reproducir la música de tu teléfono por la red"));
        devices.setOnAction(e -> RemoteDialog.show(stage, cssUrl, this::onRemoteImport, this::onRemoteDownload));

        Region hs = new Region();
        HBox.setHgrow(hs, Priority.ALWAYS);
        HBox top = new HBox(10, viewCombo, listsMenu, hs, addMenu, devices);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(24, 24, 10, 24));

        // Barra de búsqueda
        search = new TextField();
        search.setPromptText("Buscar por título, artista o archivo…   (Ctrl+F)");
        search.setStyle("-fx-padding:10 36 10 14; -fx-font-size:14;");
        Button clear = new Button("✕");
        clear.getStyleClass().add("icon-button");
        clear.setStyle("-fx-min-width:30; -fx-min-height:30; -fx-font-size:12;");
        clear.setFocusTraversable(false);
        clear.visibleProperty().bind(search.textProperty().isNotEmpty());
        clear.setOnAction(e -> {
            search.clear();
            search.requestFocus();
        });
        StackPane searchBox = new StackPane(search, clear);
        StackPane.setAlignment(clear, Pos.CENTER_RIGHT);
        StackPane.setMargin(clear, new Insets(0, 6, 0, 0));
        HBox.setHgrow(searchBox, Priority.ALWAYS);
        HBox searchRow = new HBox(searchBox);
        searchRow.setPadding(new Insets(0, 24, 8, 24));

        search.textProperty().addListener((o, a, b) -> {
            String q = norm(b == null ? "" : b.trim());
            if (q.isEmpty()) {
                shown.setPredicate(t -> true);
            } else {
                String[] words = q.split("\\s+");
                shown.setPredicate(t -> {
                    String k = t.searchKey();
                    for (String w : words) if (!k.contains(w)) return false;
                    return true;
                });
            }
            updateCount();
        });

        // Contador
        countLabel = smallLabel("0 canciones");
        HBox countRow = new HBox(countLabel);
        countRow.setPadding(new Insets(0, 28, 6, 28));

        // Lista
        placeholder = new Label();
        placeholder.setWrapText(true);
        placeholder.setTextAlignment(TextAlignment.CENTER);
        placeholder.setMaxWidth(380);

        listView = new ListView<>(shown);
        listView.setPlaceholder(placeholder);
        listView.setCellFactory(lv -> new TrackCell());
        listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        listView.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                Track t = listView.getSelectionModel().getSelectedItem();
                if (t != null) playFrom(t, new ArrayList<>(shown));
            }
        });
        listView.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.DELETE) {
                removeSelected();
            } else if (e.getCode() == KeyCode.ENTER) {
                Track t = listView.getSelectionModel().getSelectedItem();
                if (t != null) playFrom(t, new ArrayList<>(shown));
            }
        });
        VBox.setVgrow(listView, Priority.ALWAYS);

        viewItems.addListener((ListChangeListener<Track>) c -> updateCount());

        VBox right = new VBox(top, searchRow, countRow, listView);
        HBox.setHgrow(right, Priority.ALWAYS);
        updateCount();
        return right;
    }

    private ContextMenu activeMenu;

    private void showTrackMenu(double x, double y) {
        if (activeMenu != null) activeMenu.hide();
        List<Track> sel = new ArrayList<>(listView.getSelectionModel().getSelectedItems());
        if (sel.isEmpty()) return;
        ContextMenu cm = new ContextMenu();

        MenuItem play = new MenuItem("Reproducir");
        play.setOnAction(e -> playFrom(sel.get(0), new ArrayList<>(shown)));
        MenuItem playNext = new MenuItem("Reproducir a continuación");
        playNext.setOnAction(e -> playNext(sel));
        cm.getItems().addAll(play, playNext);

        if (currentView.remote) {
            MenuItem dl = new MenuItem("Descargar a mi PC…");
            dl.setOnAction(e -> onRemoteDownload(currentView.source.name(), infosOf(sel)));
            cm.getItems().addAll(new SeparatorMenuItem(), dl);
        } else {
            boolean allFav = sel.stream().allMatch(this::isFavorite);
            MenuItem fav = new MenuItem(allFav ? "★  Quitar de Favoritos" : "☆  Agregar a Favoritos");
            fav.setOnAction(e -> {
                if (allFav) removeFromPlaylist(FAVORITES, sel);
                else addToPlaylist(FAVORITES, sel);
            });
            MenuItem addTo = new MenuItem("＋  Agregar a una lista…");
            addTo.setOnAction(e -> openAddToList(sel));
            MenuItem remove = new MenuItem(currentView == LIBRARY
                    ? "Quitar de la biblioteca" : "Quitar de esta lista");
            remove.setOnAction(e -> removeSelected());
            MenuItem open = new MenuItem("Abrir ubicación del archivo");
            open.setOnAction(e -> openLocation(sel.get(0)));
            cm.getItems().addAll(new SeparatorMenuItem(), fav, addTo, new SeparatorMenuItem(), remove, open);
        }
        activeMenu = cm;
        cm.show(listView, x, y);
    }

    private static List<RemoteSources.RemoteTrack> infosOf(List<Track> ts) {
        List<RemoteSources.RemoteTrack> out = new ArrayList<>();
        for (Track t : ts) if (t.info != null) out.add(t.info);
        return out;
    }

    // =====================================================================
    //  Vistas y búsqueda
    // =====================================================================
    private void showView(Playlist pl) {
        currentView = pl;
        viewItems.setAll(pl == LIBRARY ? library : (pl.remote ? pl.remoteTracks : resolve(pl)));
        switching = true;
        viewCombo.setValue(pl);
        switching = false;
        updateCount();
        saveConfig();
    }

    private void updateCount() {
        if (countLabel == null || search == null) return;
        int totalN = viewItems.size();
        int n = shown.size();
        String q = search.getText() == null ? "" : search.getText().trim();
        String unit = totalN == 1 ? " canción" : " canciones";
        countLabel.setText(q.isEmpty() ? totalN + unit : n + " de " + totalN + unit);
        if (totalN == 0) {
            if (currentView == LIBRARY) {
                placeholder.setText("Arrastra canciones aquí o usa «＋ Agregar»");
            } else if (currentView == FAVORITES) {
                placeholder.setText("Aún no tienes favoritos.\nToca la ★ del reproductor para agregar la canción que suena.");
            } else if (currentView.remote) {
                placeholder.setText(currentView.online
                        ? "No se encontraron canciones en este dispositivo"
                        : "Dispositivo sin conexión.\nVerifica que esté en la misma red con el servidor activo "
                        + "y usa «📱 Dispositivos».");
            } else {
                placeholder.setText("Esta lista está vacía.\nClic derecho en una canción → Agregar a lista");
            }
        } else if (n == 0) {
            placeholder.setText("Sin resultados para «" + q + "»");
        }
    }

    private Label buildSnack() {
        Label l = new Label();
        l.setStyle("-fx-background-color:#E6E1E5; -fx-text-fill:#1D1B20; -fx-background-radius:14;"
                + " -fx-padding:10 20; -fx-font-size:13;"
                + " -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 12, 0.2, 0, 3);");
        l.setOpacity(0);
        l.setMouseTransparent(true);
        StackPane.setAlignment(l, Pos.BOTTOM_CENTER);
        StackPane.setMargin(l, new Insets(0, 0, 26, 0));
        return l;
    }

    /** Aviso breve tipo Android (se desvanece solo); también se muestra en la mini ventana. */
    private void toast(String msg) {
        if (snack != null) {
            snack.setText(msg);
            if (snackAnim != null) snackAnim.stop();
            FadeTransition in = new FadeTransition(Duration.millis(140), snack);
            in.setToValue(1);
            PauseTransition wait = new PauseTransition(Duration.seconds(2.6));
            FadeTransition out = new FadeTransition(Duration.millis(320), snack);
            out.setToValue(0);
            snackAnim = new SequentialTransition(in, wait, out);
            snackAnim.play();
        }
        if (mini != null) mini.toast(msg);
    }

    // =====================================================================
    //  Listas de reproducción
    // =====================================================================
    private Playlist findView(String name) {
        for (Playlist p : views) if (p.name.equalsIgnoreCase(name)) return p;
        return null;
    }

    private Playlist findPlaylist(String name) {
        for (Playlist p : playlists) if (p.name.equalsIgnoreCase(name)) return p;
        return null;
    }

    private static String keyOf(File f) {
        String k = f.toPath().toAbsolutePath().normalize().toString();
        return WINDOWS ? k.toLowerCase(Locale.ROOT) : k;
    }

    private static String keyOf(Track t) {
        return t.remote() ? t.url : keyOf(t.file);
    }

    private Track trackFor(File f) {
        return byPath.computeIfAbsent(keyOf(f), k -> new Track(f));
    }

    private List<Track> resolve(Playlist pl) {
        List<Track> out = new ArrayList<>();
        for (String p : pl.paths) {
            File f = new File(p);
            if (f.isFile()) out.add(trackFor(f));
        }
        return out;
    }

    private void createPlaylistDialog(List<Track> initial, boolean switchTo) {
        TextInputDialog d = new TextInputDialog();
        styleDialog(d);
        d.setTitle("Nueva lista");
        d.setHeaderText("Nueva lista de reproducción");
        d.setContentText("Nombre:");
        Optional<String> r = d.showAndWait();
        if (r.isEmpty()) return;
        String err = createPlaylistNamed(r.get(), initial);
        if (err != null) {
            toast(err);
            return;
        }
        if (switchTo) {
            Playlist pl = findPlaylist(r.get().trim());
            if (pl != null) showView(pl);
        }
    }

    /** Crea una lista y le agrega las canciones indicadas. Devuelve un mensaje de error, o null si salió bien. */
    private String createPlaylistNamed(String raw, List<Track> initial) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) return "Escribe un nombre para la lista";
        if (name.length() > 60) return "El nombre es demasiado largo";
        if (name.startsWith("@")) return "El nombre no puede empezar con @";
        if (name.equalsIgnoreCase(LIBRARY.name) || findView(name) != null) {
            return "Ya existe una lista con ese nombre";
        }
        Playlist pl = new Playlist(name);
        playlists.add(pl);
        views.add(playlists.size(), pl); // después de las demás listas, antes de los dispositivos
        if (initial.isEmpty()) savePlaylists();
        else addToPlaylist(pl, initial);
        return null;
    }

    private void renameCurrentPlaylist() {
        Playlist pl = currentView;
        if (pl == LIBRARY || pl.remote || pl.fixed) return;
        TextInputDialog d = new TextInputDialog(pl.name);
        styleDialog(d);
        d.setTitle("Renombrar lista");
        d.setHeaderText("Renombrar «" + pl.name + "»");
        d.setContentText("Nuevo nombre:");
        Optional<String> r = d.showAndWait();
        if (r.isEmpty()) return;
        String name = r.get().trim();
        if (name.isEmpty()) return;
        Playlist other = findPlaylist(name);
        if (name.equalsIgnoreCase(LIBRARY.name) || (other != null && other != pl)) {
            toast("Ya existe una lista con ese nombre");
            return;
        }
        pl.name = name;
        int i = views.indexOf(pl);
        switching = true;
        views.set(i, pl);
        viewCombo.setValue(pl);
        switching = false;
        savePlaylists();
        saveConfig();
    }

    private void deleteCurrentPlaylist() {
        Playlist pl = currentView;
        if (pl == LIBRARY || pl.fixed) return;
        boolean rem = pl.remote;
        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                rem ? "¿Olvidar «" + pl.name + "»? Dejará de reconectarse al abrir el reproductor. "
                        + "No se borra nada del dispositivo."
                        : "¿Eliminar la lista «" + pl.name + "»? Las canciones no se borran del equipo.",
                ButtonType.OK, ButtonType.CANCEL);
        styleDialog(a);
        a.setHeaderText(null);
        a.setTitle(rem ? "Olvidar dispositivo" : "Eliminar lista");
        Optional<ButtonType> r = a.showAndWait();
        if (r.isPresent() && r.get() == ButtonType.OK) {
            switching = true;
            if (rem) {
                remoteViews.remove(pl);
                dropFromQueue(pl.remoteTracks);
            } else {
                playlists.remove(pl);
            }
            views.remove(pl);
            switching = false;
            if (rem) saveSources();
            else savePlaylists();
            showView(LIBRARY);
            toast(rem ? "Dispositivo olvidado" : "Lista eliminada");
        }
    }

    private void addToPlaylist(Playlist pl, List<Track> tracks) {
        if (tracks.stream().anyMatch(Track::remote)) {
            toast("Las canciones de otros dispositivos no se pueden guardar en listas");
            return;
        }
        List<Track> added = new ArrayList<>();
        for (Track t : tracks) {
            String k = t.id();
            if (!pl.paths.contains(k)) {
                pl.paths.add(k);
                added.add(t);
            }
        }
        if (!added.isEmpty()) {
            savePlaylists();
            if (pl == currentView) viewItems.addAll(added);
            toast(added.size() == 1 ? "Agregada a «" + pl.name + "»"
                    : added.size() + " canciones agregadas a «" + pl.name + "»");
        } else {
            toast("Ya estaba en «" + pl.name + "»");
        }
        updateFavUi();
    }

    private void removeFromPlaylist(Playlist pl, List<Track> tracks) {
        Set<Track> set = new HashSet<>(tracks);
        for (Track t : tracks) pl.paths.remove(t.id());
        savePlaylists();
        if (pl == currentView) viewItems.removeIf(set::contains);
        toast(tracks.size() == 1 ? "Quitada de «" + pl.name + "»"
                : tracks.size() + " canciones quitadas de «" + pl.name + "»");
        updateFavUi();
    }

    /** Abre la ventana para elegir (o crear) la lista donde agregar las canciones. */
    private void openAddToList(List<Track> tracks) {
        if (tracks.isEmpty()) return;
        if (tracks.stream().anyMatch(Track::remote)) {
            toast("Las canciones de otros dispositivos no se pueden guardar en listas");
            return;
        }
        List<PlaylistPicker.Entry> entries = new ArrayList<>();
        for (Playlist pl : playlists) {
            boolean has = tracks.size() == 1 && pl.paths.contains(tracks.get(0).id());
            entries.add(new PlaylistPicker.Entry(pl.name, has, pl.fixed));
        }
        String title = tracks.size() == 1 ? tracks.get(0).title : tracks.size() + " canciones";
        PlaylistPicker.show(mainStage, cssUrl, title, entries,
                name -> {
                    Playlist pl = findPlaylist(name);
                    if (pl != null) addToPlaylist(pl, tracks);
                },
                name -> createPlaylistNamed(name, tracks));
    }

    /** Botón ＋ del reproductor: agrega la canción que suena a una lista (o crea una). */
    private void addNowPlayingToList() {
        if (nowPlaying == null) {
            toast("Reproduce una canción primero");
            return;
        }
        openAddToList(List.of(nowPlaying));
    }

    /** Botón ★ del reproductor: agrega o quita la canción que suena de Favoritos. */
    private void toggleFavorite() {
        Track t = nowPlaying;
        if (t == null) {
            toast("Reproduce una canción primero");
            return;
        }
        if (t.remote()) {
            toast("Las canciones de otros dispositivos no se pueden guardar en favoritos");
            return;
        }
        if (isFavorite(t)) removeFromPlaylist(FAVORITES, List.of(t));
        else addToPlaylist(FAVORITES, List.of(t));
    }

    private boolean isFavorite(Track t) {
        return t != null && !t.remote() && FAVORITES != null && FAVORITES.paths.contains(t.id());
    }

    private void updateFavUi() {
        boolean fav = isFavorite(nowPlaying);
        if (favIcon != null) {
            Icons.setPath(favIcon, fav ? Icons.STAR : Icons.STAR_OUTLINE);
            Icons.setColor(favIcon, fav ? GOLD : Icons.LIGHT);
            favBtn.setTooltip(new Tooltip(fav ? "Quitar de Favoritos" : "Agregar a Favoritos"));
        }
        if (mini != null) mini.setFavorite(fav);
    }

    private void removeSelected() {
        if (currentView.remote) {
            toast("Para quitar el dispositivo usa Listas → Olvidar dispositivo");
            return;
        }
        List<Track> sel = new ArrayList<>(listView.getSelectionModel().getSelectedItems());
        if (sel.isEmpty()) return;
        if (currentView == LIBRARY) removeFromLibrary(sel);
        else removeFromPlaylist(currentView, sel);
    }

    private void removeFromLibrary(List<Track> ts) {
        if (ts.isEmpty()) return;
        Set<Track> set = new HashSet<>(ts);
        for (Track t : ts) libKeys.remove(keyOf(t));
        library.removeIf(set::contains);
        if (currentView == LIBRARY) viewItems.removeIf(set::contains);
        dropFromQueue(ts);
    }

    private void dropFromQueue(List<Track> ts) {
        Set<Track> set = new HashSet<>(ts);
        boolean wasPlaying = nowPlaying != null && set.contains(nowPlaying);
        queue.removeIf(set::contains);
        history.removeIf(set::contains);
        if (wasPlaying) clearNowPlaying();
    }

    private void openLocation(Track t) {
        if (t.remote()) return;
        Thread th = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(t.file.getParentFile());
                }
            } catch (Exception ignored) {
            }
        }, "abrir-ubicacion");
        th.setDaemon(true);
        th.start();
    }

    // =====================================================================
    //  Dispositivos de la red (música de tu teléfono por Wi-Fi/LAN)
    // =====================================================================
    /** Descarga canciones de otro dispositivo a una carpeta del PC y la agrega a las carpetas guardadas. */
    private void onRemoteDownload(String deviceName, List<RemoteSources.RemoteTrack> tracks) {
        if (tracks.isEmpty()) {
            toast("No hay canciones para descargar");
            return;
        }
        Path def = Path.of(System.getProperty("user.home"), "Music", "Reproductor",
                DownloadDialog.sanitize(deviceName));
        DownloadDialog.show(mainStage, cssUrl, deviceName, tracks, def, this::onDownloadedFolder);
    }

    private void downloadCurrentRemote() {
        if (!currentView.remote) return;
        onRemoteDownload(currentView.source.name(), infosOf(currentView.remoteTracks));
    }

    private void onDownloadedFolder(File dir) {
        registerFolder(dir);
        scan(new ArrayList<>(List.of(dir)));
        toast("Carpeta agregada a tu biblioteca: " + dir.getName());
    }

    private static boolean sameSource(RemoteSources.Source a, RemoteSources.Source b) {
        if (!a.type().equals(b.type())) return false;
        return "upnp".equals(a.type())
                ? a.udn().equals(b.udn()) && a.container().equals(b.container())
                : a.url().equals(b.url());
    }

    private Playlist createRemoteView(RemoteSources.Source src) {
        Playlist pl = new Playlist("📱 " + src.name());
        pl.remote = true;
        pl.source = src;
        remoteViews.add(pl);
        views.add(pl);
        return pl;
    }

    /** El usuario importó una carpeta de un dispositivo desde la ventana "Dispositivos". */
    private void onRemoteImport(RemoteSources.Source src, List<RemoteSources.RemoteTrack> tracks) {
        Playlist pl = null;
        for (Playlist r : remoteViews) if (sameSource(r.source, src)) pl = r;
        if (pl == null) {
            pl = createRemoteView(src);
            saveSources();
        }
        fillRemote(pl, tracks);
        showView(pl);
        toast(tracks.size() + " canciones de «" + src.name() + "»");
    }

    private void fillRemote(Playlist pl, List<RemoteSources.RemoteTrack> rts) {
        pl.remoteTracks.clear();
        for (RemoteSources.RemoteTrack rt : rts) pl.remoteTracks.add(new Track(rt));
        pl.online = true;
        if (pl == currentView) viewItems.setAll(pl.remoteTracks);
        updateCount();
    }

    /** Al abrir el programa: busca los dispositivos guardados y vuelve a cargar su música. */
    private void reconnectSources() {
        List<Playlist> targets = new ArrayList<>(remoteViews);
        if (targets.isEmpty()) return;
        Thread t = new Thread(() -> {
            boolean needUpnp = targets.stream().anyMatch(p -> "upnp".equals(p.source.type()));
            List<RemoteSources.Device> found = needUpnp ? RemoteSources.discover(3500) : List.of();
            for (Playlist pl : targets) {
                RemoteSources.Provider prov = RemoteSources.providerFor(pl.source, found);
                if (prov == null) continue;
                try {
                    List<RemoteSources.RemoteTrack> out = new ArrayList<>();
                    prov.collect(pl.source.startId(), out::add, () -> false);
                    Platform.runLater(() -> {
                        fillRemote(pl, out);
                        toast("Conectado: " + pl.source.name() + " (" + out.size() + " canciones)");
                    });
                } catch (Exception ignored) {
                }
            }
        }, "reconectar-dispositivos");
        t.setDaemon(true);
        t.start();
    }

    /** Formato de fuentes.txt: tipo \t udn \t carpeta \t url \t nombre (una fuente por línea). */
    private void loadSources() {
        try {
            Path f = configDir.resolve("fuentes.txt");
            if (!Files.exists(f)) return;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", -1);
                if (p.length < 5 || p[0].isBlank()) continue;
                RemoteSources.Source src = new RemoteSources.Source(p[0], p[1], p[2], p[3], p[4]);
                boolean dup = false;
                for (Playlist r : remoteViews) if (sameSource(r.source, src)) dup = true;
                if (!dup) createRemoteView(src);
            }
        } catch (IOException ignored) {
        }
    }

    private void saveSources() {
        try {
            Files.createDirectories(configDir);
            List<String> lines = new ArrayList<>();
            for (Playlist pl : remoteViews) {
                RemoteSources.Source s = pl.source;
                lines.add(String.join("\t", clean(s.type()), clean(s.udn()), clean(s.container()),
                        clean(s.url()), clean(s.name())));
            }
            Files.write(configDir.resolve("fuentes.txt"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    // =====================================================================
    //  Bandeja del sistema
    // =====================================================================
    private void installTray(Stage stage) {
        if (!TrayManager.supported()) return; // sin bandeja: la X cierra el programa
        mini = new MiniFlyout(cssUrl, new MiniFlyout.Actions() {
            @Override
            public void previous() {
                MusicPlayer.this.previous();
            }

            @Override
            public void playPause() {
                togglePlay();
            }

            @Override
            public void next() {
                MusicPlayer.this.next(false);
            }

            @Override
            public void open() {
                showWindow(stage);
            }

            @Override
            public void seek(double seconds) {
                if (player != null) player.seek(Duration.seconds(seconds));
            }

            @Override
            public void favorite() {
                toggleFavorite();
            }

            @Override
            public void addToList() {
                if (mini != null) mini.hide();
                addNowPlayingToList();
            }

            @Override
            public void cycleMode() {
                MusicPlayer.this.cycleMode();
            }
        });
        tray = new TrayManager(
                () -> Platform.runLater(this::previous),
                () -> Platform.runLater(this::togglePlay),
                () -> Platform.runLater(() -> next(false)),
                () -> Platform.runLater(() -> showWindow(stage)),
                () -> Platform.runLater(this::quit),
                () -> Platform.runLater(mini::toggle));
        tray.install();
        Platform.setImplicitExit(false); // seguir vivo aunque la ventana esté oculta
        stage.setOnCloseRequest(e -> {
            if (tray != null && tray.isInstalled()) {
                e.consume();
                stage.hide();
                if (!avisoBandeja) {
                    avisoBandeja = true;
                    tray.notifyUser("Reproductor",
                            "Sigue funcionando en segundo plano. Haz clic en este icono para controlarlo.");
                }
            } else {
                quit(); // sin icono en la bandeja no habría forma de volver a abrir la ventana
            }
        });
        if (nowPlaying != null) {
            tray.setTrack(nowPlaying.title + " — " + nowPlaying.artist);
        }
    }

    private void showWindow(Stage stage) {
        stage.show();
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
    }

    private void quit() {
        saveConfig();
        stopPlayer();
        if (tray != null) tray.remove();
        Platform.exit();
        System.exit(0);
    }

    // =====================================================================
    //  Reproducción
    // =====================================================================
    /** Reproduce una canción tomando como cola la lista indicada. */
    private void playFrom(Track t, List<Track> source) {
        queue = new ArrayList<>(source);
        if (!queue.contains(t)) queue.add(t);
        history.clear();
        playTrack(t);
    }

    private void playTrack(Track t) {
        Track old = nowPlaying;
        stopPlayer();
        if (old != null && old != t) old.cover = null; // libera la memoria de la portada anterior
        nowPlaying = t;
        plannedNext = computeNext(t, true);
        long token = ++loadToken;

        if (t.remote() && t.cover == null && t.coverUrl != null && !t.coverUrl.isBlank()) {
            try {
                Image img = new Image(t.coverUrl, 480, 480, true, true, true);
                img.errorProperty().addListener((o, a, b) -> {
                    if (b) {
                        t.cover = null;
                        if (t == nowPlaying) setCover(null);
                    }
                });
                t.cover = img;
            } catch (Exception ignored) {
            }
        }

        setPlayingUi(true);
        showTrack(t);
        int idx = shown.indexOf(t);
        if (idx >= 0) listView.scrollTo(Math.max(0, idx - 3));
        listView.refresh();

        if (!t.remote()) {
            startMedia(t, t.uri());
            return;
        }
        // Canción de otro dispositivo: se descarga primero (precarga) y se reproduce desde el disco,
        // así no hay cortes aunque el Wi-Fi falle. Las siguientes de la cola se precargan en paralelo.
        Path cached = cache.cached(t.url);
        if (cached != null) {
            startMedia(t, cached.toUri().toString());
        } else {
            artistLabel.setText("Cargando desde el dispositivo…");
            cache.fetch(t.url).whenComplete((path, err) -> Platform.runLater(() -> {
                if (token != loadToken || nowPlaying != t) return; // ya se eligió otra canción
                if (err == null) {
                    startMedia(t, path.toUri().toString());
                } else {
                    toast("No se pudo precargar; se reproduce directo desde la red");
                    startMedia(t, t.url);
                }
            }));
        }
        prefetchAhead(t);
    }

    /** Crea el reproductor de audio para la canción (archivo local, copia en caché o URL). */
    private void startMedia(Track t, String uri) {
        Media media;
        try {
            media = new Media(uri);
        } catch (MediaException ex) {
            toast("No se pudo abrir: " + t.fileName());
            setPlayingUi(false);
            return;
        }
        media.getMetadata().addListener((MapChangeListener<String, Object>) ch -> {
            if (ch.wasAdded()) applyMeta(t, ch.getKey(), ch.getValueAdded());
        });
        MediaPlayer mp = new MediaPlayer(media);
        player = mp;
        mp.setVolume(volume.getValue());
        mp.setMute(muted);
        // Cada aviso del reproductor se ignora si ya se cambió de canción (evita saltos y errores)
        mp.setOnReady(() -> {
            if (mp != player) return;
            double secs = mp.getTotalDuration().toSeconds();
            seek.setMax(secs);
            total.setText(fmt(secs));
            if (mini != null) mini.setProgress(0, secs);
        });
        mp.currentTimeProperty().addListener((o, a, b) -> {
            if (mp != player) return;
            if (!dragging) seek.setValue(b.toSeconds());
            elapsed.setText(fmt(b.toSeconds()));
            if (mini != null) mini.setProgress(b.toSeconds(), seek.getMax());
        });
        mp.setOnEndOfMedia(() -> {
            if (mp == player) next(true);
        });
        mp.setOnError(() -> {
            if (mp != player) return;
            if (t.remote() && !uri.equals(t.url)) {
                // La copia en caché falló: borrarla y probar directo desde la red
                try {
                    Files.deleteIfExists(Path.of(java.net.URI.create(uri)));
                } catch (Exception ignored) {
                }
                Platform.runLater(() -> {
                    if (mp != player) return;
                    stopPlayer();
                    startMedia(t, t.url);
                });
                return;
            }
            if (t.remote()) toast("No se pudo reproducir desde la red. ¿Sigue conectado el dispositivo?");
            titleLabel.setText("No se pudo reproducir");
            artistLabel.setText(t.fileName());
        });
        mp.play();
        if (t.remote()) showTrack(t); // quita el aviso "Cargando…"
    }

    /** Qué canción sigue según el modo; null si la lista terminó. */
    private Track computeNext(Track from, boolean auto) {
        if (queue.isEmpty()) return null;
        if (auto && mode == Mode.REPEAT_ONE && from != null) return from;
        if (mode == Mode.SHUFFLE) {
            if (queue.size() == 1) return queue.get(0);
            Track t;
            do {
                t = queue.get(random.nextInt(queue.size()));
            } while (t == from);
            return t;
        }
        int cur = from == null ? -1 : queue.indexOf(from);
        int n = cur + 1;
        if (n >= queue.size()) {
            if (mode == Mode.REPEAT_ALL || !auto) n = 0;
            else return null;
        }
        return queue.get(n);
    }

    /** Precarga (descarga al disco) las próximas canciones remotas de la cola. */
    private void prefetchAhead(Track t) {
        if (cache == null) return;
        List<Track> ahead = new ArrayList<>();
        Track n1 = plannedNext;
        if (n1 != null && n1 != t) {
            ahead.add(n1);
            if (mode != Mode.SHUFFLE) {
                int i = queue.indexOf(n1);
                if (i >= 0) {
                    int j = i + 1;
                    if (j >= queue.size() && mode == Mode.REPEAT_ALL) j = 0;
                    if (j < queue.size()) {
                        Track n2 = queue.get(j);
                        if (n2 != t && n2 != n1) ahead.add(n2);
                    }
                }
            }
        }
        for (Track a : ahead) {
            if (a.remote() && cache.cached(a.url) == null) cache.fetch(a.url);
        }
    }

    /** Botón cambiante: orden → repetir lista → repetir canción → aleatorio → orden… */
    private void cycleMode() {
        mode = mode.next();
        history.clear();
        plannedNext = nowPlaying == null ? null : computeNext(nowPlaying, true);
        applyModeUi();
        saveConfig();
        toast(mode.label);
        if (nowPlaying != null) prefetchAhead(nowPlaying);
    }

    private void applyModeUi() {
        boolean highlighted = mode != Mode.ORDER;
        if (modeIcon != null) {
            Icons.setPath(modeIcon, mode.icon);
            Icons.setColor(modeIcon, highlighted ? Icons.ACCENT : Icons.LIGHT);
            modeBtn.setTooltip(new Tooltip(mode.label + "  (clic para cambiar)"));
        }
        if (mini != null) mini.setMode(mode.icon, highlighted, mode.label + "  (clic para cambiar)");
    }

    private void togglePlay() {
        if (player == null) {
            if (nowPlaying != null && queue.contains(nowPlaying)) {
                // Si terminó la cola, empezar de nuevo desde la primera canción
                Track t = queue.get(queue.size() - 1) == nowPlaying ? queue.get(0) : nowPlaying;
                playTrack(t);
                return;
            }
            Track t = listView.getSelectionModel().getSelectedItem();
            if (t == null && !shown.isEmpty()) t = shown.get(0);
            if (t != null) playFrom(t, new ArrayList<>(shown));
            return;
        }
        if (player.getStatus() == MediaPlayer.Status.PLAYING) {
            player.pause();
            setPlayingUi(false);
        } else {
            player.play();
            setPlayingUi(true);
        }
    }

    private void next(boolean auto) {
        if (queue.isEmpty()) return;
        Track target;
        if (auto) {
            target = plannedNext != null && queue.contains(plannedNext) ? plannedNext : computeNext(nowPlaying, true);
            if (target == null) { // terminó la lista
                stopPlayer();
                setPlayingUi(false);
                return;
            }
        } else {
            boolean usePlanned = mode == Mode.SHUFFLE && plannedNext != null && plannedNext != nowPlaying
                    && queue.contains(plannedNext);
            target = usePlanned ? plannedNext : computeNext(nowPlaying, false);
            if (target == null) return;
        }
        if (nowPlaying != null && mode == Mode.SHUFFLE && target != nowPlaying) {
            history.push(nowPlaying);
            if (history.size() > 200) history.removeLast();
        }
        playTrack(target);
    }

    private void previous() {
        if (queue.isEmpty()) return;
        if (player != null && player.getCurrentTime().toSeconds() > 3) {
            player.seek(Duration.ZERO);
            return;
        }
        if (mode == Mode.SHUFFLE && !history.isEmpty()) {
            playTrack(history.pop());
            return;
        }
        int cur = nowPlaying == null ? 0 : queue.indexOf(nowPlaying);
        playTrack(queue.get(cur <= 0 ? queue.size() - 1 : cur - 1));
    }

    private void playNext(List<Track> ts) {
        if (ts.isEmpty()) return;
        if (nowPlaying == null || queue.isEmpty()) {
            playFrom(ts.get(0), ts);
            return;
        }
        int idx = queue.indexOf(nowPlaying);
        queue.addAll(idx + 1, ts);
        plannedNext = ts.get(0);
        prefetchAhead(nowPlaying);
        toast(ts.size() == 1 ? "Sonará a continuación" : "Sonarán a continuación");
    }

    private void seekBy(double delta) {
        if (player == null) return;
        double totalSecs = player.getTotalDuration() == null ? 0 : player.getTotalDuration().toSeconds();
        double t = player.getCurrentTime().toSeconds() + delta;
        if (totalSecs > 0) t = Math.min(t, totalSecs - 0.5);
        player.seek(Duration.seconds(Math.max(0, t)));
    }

    private void adjustVolume(double delta) {
        volume.setValue(Math.max(0, Math.min(1, volume.getValue() + delta)));
        saveConfig();
    }

    private void stopPlayer() {
        if (player != null) {
            player.stop();
            player.dispose();
            player = null;
        }
        seek.setMax(1);
        seek.setValue(0);
        elapsed.setText("0:00");
        total.setText("0:00");
        if (mini != null) mini.setProgress(0, 0);
    }

    private void clearNowPlaying() {
        stopPlayer();
        nowPlaying = null;
        plannedNext = null;
        setPlayingUi(false);
        titleLabel.setText("Nada en reproducción");
        titleTip.setText("");
        artistLabel.setText("Agrega música para empezar");
        setCover(null);
        if (mainStage != null) mainStage.setTitle("Reproductor de música");
        if (tray != null) tray.setTrack(null);
        if (mini != null) mini.setTrack("Nada en reproducción", "Agrega música para empezar", null);
        updateFavUi();
    }

    private void setPlayingUi(boolean playing) {
        Icons.setPath(playIcon, playing ? Icons.PAUSE : Icons.PLAY);
        if (tray != null) tray.setPlaying(playing);
        if (mini != null) mini.setPlaying(playing);
    }

    // =====================================================================
    //  Metadatos y portada
    // =====================================================================
    private void applyMeta(Track t, String key, Object value) {
        switch (key) {
            case "title" -> t.title = String.valueOf(value);
            case "artist" -> t.artist = String.valueOf(value);
            case "album" -> t.album = String.valueOf(value);
            case "image" -> t.cover = (Image) value;
            default -> {
                return;
            }
        }
        t.invalidate();
        if (t == nowPlaying) showTrack(t);
        listView.refresh();
    }

    private void showTrack(Track t) {
        String sub = t.album.isEmpty() ? t.artist : t.artist + " · " + t.album;
        titleLabel.setText(t.title);
        titleTip.setText(t.title + "\n" + sub);
        artistLabel.setText(sub);
        setCover(t.cover);
        if (mainStage != null) mainStage.setTitle(t.title + " — Reproductor");
        if (tray != null) tray.setTrack(t.title + " — " + t.artist);
        if (mini != null) mini.setTrack(t.title, sub, t.cover);
        updateFavUi();
    }

    private void setCover(Image img) {
        coverImage.setImage(img);
        coverImage.setVisible(img != null);
        coverNote.setVisible(img == null);
    }

    // =====================================================================
    //  Atajos y arrastrar/soltar
    // =====================================================================
    private void installShortcuts(Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            KeyCode c = e.getCode();
            if (c == KeyCode.F && e.isControlDown()) {
                search.requestFocus();
                search.selectAll();
                e.consume();
                return;
            }
            if (c == KeyCode.ESCAPE && search.isFocused()) {
                if (!search.getText().isEmpty()) search.clear();
                else listView.requestFocus();
                e.consume();
                return;
            }
            if (scene.getFocusOwner() instanceof TextInputControl) return; // escribiendo
            if (c == KeyCode.SPACE) {
                togglePlay();
                e.consume();
            } else if (c == KeyCode.RIGHT) {
                if (e.isControlDown()) next(false);
                else seekBy(5);
                e.consume();
            } else if (c == KeyCode.LEFT) {
                if (e.isControlDown()) previous();
                else seekBy(-5);
                e.consume();
            } else if (c == KeyCode.UP && e.isControlDown()) {
                adjustVolume(0.05);
                e.consume();
            } else if (c == KeyCode.DOWN && e.isControlDown()) {
                adjustVolume(-0.05);
                e.consume();
            }
        });
    }

    private void installDragAndDrop(Scene scene) {
        scene.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        scene.setOnDragDropped(e -> {
            if (e.getDragboard().hasFiles()) addPaths(e.getDragboard().getFiles());
            e.setDropCompleted(true);
            e.consume();
        });
    }

    // =====================================================================
    //  Agregar archivos y carpetas
    // =====================================================================
    private void chooseFiles(Stage stage) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Agregar canciones");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Audio", "*.mp3", "*.wav", "*.aac", "*.m4a", "*.aif", "*.aiff"));
        List<File> files = fc.showOpenMultipleDialog(stage);
        if (files != null) addPaths(files);
    }

    private void chooseFolder(Stage stage) {
        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle("Agregar carpeta de música");
        File dir = dc.showDialog(stage);
        if (dir != null) addPaths(List.of(dir));
    }

    /** Agrega archivos o carpetas. Las carpetas se guardan para la próxima vez. */
    private void addPaths(List<File> paths) {
        for (File f : paths) {
            if (f.isDirectory()) registerFolder(f);
        }
        scan(new ArrayList<>(paths));
    }

    /** Busca audio en segundo plano (para no congelar la ventana) y lo agrega a la biblioteca. */
    private void scan(List<File> roots) {
        Thread t = new Thread(() -> {
            List<File> found = new ArrayList<>();
            for (File r : roots) {
                if (r.isDirectory()) {
                    try {
                        Files.walkFileTree(r.toPath(), EnumSet.noneOf(FileVisitOption.class), 8,
                                new SimpleFileVisitor<Path>() {
                                    @Override
                                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                                        if (isAudio(file.toFile())) found.add(file.toFile());
                                        return FileVisitResult.CONTINUE;
                                    }

                                    @Override
                                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                                        return FileVisitResult.CONTINUE;
                                    }
                                });
                    } catch (IOException ignored) {
                    }
                } else if (r.isFile() && isAudio(r)) {
                    found.add(r);
                }
            }
            Platform.runLater(() -> addTracks(found));
        }, "escaneo-musica");
        t.setDaemon(true);
        t.start();
    }

    private void addTracks(List<File> files) {
        List<Track> nuevos = new ArrayList<>();
        for (File f : files) {
            if (libKeys.add(keyOf(f))) nuevos.add(trackFor(f));
        }
        if (nuevos.isEmpty()) return;
        library.addAll(nuevos);
        FXCollections.sort(library, ORDER);
        if (currentView == LIBRARY) viewItems.setAll(library);
    }

    private boolean isAudio(File f) {
        String n = f.getName().toLowerCase();
        int dot = n.lastIndexOf('.');
        return dot >= 0 && EXT.contains(n.substring(dot));
    }

    // =====================================================================
    //  Carpetas guardadas
    // =====================================================================
    private void registerFolder(File dir) {
        File abs = dir.getAbsoluteFile();
        if (folders.stream().noneMatch(f -> f.toPath().equals(abs.toPath()))) {
            folders.add(abs);
            saveFolders();
        }
    }

    private void removeTracksUnder(File dir) {
        Path base = dir.toPath();
        List<Track> rm = new ArrayList<>();
        for (Track t : library) {
            Path p = t.file.toPath();
            if (p.startsWith(base) && folders.stream().noneMatch(f -> p.startsWith(f.toPath()))) rm.add(t);
        }
        removeFromLibrary(rm);
    }

    private void manageFolders(Stage owner) {
        Stage dlg = new Stage();
        dlg.initOwner(owner);
        dlg.initModality(Modality.WINDOW_MODAL);
        dlg.setTitle("Carpetas de música");

        Label info = smallLabel("Estas carpetas se guardan y se cargan solas cada vez que abres el reproductor.");
        info.setWrapText(true);

        ListView<File> lv = new ListView<>(FXCollections.observableArrayList(folders));
        lv.setPlaceholder(new Label("Aún no hay carpetas guardadas"));
        lv.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(File f, boolean empty) {
                super.updateItem(f, empty);
                setText(empty || f == null ? null
                        : f.getAbsolutePath() + (f.isDirectory() ? "" : "   (no disponible)"));
            }
        });
        VBox.setVgrow(lv, Priority.ALWAYS);

        Button add = new Button("＋ Agregar");
        Button remove = new Button("Quitar");
        Button refresh = new Button("↻ Actualizar");
        Button close = new Button("Cerrar");
        for (Button b : List.of(add, remove, refresh, close)) b.getStyleClass().add("chip");

        add.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            dc.setTitle("Agregar carpeta de música");
            File dir = dc.showDialog(dlg);
            if (dir != null) {
                addPaths(List.of(dir));
                lv.getItems().setAll(folders);
            }
        });
        remove.setOnAction(e -> {
            File sel = lv.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            folders.remove(sel);
            saveFolders();
            removeTracksUnder(sel);
            lv.getItems().setAll(folders);
        });
        refresh.setOnAction(e -> scan(new ArrayList<>(folders)));
        close.setOnAction(e -> dlg.close());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(10, add, remove, refresh, spacer, close);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(12, info, lv, buttons);
        box.setPadding(new Insets(20));
        box.getStyleClass().add("root-pane");

        Scene sc = new Scene(box, 580, 400);
        sc.getStylesheets().add(cssUrl);
        dlg.setScene(sc);
        dlg.showAndWait();
    }

    // =====================================================================
    //  Persistencia (en %APPDATA%\Reproductor o ~/.reproductor)
    // =====================================================================
    private Path resolveCacheDir() {
        String base = System.getenv("LOCALAPPDATA");
        return base != null && !base.isBlank()
                ? Path.of(base, "Reproductor", "cache")
                : configDir.resolve("cache");
    }

    private Path resolveConfigDir() {
        String base = System.getenv("APPDATA");
        return (base != null && !base.isBlank())
                ? Path.of(base, "Reproductor")
                : Path.of(System.getProperty("user.home"), ".reproductor");
    }

    private void loadFolders() {
        try {
            Path f = configDir.resolve("carpetas.txt");
            if (!Files.exists(f)) return;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                line = line.trim();
                if (line.isEmpty()) continue;
                File dir = new File(line);
                if (folders.stream().noneMatch(x -> x.toPath().equals(dir.toPath()))) folders.add(dir);
            }
        } catch (IOException ignored) {
        }
    }

    private void saveFolders() {
        try {
            Files.createDirectories(configDir);
            List<String> lines = new ArrayList<>();
            for (File f : folders) lines.add(f.getAbsolutePath());
            Files.write(configDir.resolve("carpetas.txt"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private void loadPlaylists() {
        Path f = configDir.resolve("listas.txt");
        if (Files.exists(f)) {
            try {
                Playlist cur = null;
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    String s = line.trim();
                    if (s.isEmpty()) continue;
                    if (s.startsWith("@")) {
                        String name = s.substring(1).trim();
                        if (name.isEmpty() || name.equalsIgnoreCase(LIBRARY.name) || findPlaylist(name) != null) {
                            cur = null;
                            continue;
                        }
                        cur = new Playlist(name);
                        playlists.add(cur);
                    } else if (cur != null) {
                        cur.paths.add(s);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        // «Favoritos» siempre existe, va primero y no se puede eliminar ni renombrar
        Playlist fav = findPlaylist(FAV_NAME);
        if (fav == null) fav = new Playlist(FAV_NAME);
        else playlists.remove(fav);
        fav.name = FAV_NAME;
        fav.fixed = true;
        playlists.add(0, fav);
        FAVORITES = fav;
    }

    private void savePlaylists() {
        try {
            Files.createDirectories(configDir);
            List<String> lines = new ArrayList<>();
            for (Playlist pl : playlists) {
                lines.add("@" + pl.name);
                lines.addAll(pl.paths);
            }
            Files.write(configDir.resolve("listas.txt"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private void loadConfig() {
        Path f = configDir.resolve("config.properties");
        if (!Files.exists(f)) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException ignored) {
            return;
        }
        try {
            cfgVolume = Math.max(0, Math.min(1, Double.parseDouble(p.getProperty("volume", "0.8"))));
        } catch (NumberFormatException ignored) {
        }
        String m = p.getProperty("mode");
        if (m != null) {
            try {
                mode = Mode.valueOf(m);
            } catch (IllegalArgumentException ignored) {
            }
        } else if (Boolean.parseBoolean(p.getProperty("shuffle", "false"))) { // configuración antigua
            mode = Mode.SHUFFLE;
        } else if ("1".equals(p.getProperty("repeat"))) {
            mode = Mode.REPEAT_ALL;
        } else if ("2".equals(p.getProperty("repeat"))) {
            mode = Mode.REPEAT_ONE;
        }
        cfgView = p.getProperty("view", "Biblioteca");
    }

    private void saveConfig() {
        if (volume == null || configDir == null) return;
        Properties p = new Properties();
        p.setProperty("volume", String.valueOf(volume.getValue()));
        p.setProperty("mode", mode.name());
        p.setProperty("view", currentView.name);
        try {
            Files.createDirectories(configDir);
            try (Writer w = Files.newBufferedWriter(configDir.resolve("config.properties"),
                    StandardCharsets.UTF_8)) {
                p.store(w, "Reproductor");
            }
        } catch (IOException ignored) {
        }
    }

    // =====================================================================
    //  Celda de la lista
    // =====================================================================
    private class TrackCell extends ListCell<Track> {
        private final Label title = new Label();
        private final Label artist = new Label();
        private final Label icon = new Label();
        private final VBox texts = new VBox(2, title, artist);
        private final HBox box = new HBox(14, icon, texts);

        TrackCell() {
            title.setFont(Font.font("System", FontWeight.MEDIUM, 15));
            artist.setFont(Font.font(12));
            artist.setTextFill(Color.web("#CAC4D0"));
            icon.setMinSize(40, 40);
            icon.setAlignment(Pos.CENTER);
            icon.setStyle("-fx-background-color:#2B2930; -fx-background-radius:12; -fx-text-fill:#D0BCFF;");
            box.setAlignment(Pos.CENTER_LEFT);
            setOnContextMenuRequested(e -> {
                if (isEmpty() || getItem() == null) return;
                if (!isSelected()) listView.getSelectionModel().clearAndSelect(getIndex());
                showTrackMenu(e.getScreenX(), e.getScreenY());
                e.consume();
            });
        }

        @Override
        protected void updateItem(Track t, boolean empty) {
            super.updateItem(t, empty);
            if (empty || t == null) {
                setGraphic(null);
                return;
            }
            boolean playing = t == nowPlaying;
            title.setText(t.title);
            title.setTextFill(Color.web(playing ? ACCENT : "#E6E1E5"));
            artist.setText(t.artist);
            icon.setText(playing ? "♫" : "♪");
            setGraphic(box);
        }
    }

    // =====================================================================
    //  Utilidades de UI
    // =====================================================================
    private static void fixSize(Region r, double w, double h) {
        r.setMinSize(w, h);
        r.setPrefSize(w, h);
        r.setMaxSize(w, h);
    }

    private Button iconButton(String text, String styleClass) {
        Button b = new Button(text);
        b.getStyleClass().add(styleClass);
        b.setFocusTraversable(false);
        return b;
    }

    private Label smallLabel(String s) {
        Label l = new Label(s);
        l.setTextFill(Color.web("#CAC4D0"));
        l.setFont(Font.font(12));
        return l;
    }

    private void tint(Button b, boolean on) {
        b.setStyle(on ? "-fx-text-fill:" + ACCENT + ";" : "-fx-text-fill:#938F99;");
    }

    private void styleDialog(Dialog<?> d) {
        if (mainStage != null && mainStage.isShowing()) d.initOwner(mainStage);
        d.getDialogPane().getStylesheets().add(cssUrl);
        d.getDialogPane().getStyleClass().add("dark-dialog");
    }

    private static String fmt(double secs) {
        int t = (int) Math.max(0, secs);
        return String.format("%d:%02d", t / 60, t % 60);
    }

    /** Pinta la parte recorrida del slider (como en Material). */
    private void trackProgress(Slider s) {
        s.valueProperty().addListener((o, a, b) -> refreshProgress(s));
        s.maxProperty().addListener((o, a, b) -> refreshProgress(s));
    }

    private void refreshProgress(Slider s) {
        Node track = s.lookup(".track");
        if (track == null) return;
        double pct = s.getMax() > s.getMin()
                ? (s.getValue() - s.getMin()) / (s.getMax() - s.getMin()) * 100 : 0;
        track.setStyle(String.format(Locale.US,
                "-fx-background-color: linear-gradient(to right, %s %.1f%%, #49454F %.1f%%);",
                ACCENT, pct, pct));
    }

    /** Escribe la hoja de estilos en un archivo temporal y devuelve su URL. */
    private String writeCss() throws IOException {
        String css = """
                .root-pane { -fx-background-color:#141218; -fx-font-family:"Roboto","Segoe UI","System"; }
                .list-view { -fx-background-color:transparent; -fx-control-inner-background:#141218; -fx-padding:0 12 12 12; }
                .list-view .placeholder .label { -fx-text-fill:#938F99; }
                .list-cell { -fx-background-color:transparent; -fx-text-fill:#E6E1E5; -fx-padding:8 12; -fx-background-radius:16; }
                .list-cell:filled:hover { -fx-background-color:#211F26; }
                .list-cell:filled:selected { -fx-background-color:#2B2930; }
                .list-view .scroll-bar:vertical { -fx-background-color:transparent; }
                .list-view .scroll-bar .thumb { -fx-background-color:#49454F; -fx-background-radius:6; }
                .list-view .scroll-bar .increment-button, .list-view .scroll-bar .decrement-button { -fx-padding:0; }
                .slider .track { -fx-background-color:#49454F; -fx-background-radius:2; -fx-pref-height:4; }
                .slider .thumb { -fx-background-color:#D0BCFF; -fx-background-radius:8; -fx-pref-width:14; -fx-pref-height:14; }
                .icon-button { -fx-background-color:transparent; -fx-text-fill:#E6E1E5; -fx-font-size:20; -fx-background-radius:50; -fx-cursor:hand; -fx-min-width:48; -fx-min-height:48; }
                .icon-button:hover { -fx-background-color:#2B2930; }
                .fab { -fx-background-color:#D0BCFF; -fx-text-fill:#381E72; -fx-background-radius:22; -fx-font-size:22; -fx-cursor:hand; -fx-min-width:68; -fx-min-height:68; }
                .fab:hover { -fx-background-color:#E8DEF8; }
                .chip { -fx-background-color:transparent; -fx-border-color:#938F99; -fx-border-radius:10; -fx-background-radius:10; -fx-text-fill:#E6E1E5; -fx-cursor:hand; -fx-padding:7 14; }
                .chip:hover { -fx-background-color:#2B2930; }
                .menu-button.chip .label { -fx-text-fill:#E6E1E5; }
                .menu-button.chip .arrow-button { -fx-padding:0 0 0 6; }
                .menu-button.chip .arrow { -fx-background-color:#CAC4D0; }
                .text-field { -fx-background-color:#2B2930; -fx-text-fill:#E6E1E5; -fx-prompt-text-fill:#938F99; -fx-background-radius:14; -fx-highlight-fill:#4F378B; -fx-highlight-text-fill:#E6E1E5; -fx-padding:8 12; }
                .text-field:focused { -fx-border-color:#D0BCFF; -fx-border-radius:14; -fx-border-width:1; }
                .combo-box { -fx-background-color:#2B2930; -fx-background-radius:12; -fx-cursor:hand; }
                .combo-box .list-cell { -fx-text-fill:#E6E1E5; -fx-padding:6 12; }
                .combo-box .arrow-button { -fx-background-color:transparent; }
                .combo-box .arrow { -fx-background-color:#CAC4D0; }
                .combo-box-popup .list-view { -fx-background-color:#2B2930; -fx-control-inner-background:#2B2930; -fx-background-radius:12; -fx-padding:4; }
                .context-menu, .menu-button .context-menu { -fx-background-color:#2B2930; -fx-background-radius:10; }
                .menu-item { -fx-background-radius:8; }
                .menu-item .label { -fx-text-fill:#E6E1E5; }
                .menu-item:focused { -fx-background-color:#49454F; }
                .menu-item:disabled .label { -fx-text-fill:#938F99; }
                .dark-dialog { -fx-background-color:#1D1B20; }
                .dark-dialog .header-panel { -fx-background-color:#1D1B20; }
                .dark-dialog .header-panel .label { -fx-text-fill:#E6E1E5; -fx-font-size:15; }
                .dark-dialog .content.label { -fx-text-fill:#E6E1E5; }
                .dark-dialog .button { -fx-background-color:#2B2930; -fx-text-fill:#E6E1E5; -fx-background-radius:10; -fx-padding:7 16; }
                .dark-dialog .button:hover { -fx-background-color:#49454F; }
                .dark-dialog .button:default { -fx-background-color:#D0BCFF; -fx-text-fill:#381E72; }
                .tooltip { -fx-background-color:#49454F; -fx-text-fill:#E6E1E5; -fx-background-radius:8; }
                """;
        File f = File.createTempFile("reproductor", ".css");
        f.deleteOnExit();
        Files.writeString(f.toPath(), css, StandardCharsets.UTF_8);
        return f.toURI().toString();
    }

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        launch(args);
    }
}
