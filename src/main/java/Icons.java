import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;

/** Iconos vectoriales (cuadrícula de 24 px, estilo Material) para los botones del reproductor. */
public final class Icons {

    private Icons() {
    }

    public static final String PLAY = "M8 5v14l11-7z";
    public static final String PAUSE = "M6 19h4V5H6v14zm8-14v14h4V5h-4z";
    public static final String PREV = "M6 6h2v12H6zm3.5 6l8.5 6V6z";
    public static final String NEXT = "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z";
    public static final String STAR = "M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z";
    public static final String STAR_OUTLINE = "M22 9.24l-7.19-.62L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21 12 17.27 18.18 21l-1.63-7.03L22 9.24zM12 15.4l-3.76 2.27 1-4.28-3.32-2.88 4.38-.38L12 6.1l1.71 4.04 4.38.38-3.32 2.88 1 4.28L12 15.4z";
    public static final String ADD = "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z";
    /** Repetir lista: flecha circular que apunta a su propio inicio. */
    public static final String REPEAT = "M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4z";
    /** Repetir la canción actual: el mismo icono con un 1 dentro. */
    public static final String REPEAT_ONE = "M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4zm-4-2V9h-1l-2 1v1h1.5v4H13z";
    /** Aleatorio: dos flechas que se cruzan y siguen paralelas hacia la derecha. */
    public static final String SHUFFLE = "M10.59 9.17L5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5zm.33 9.41l-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z";
    /** En orden de lista: dos flechas paralelas hacia la derecha. */
    public static final String ORDER = "M3 6H15V3.5L21 7L15 10.5V8H3Z M3 16H15V13.5L21 17L15 20.5V18H3Z";
    public static final String VOLUME = "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z";
    public static final String VOLUME_OFF = "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z";
    public static final String DOWNLOAD = "M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z";

    public static final Color LIGHT = Color.web("#E6E1E5");
    public static final Color DIM = Color.web("#938F99");
    public static final Color ACCENT = Color.web("#D0BCFF");
    public static final Color ON_ACCENT = Color.web("#381E72");

    /** Crea un icono cuadrado de {@code size} px a partir de un trazado SVG de 24x24. */
    public static Pane make(String path, double size, Color color) {
        SVGPath p = new SVGPath();
        p.setContent(path);
        p.setFill(color);
        double k = size / 24.0;
        p.getTransforms().add(new Scale(k, k, 0, 0));
        Pane box = new Pane(p);
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        return box;
    }

    public static void setPath(Pane icon, String path) {
        ((SVGPath) icon.getChildren().get(0)).setContent(path);
    }

    public static void setColor(Pane icon, Color color) {
        ((SVGPath) icon.getChildren().get(0)).setFill(color);
    }

    /** Botón solo con icono. */
    public static Button button(Pane icon, String styleClass) {
        Button b = new Button();
        b.setGraphic(icon);
        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        b.getStyleClass().add(styleClass);
        b.setFocusTraversable(false);
        return b;
    }
}
