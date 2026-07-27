/**
 * JavaFX entry point for the air traffic simulator.
 *
 * <p>The application builds the user interface, validates simulation
 * parameters, and delegates simulation lifecycle operations to
 * {@code SimulationController}.</p>
 */

package edu.curtin.saed.assignment1;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.event.Event;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import sim.SimulationController;

/**
 * CLASS    : App
 * ROLE     : Top-level JavaFX Application
 *            - creates ui controls (toolbar, parameter panel, split pane with GridArea and log)
 *            - applying a background map image to the grid
 *            - validating parameters before starting a simulation
 *            - wiring start/end buttons to SimulationController lifecycle
 *            - Enforcing a fixed divider position between grid and log

 * COLLABORATORS
 *   gridArea: custom pane that renders the simulation grid/planes
 *     simulationController : owns simulation threads, updates ui and log via callbacks
 */

public class App extends Application
{
    //Default simulation configuration (window/grid size, airports, planes, speed)
    private static final double DEFAULT_W  = 12.0;
    private static final double DEFAULT_H  = 12.0;
    private static final int    DEFAULT_NA = 10;
    private static final int    DEFAULT_NP = 10;
    private static final double DEFAULT_S  = 1.2;

    // Name of the background image in resources/
    private static final String MAP_IMAGE_RESOURCE = "/map.png";

    // Locked divider position (grid | log)
    private static final double LOCKED_DIVIDER_POS = 0.75;

    private SimulationController controller;

    // UI we keep around
    private SplitPane split;
    private TextArea  log;
    private Label     status;

    // Input controls
    private Spinner<Double>  wSpin, hSpin, sSpin;
    private Spinner<Integer> naSpin, npSpin;

    public static void main(String[] args) { launch(); }

    @Override
    public void start(Stage stage)
    {
        // ---------- Top toolbar ----------
        var startBtn = new Button("Start");
        var endBtn   = new Button("End");
        status       = new Label("Ready.");
        var toolbar  = new ToolBar(startBtn, endBtn, new Separator(), status);

        // ---------- Parameter strip (W, H, NA, NP, S) ----------
        wSpin  = new Spinner<>(new SpinnerValueFactory.DoubleSpinnerValueFactory(0.1, 1000.0, DEFAULT_W, 0.1));
        hSpin  = new Spinner<>(new SpinnerValueFactory.DoubleSpinnerValueFactory(0.1, 1000.0, DEFAULT_H, 0.1));
        naSpin = new Spinner<>(new SpinnerValueFactory.IntegerSpinnerValueFactory(2, 1000, DEFAULT_NA, 1));
        npSpin = new Spinner<>(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 1000, DEFAULT_NP, 1));
        sSpin  = new Spinner<>(new SpinnerValueFactory.DoubleSpinnerValueFactory(0.1, 100.0, DEFAULT_S, 0.1));
        wSpin.setEditable(true);
        hSpin.setEditable(true);
        sSpin.setEditable(true);

        var params = new HBox(
                8,
                new Label("W:"),  wSpin,
                new Label("H:"),  hSpin,
                new Label("NA:"), naSpin,
                new Label("NP:"), npSpin,
                new Label("S:"),  sSpin
        );
        params.setPadding(new Insets(6, 10, 6, 10));

        // ---------- Center split (GridArea | Log) ----------
        var area = new GridArea(DEFAULT_W, DEFAULT_H);
        applyBackground(area); // background image

        log = new TextArea();
        log.setEditable(false);

        split = new SplitPane(area, log);
        lockDivider(split); // lock once at startup

        // ---------- Root ----------
        var root = new BorderPane();
        root.setTop(new VBoxLike(toolbar, params)); // simple VBox replacement
        root.setCenter(split);

        stage.setTitle("Air Traffic Simulator");
        stage.setScene(new Scene(root, 1200, 900));
        stage.show();

        // ---------- Actions ----------
        endBtn.setDisable(true);

