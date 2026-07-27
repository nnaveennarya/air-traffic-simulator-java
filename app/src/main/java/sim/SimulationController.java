/**
 * Coordinates flight requests, aircraft movement, servicing, statistics,
 * and JavaFX updates for the air traffic simulation.
 *
 * <p>A blocking queue decouples flight-request readers from dispatching,
 * while an executor service runs independent flight and servicing tasks.
 * JavaFX controls are updated only through the application thread.</p>
 */

package sim;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import edu.curtin.saed.assignment1.GridArea;
import edu.curtin.saed.assignment1.GridAreaIcon;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.image.Image;
import model.Airport;
import model.FlightRequest;
import model.Plane;
import model.PlaneState;

/**
 * Coordinates the simulation. Uses ONLY the provided data classes and the
 * unmodified comms classes (StandardFlightRequests / StandardPlaneServicing).
 */
public final class SimulationController
{
    // If plane.png points UP naturally, use +90.0. If it points RIGHT, use 0.0.
    private static final double PLANE_ROT_OFFSET = 90.0;

    // Keep icons (and their captions) comfortably inside the grid edges (in grid cells).
    // 0.65 keeps both the image and its caption clear of the border.
    private static final double ICON_MARGIN_CELLS = 0.65;

    // Immutable config (logical grid size & sim parameters)
    private final double mapWidth, mapHeight;
    private final int nAirports, planesPerAirport;
    private final double planeSpeedUnitsPerSecond;

    // UI
    private final GridArea gridArea;
    private final TextArea logArea;
    private final Label statusLabel;

    // Images
    private final Image airportImage;
    private final Image planeImage;

    // World state
    private final List<Airport> airports = new ArrayList<>();
    private final Map<Integer, ConcurrentLinkedQueue<Plane>> onGroundByAirport = new ConcurrentHashMap<>();
    private final Map<Integer, ConcurrentLinkedQueue<FlightRequest>> backlogByOrigin = new ConcurrentHashMap<>();
    private final List<Plane> allPlanes = new CopyOnWriteArrayList<>();

    // Concurrency
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final BlockingQueue<FlightRequest> requestQueue = new LinkedBlockingQueue<>();
    private final List<Thread> requestGenerators = new ArrayList<>();
    private final List<Thread> requestReaders = new ArrayList<>();
    private ExecutorService workerPool;

    // Stats
    private final AtomicInteger inFlight = new AtomicInteger(0);
    private final AtomicInteger inService = new AtomicInteger(0);
    private final AtomicInteger completedTrips = new AtomicInteger(0);

    private final Random rng = new Random();

    public SimulationController(
            GridArea gridArea,
            TextArea logArea,
            Label statusLabel,
            double mapWidth,
            double mapHeight,
            int nAirports,
            int planesPerAirport,
            double planeSpeedUnitsPerSecond)
    {
        this.gridArea = Objects.requireNonNull(gridArea);
        this.logArea = Objects.requireNonNull(logArea);
        this.statusLabel = Objects.requireNonNull(statusLabel);
        this.mapWidth = mapWidth;
        this.mapHeight = mapHeight;
        this.nAirports = nAirports;
        this.planesPerAirport = planesPerAirport;
        this.planeSpeedUnitsPerSecond = planeSpeedUnitsPerSecond;

        this.airportImage = new Image(Objects.requireNonNull(getClass().getResourceAsStream("/airport.png")));
        this.planeImage   = new Image(Objects.requireNonNull(getClass().getResourceAsStream("/plane.png")));
    }

    // ---------- safe grid helpers (everything stays inside an inset rectangle) ----------
    private double rawMaxX() { return Math.max(0.0, mapWidth  - 1.0); }
    private double rawMaxY() { return Math.max(0.0, mapHeight - 1.0); }

    private double safeMinX() { return ICON_MARGIN_CELLS; }
    private double safeMinY() { return ICON_MARGIN_CELLS; }
    private double safeMaxX()
    {
        return Math.max(ICON_MARGIN_CELLS, rawMaxX() - ICON_MARGIN_CELLS);
    }
    private double safeMaxY()
    {
        return Math.max(ICON_MARGIN_CELLS, rawMaxY() - ICON_MARGIN_CELLS);
    }

