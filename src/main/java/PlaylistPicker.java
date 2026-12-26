import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Ventana para elegir (o crear) la lista de reproducción donde agregar una canción. */
public final class PlaylistPicker {

    public record Entry(String name, boolean has, boolean favorite) {
    }

    private PlaylistPicker() {
    }

    /**
     * @param onPick   se llama con el nombre de la lista elegida (la ventana se cierra).
     * @param onCreate crea una lista nueva con ese nombre y agrega la canción; devuelve
     *                 un mensaje de error (la ventana sigue abierta) o null si todo salió bien.
     */
    public static void show(Stage owner, String cssUrl, String songTitle, List<Entry> entries,
                            Consumer<String> onPick, Function<String, String> onCreate) {
        Stage st = new Stage();
        st.setTitle("Agregar a una lista");
        st.setAlwaysOnTop(true);
        if (owner != null && owner.isShowing()) {
            st.initOwner(owner);
            st.initModality(Modality.WINDOW_MODAL);
        }

        String shortTitle = songTitle.length() > 44 ? songTitle.substring(0, 43) + "…" : songTitle;
        Label head = new Label("Agregar «" + shortTitle + "» a:");
        head.setTextFill(Color.web("#E6E1E5"));
        head.setFont(Font.font("System", 15));
        head.setWrapText(true);

        ListView<Entry> lv = new ListView<>();
        lv.getItems().setAll(entries);
        lv.setPrefHeight(230);
        lv.setPlaceholder(new Label("Aún no hay listas"));
        lv.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(Entry e, boolean empty) {
                super.updateItem(e, empty);
                setText(empty || e == null ? null
                        : (e.favorite() ? "★  " : "♫  ") + e.name() + (e.has() ? "      ✓ ya está" : ""));
            }
        });
        if (!entries.isEmpty()) lv.getSelectionModel().select(0);
        VBox.setVgrow(lv, Priority.ALWAYS);

        Button add = new Button("Agregar a la lista elegida");
        add.getStyleClass().add("chip");
        add.setDisable(entries.isEmpty());
        Runnable pick = () -> {
            Entry e = lv.getSelectionModel().getSelectedItem();
            if (e == null) return;
            st.close();
            onPick.accept(e.name());
        };
        add.setOnAction(e -> pick.run());
        lv.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) pick.run();
        });

        Label or = new Label("…o crea una lista nueva con esta canción:");
        or.setTextFill(Color.web("#CAC4D0"));
        or.setFont(Font.font(12));
        TextField name = new TextField();
        name.setPromptText("Nombre de la nueva lista");
        HBox.setHgrow(name, Priority.ALWAYS);
        Button create = new Button("Crear y agregar");
        create.getStyleClass().add("chip");
        Label error = new Label("");
        error.setTextFill(Color.web("#F2B8B5"));
        error.setFont(Font.font(12));
        error.setWrapText(true);
        Runnable make = () -> {
            String n = name.getText() == null ? "" : name.getText().trim();
            if (n.isEmpty()) {
                error.setText("Escribe un nombre para la lista");
                return;
            }
            String err = onCreate.apply(n);
            if (err == null) st.close();
            else error.setText(err);
        };
        create.setOnAction(e -> make.run());
        name.setOnAction(e -> make.run());
        HBox newRow = new HBox(10, name, create);
        newRow.setAlignment(Pos.CENTER_LEFT);

        Button cancel = new Button("Cancelar");
        cancel.getStyleClass().add("chip");
        cancel.setOnAction(e -> st.close());
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox bottom = new HBox(10, add, sp, cancel);
        bottom.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10, head, lv, bottom, or, newRow, error);
        box.setPadding(new Insets(20));
        box.getStyleClass().add("root-pane");

        Scene sc = new Scene(box, 420, 520);
        sc.getStylesheets().add(cssUrl);
        sc.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) st.close();
        });
        st.setScene(sc);
        st.show();
        if (entries.isEmpty()) name.requestFocus();
    }
}