        startBtn.setOnAction(e -> {
            if (!validateInputs()) { return; }

            double W  = wSpin.getValue();
            double H  = hSpin.getValue();
            int    NA = naSpin.getValue();
            int    NP = npSpin.getValue();
            double S  = sSpin.getValue();

            // Swap in a NEW GridArea with user W,H (GridArea has no setters)
            var newArea = new GridArea(W, H);
            applyBackground(newArea);
            split.getItems().set(0, newArea);

            // Re-lock the divider after the swap
            lockDivider(split);

            // New controller bound to this area and parameters
            controller = new SimulationController(newArea, log, status, W, H, NA, NP, S);
            controller.start();

            startBtn.setDisable(true);
            endBtn.setDisable(false);
            status.setText("Running...");
        });

        endBtn.setOnAction(e -> {
            if (controller != null) {
                controller.end();
            }
            startBtn.setDisable(false);
            endBtn.setDisable(true);
            status.setText("Stopped.");
        });

        stage.setOnCloseRequest(e -> {
            if (controller != null) { controller.shutdown(); }
            Platform.exit();
        });
    }

    /**
     * Validate spinner values against simulation constraints.
     * returns false and sets a status   message if any constraint is violated.
     */

    private boolean validateInputs()
    {
        double W = wSpin.getValue();
        double H = hSpin.getValue();
        int NA   = naSpin.getValue();
        int NP   = npSpin.getValue();
        double S = sSpin.getValue();

        if (W <= 0.0) { status.setText("W must be > 0.0"); return false; }
        if (H <= 0.0) { status.setText("H must be > 0.0"); return false; }
        if (NA < 2)   { status.setText("NA must be >= 2"); return false; }
        if (NP < 1)   { status.setText("NP must be >= 1"); return false; }
        if (S  <= 0.0){ status.setText("S must be > 0.0"); return false; }
        status.setText("Ready.");
        return true;
    }

    /**
     * apply the map image as the GridArea background using CSS.
     * (Canvas in GridArea is transparent, so the Pane's background shows through.)
     */
    private void applyBackground(GridArea area)
    {
        var url = App.class.getResource(MAP_IMAGE_RESOURCE);
        if (url != null)
        {
            String css = "-fx-background-image: url('" + url.toExternalForm() + "');"
                    + "-fx-background-size: cover;"
                    + "-fx-background-position: center center;"
                    + "-fx-background-repeat: no-repeat;";
            area.setStyle(css);
        }
        else
        {
            // Fallback to solid green if the image isn't present
            area.setStyle("-fx-background-color: #006000;");
        }
    }

    /**
     * Locks the SplitPane divider at a fixed position and prevents dragging.
     * Reapplies guards whenever the skin or items change.
     */
    private static void lockDivider(SplitPane sp)
    {
        final double pos = LOCKED_DIVIDER_POS;

        // Set desired position now
        sp.setDividerPositions(pos);

        // Snap back to position if something nudges it
        var divider = sp.getDividers().getFirst();
        divider.positionProperty().addListener((obs, oldV, newV) -> {
            if (Math.abs(newV.doubleValue() - pos) > 1e-6) {
                Platform.runLater(() -> divider.setPosition(pos));
            }
        });

        // Consume mouse events on the actual divider nodes so it can't be dragged
        Runnable guardDrag = () -> {
            for (Node d : sp.lookupAll(".split-pane-divider")) {
                d.addEventFilter(MouseEvent.MOUSE_PRESSED,  Event::consume);
                d.addEventFilter(MouseEvent.MOUSE_DRAGGED,  Event::consume);
                d.addEventFilter(MouseEvent.MOUSE_RELEASED, Event::consume);
            }
        };

        // Apply now and whenever the skin/items/scene change (dividers can be rebuilt)
        Platform.runLater(guardDrag);
        sp.skinProperty().addListener((o, a, b) -> Platform.runLater(guardDrag));
        sp.getItems().addListener((ListChangeListener<Node>) c -> Platform.runLater(guardDrag));
        sp.sceneProperty().addListener((o, a, b) -> { if (b != null) Platform.runLater(guardDrag); });
    }

    /**
     * Small helper to stack nodes vertically without importing VBox directly.
     * avoids adding another import while keeping layout code  readable.
     */
    private static final class VBoxLike extends BorderPane
    {
        VBoxLike(javafx.scene.Node top, javafx.scene.Node below)
        {
            var box = new javafx.scene.layout.VBox();
            box.getChildren().addAll(top, below);
            setTop(box);
        }
    }
}