    private double clampSafeX(double x)
    {
        double min = safeMinX(), max = safeMaxX();
        // Degenerate case: if margin consumes the area (tiny W), fall back to mid cell
        if (max < min) { return rawMaxX() / 2.0; }
        return Math.max(min, Math.min(x, max));
    }
    private double clampSafeY(double y)
    {
        double min = safeMinY(), max = safeMaxY();
        if (max < min) { return rawMaxY() / 2.0; }
        return Math.max(min, Math.min(y, max));
    }

    private double randomSafeX()
    {
        double min = safeMinX(), max = safeMaxX();
        if (max < min) { return rawMaxX() / 2.0; }
        return min + rng.nextDouble() * (max - min);
    }
    private double randomSafeY()
    {
        double min = safeMinY(), max = safeMaxY();
        if (max < min) { return rawMaxY() / 2.0; }
        return min + rng.nextDouble() * (max - min);
    }

    private static double headingDeg(double dx, double dy)
    {
        double ang = Math.toDegrees(Math.atan2(dy, dx)) + PLANE_ROT_OFFSET;
        if (ang > 180.0)  { ang -= 360.0; }
        if (ang <= -180.0){ ang += 360.0; }
        return ang;
    }

    // ---------------
    // Lifecycle
    // -----------

    /**
     * Starts a new simulation run:
     *    Builds world entities and icons
     *  Sets up worker pool
     *   Spawns per-origin request generator and reader threads
     *   Launches dispatcher and status update loops on the worker pool
     */
    public void start()
    {
        if (running.getAndSet(true)) { return; }

        buildWorld();
        gridArea.setGridLines(true);

        workerPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "sim-worker");
            t.setDaemon(true);
            return t;
        });

        // One request generator + reader per origin airport
        for (int origin = 0; origin < nAirports; origin++)
        {
            final int originId = origin;

            final edu.curtin.saed.assignment1.StandardFlightRequests sfr =
                    new edu.curtin.saed.assignment1.StandardFlightRequests(nAirports, originId);

            Thread gen = new Thread(() -> {
                try { sfr.go(); } catch (InterruptedException ignored) { }
            }, "requests-gen-" + originId);
            gen.setDaemon(true);

            final BufferedReader br = sfr.getBufferedReader();
            Thread reader = new Thread(() -> readRequestsLoop(originId, br), "requests-read-" + originId);
            reader.setDaemon(true);

            requestGenerators.add(gen);
            requestReaders.add(reader);
            gen.start();
            reader.start();
        }

        workerPool.execute(this::dispatchLoop);
        workerPool.execute(this::statusLoop);
    }
    /**
     * signals the simulation to end:
     *    Interrupts request readers/generators
     *   gracefully shuts down the worker pool with a deadline
     *  logs termination
     */

    public void end()
    {
        if (!running.getAndSet(false)) { return; }

        requestReaders.forEach(Thread::interrupt);
        requestGenerators.forEach(Thread::interrupt);

        if (workerPool != null)
        {
            workerPool.shutdown(); // stop accepting new tasks
            try
            {
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (!workerPool.awaitTermination(1, TimeUnit.SECONDS))
                {
                    if (System.nanoTime() >= deadline)
                    {
                        appendLog("Forcing worker shutdown...");
                        workerPool.shutdownNow();
                        boolean terminated = workerPool.awaitTermination(2, TimeUnit.SECONDS);
                        if (!terminated) { appendLog("Worker pool did not terminate cleanly."); }
                        break;
                    }
                }
            }
            catch (InterruptedException ie)
            {
                workerPool.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        appendLog("Simulation ended.");
    }

    public void shutdown() { end(); }

    // ------------------------------------
    // World setup (ALL coordinates forced inside the safe inset)
    // --------------------
    /**
     * Initializes airports and planes, resets stats and collections, clears UI icons,
     * and places all entities within the safe drawable inset to avoid edge overlap.
     */

    private void buildWorld()
    {
        airports.clear();
        allPlanes.clear();
        onGroundByAirport.clear();
        backlogByOrigin.clear();
        inFlight.set(0);
        inService.set(0);
        completedTrips.set(0);

        gridArea.getIcons().clear();

        // Airports (always visible, positions inside safe area)
        for (int a = 0; a < nAirports; a++)
        {
            double x = randomSafeX();
            double y = randomSafeY();

            Airport ap = new Airport(a, x, y);
            airports.add(ap);

            GridAreaIcon ai = new GridAreaIcon(x, y, 0.0, 1.0, airportImage, "A" + a);
            ai.setShown(true);
            gridArea.getIcons().add(ai);

            onGroundByAirport.put(a, new ConcurrentLinkedQueue<>());
            backlogByOrigin.put(a, new ConcurrentLinkedQueue<>());
        }

        // Planes exist but are hidden while on ground (at airport positions inside safe area)
        int nextPlaneId = 0;
        for (Airport ap : airports)
        {
            double ax = clampSafeX(ap.getX());
            double ay = clampSafeY(ap.getY());

            for (int i = 0; i < planesPerAirport; i++)
            {
                Plane p = new Plane(nextPlaneId++, ap.getId(), ax, ay);
                GridAreaIcon pi = new GridAreaIcon(ax, ay, 0.0, 1.0, planeImage, "P" + p.getId());
                pi.setShown(false); // only shown in-flight
                p.setIcon(pi);

                allPlanes.add(p);
                onGroundByAirport.get(ap.getId()).add(p);
                gridArea.getIcons().add(pi);
            }
        }

        Platform.runLater(gridArea::requestLayout);
        appendLog("World created: " + nAirports + " airports; " + allPlanes.size() + " planes.");
    }

    // --------------------------------------------------
    // I/O loops (read flight requests from comms)
    // ----------------------------

    /**
     * Continuously reads destination lines from the comms BufferedReader for a given origin.
     * Valid lines are converted to FlightRequest and enqueued. Busy-waits lightly when EOF
     * is temporarily observed, and exits on interruption.
     */

    @SuppressWarnings("BusyWait")
    private void readRequestsLoop(int origin, BufferedReader br)
    {
        try
        {
            while (true)
            {
                if (!running.get()) { return; }
                String line = br.readLine();
                if (line == null) { Thread.sleep(50); continue; }
                line = line.trim();
                if (line.isEmpty()) { continue; }
                int dest;
                try { dest = Integer.parseInt(line); }
                catch (NumberFormatException nfe) { appendLog("Bad request \"" + line + "\" from A" + origin); continue; }
                if (dest == origin || dest < 0 || dest >= nAirports) { continue; }
                requestQueue.put(new FlightRequest(origin, dest));
            }
        }
        catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
        catch (IOException ioe) { appendLog("I/O error reading A" + origin + ": " + ioe.getMessage()); }
    }

    // ------------
    // Dispatching
    // ----------------------------------
    /**
     * Central dispatcher loop:
     *   - Polls the request queue
     *   - If a plane is available at the origin, dispatches immediately
     *   - Otherwise, pushes the request into the origin-specific backlog
     */

    private void dispatchLoop()
    {
        while (running.get())
        {
            try
            {
                FlightRequest req = requestQueue.poll(100, TimeUnit.MILLISECONDS);
                if (req == null) { continue; }

                Plane plane = onGroundByAirport
                        .getOrDefault(req.origin(), new ConcurrentLinkedQueue<>())
                        .poll();

                if (plane != null)
                {
                    dispatchFlight(plane, req.origin(), req.dest());
                }
                else
                {
                    backlogByOrigin.get(req.origin()).add(req);
                }
            }
            catch (InterruptedException ie)
            {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Prepares and launches a plane for a specific request:
     *   - Sets state and stats
     *   - Computes trajectory and duration
     *   - Shows and orients the icon
     *   - Schedules the flight task on the worker pool
     */

    private void tryDrainBacklog(int airportId)
    {
        var backlog = backlogByOrigin.get(airportId);
        if (backlog == null) { return; }
        FlightRequest req = backlog.poll();
        if (req != null)
        {
            Plane plane = onGroundByAirport.get(airportId).poll();
            if (plane != null) { dispatchFlight(plane, req.origin(), req.dest()); }
            else { backlog.add(req); }
        }
    }

    private void dispatchFlight(Plane plane, int origin, int dest)
    {
        plane.setState(PlaneState.IN_FLIGHT);
        plane.setCurrentAirportId(origin);

        appendLog("Departure: P" + plane.getId() + " A" + origin + " -> A" + dest);
        inFlight.incrementAndGet();

        Airport from = airports.get(origin);
        Airport to   = airports.get(dest);

        final double dx = to.getX() - from.getX();
        final double dy = to.getY() - from.getY();
        final double distance = Math.hypot(dx, dy);
        final double durationSec = Math.max(0.001, distance / planeSpeedUnitsPerSecond);

        final double startX = clampSafeX(from.getX());
        final double startY = clampSafeY(from.getY());

        // Initial heading
        final double initialHeading = headingDeg(dx, dy);

        Platform.runLater(() -> {
            plane.getIcon().setShown(true);     // visible only in-flight
            plane.getIcon().setRotation(initialHeading);
            plane.getIcon().setPosition(plane.getX(), plane.getY());
            gridArea.requestLayout();
        });

        workerPool.execute(() -> flyPlane(plane, startX, startY, dx, dy, durationSec, dest, initialHeading));
    }

    /**
     * Flight task:
     *   - Interpolates plane position from start to destination over durationSec
     *   - Clamps every tick to the safe inset
     *   - Updates the UI at ~20 Hz with position and live heading
     *   - On arrival: hides icon, snaps to airport, triggers servicing asynchronously
     */

    @SuppressWarnings("BusyWait")
    private void flyPlane(Plane plane,
                          double startX, double startY,
                          double dx, double dy,
                          double durationSec,
                          int dest,
                          double lastKnownHeading)
    {
        long startNanos = System.nanoTime();
        long lastUpdate = startNanos;

        while (running.get())
        {
            long now = System.nanoTime();
            double elapsedSec = (now - startNanos) / 1_000_000_000.0;
            double t = Math.min(1.0, elapsedSec / durationSec);

            final double prevX = plane.getX();
            final double prevY = plane.getY();

            double x = startX + dx * t;
            double y = startY + dy * t;

            // Clamp to safe inset every tick
            x = clampSafeX(x);
            y = clampSafeY(y);

            plane.setX(x);
            plane.setY(y);

            // Live heading from actual step
            double stepDx = x - prevX;
            double stepDy = y - prevY;
            double liveHeading = (Math.abs(stepDx) < 1e-9 && Math.abs(stepDy) < 1e-9)
                    ? lastKnownHeading
                    : headingDeg(stepDx, stepDy);
            lastKnownHeading = liveHeading;

            // ~20 Hz UI updates
            if ((now - lastUpdate) >= 50_000_000L)
            {
                lastUpdate = now;
                final double fx = x, fy = y, fHead = liveHeading;
                Platform.runLater(() -> {
                    plane.getIcon().setPosition(fx, fy);
                    plane.getIcon().setRotation(fHead);
                    gridArea.requestLayout();
                });
            }

            if (t >= 1.0) { break; }
            try { Thread.sleep(10); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
        }

        if (!running.get()) { return; }

        inFlight.decrementAndGet();
        appendLog("Landing:  P" + plane.getId() + " at A" + dest);

        // SNAP to exact (safe) airport position and HIDE immediately
        Airport to = airports.get(dest);
        double ax = clampSafeX(to.getX());
        double ay = clampSafeY(to.getY());
        plane.setX(ax);
        plane.setY(ay);
        plane.setCurrentAirportId(dest);

        Platform.runLater(() -> {
            plane.getIcon().setShown(false);      // hide as soon as it’s on the ground
            plane.getIcon().setPosition(ax, ay);  // keep icon in sync anyway
            gridArea.requestLayout();
        });

        // Now service while hidden
        plane.setState(PlaneState.IN_SERVICE);
        inService.incrementAndGet();

        workerPool.execute(() -> {
            try {
                edu.curtin.saed.assignment1.StandardPlaneServicing.service(dest, plane.getId());
            }
            catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            finally
            {
                inService.decrementAndGet();
                if (running.get()) { completedTrips.incrementAndGet(); }

                plane.setState(PlaneState.ON_GROUND);
                onGroundByAirport.get(dest).add(plane);

                if (running.get()) { tryDrainBacklog(dest); }
            }
        });
    }

    // -------------------------------------------------------------------------------------------------
    // UI helpers
    // --------------------------------------------------
    /**
     * Periodically refreshes the status label with live counters while the simulation is running.
     * Uses a lightweight sleep to avoid busy looping and updates on the JavaFX thread.
     */
    @SuppressWarnings("BusyWait")
    private void statusLoop()
    {
        while (running.get())
        {
            Platform.runLater(() -> statusLabel.setText(
                    "In-flight: " + inFlight.get()
                            + "    In service: " + inService.get()
                            + "    Completed trips: " + completedTrips.get()
            ));
            try { Thread.sleep(200); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
        }
    }

    /**
     * Appends a line to the log text area on the JavaFX Application Thread.
     * Keeps UI updates serialized and avoids cross-thread violations.
     */

    private void appendLog(String msg)
    {
        Platform.runLater(() -> logArea.appendText(msg + System.lineSeparator()));
    }
}
