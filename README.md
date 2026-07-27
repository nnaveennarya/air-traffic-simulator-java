# Air Traffic Simulator

A multithreaded JavaFX simulation that coordinates airports, aircraft, flight requests, and aircraft servicing on a live map.

## Features

- Configurable map dimensions, airport count, planes per airport, and aircraft speed
- Random airport placement with unique airport and aircraft identifiers
- Live aircraft movement with frequent JavaFX position updates
- Asynchronous flight-request generation for every origin airport
- Blocking-queue based communication between request readers and the dispatcher
- Concurrent flight and servicing tasks managed by an executor service
- Per-airport request backlogs when no aircraft are immediately available
- Live departure and landing messages
- Real-time statistics for aircraft in flight, aircraft in service, and completed trips
- Graceful simulation shutdown without terminating the application

## Concurrency Design

The simulator separates responsibilities across multiple threads:

1. Flight-request generator threads produce destination IDs.
2. Reader threads convert those values into immutable flight requests.
3. A `LinkedBlockingQueue` transfers requests to the dispatcher.
4. The dispatcher assigns available aircraft or stores requests in an airport backlog.
5. An executor service runs flight movement and aircraft servicing concurrently.
6. JavaFX updates are marshalled to the application thread with `Platform.runLater`.

More details are available in [docs/design-notes.md](docs/design-notes.md).

## Technologies

- Java 21
- JavaFX 21
- Gradle
- Java concurrency utilities
- PMD

## Project Structure

```text
air-traffic-simulator-java/
├── app/
│   └── src/main/
│       ├── java/
│       └── resources/
├── comms/
│   └── src/main/java/
├── docs/
│   ├── diagrams/
│   └── samples/
├── build.gradle
├── settings.gradle
└── saed-pmd-rules.xml
```

## Run the Application

### Windows

```powershell
.\gradlew.bat clean check
.\gradlew.bat :app:run
```

### macOS or Linux

```bash
chmod +x gradlew
./gradlew clean check
./gradlew :app:run
```

The first build requires internet access so Gradle can download JavaFX and build dependencies.

## Using the Simulator

1. Set the map width and height.
2. Choose the number of airports and planes per airport.
3. Set the aircraft speed.
4. Select **Start**.
5. Watch aircraft move between airports while requests and servicing run concurrently.
6. Select **End** to stop the simulation gracefully.

## Documentation

- [Design notes](docs/design-notes.md)
- [Threading architecture](docs/diagrams/threading-architecture.png)
- [Class overview](docs/diagrams/class-overview.png)
- [Sample event log](docs/samples/sample-event-log.txt)
