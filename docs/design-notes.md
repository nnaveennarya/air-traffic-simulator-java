# Design Notes

## Overview

The application models a fixed collection of airports and aircraft. Each origin airport has an independent flight-request source. Requests are read asynchronously and passed to a central dispatcher, which assigns an available aircraft or stores the request in a per-airport backlog.

## Threading Model

### Request generation and ingestion

Every origin airport owns:

- one request-generator thread;
- one reader thread that parses destination IDs; and
- access to the shared blocking queue.

The blocking queue separates producers from the dispatcher and allows request readers to wait efficiently when the consumer is busy.

### Dispatching

A single dispatcher consumes requests from the queue. It removes an available aircraft from the origin airport's concurrent queue. When no aircraft is available, the request is placed into that airport's backlog.

### Flight execution

Aircraft movement tasks run through an executor service. Each task calculates progress from elapsed time, updates the aircraft position, and schedules visual updates on the JavaFX application thread.

### Servicing

After landing, aircraft servicing runs as a separate executor task. This permits multiple aircraft to be serviced at the same time without blocking flight dispatch or movement.

## Thread Safety

- `AtomicBoolean` controls the simulation lifecycle.
- `AtomicInteger` stores live counters.
- `LinkedBlockingQueue` transfers requests between threads.
- `ConcurrentHashMap` stores per-airport concurrent queues.
- `ConcurrentLinkedQueue` stores available aircraft and pending requests.
- Volatile aircraft fields provide visibility for frequently read state.
- JavaFX controls are changed only through `Platform.runLater`.

## Graceful Shutdown

Ending the simulation clears the running flag, interrupts request threads, stops accepting new executor tasks, and waits for active work to finish. A bounded fallback calls `shutdownNow()` if the worker pool cannot terminate within the configured deadline.

## Main Components

- `App` — JavaFX application and simulation controls
- `SimulationController` — lifecycle, dispatching, movement, servicing, and statistics
- `Airport` — immutable airport coordinates
- `Plane` — mutable aircraft state and icon association
- `FlightRequest` — immutable origin/destination request
- `GridArea` and `GridAreaIcon` — map rendering
- `StandardFlightRequests` — asynchronous destination generation
- `StandardPlaneServicing` — simulated aircraft servicing
