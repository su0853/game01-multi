# game01-multi

Two-player co-op JavaFX platformer with WebSocket sync.
Converted from a single-player test project; multiplayer uses a lightweight
room-based model where one player hosts a `TestServer` and others join as
`TestClient`.

## Requirements

- JDK **22** or later (JavaFX 24.0.1 requires 22+)
- Maven 3.8+

## Run (Maven)

```bash
mvn clean javafx:run
```

Maven downloads JavaFX and all other dependencies from Maven Central on first
run; no manual SDK download required.

## Build a distributable jar

```bash
mvn clean package
```

Output: `target/game01-multi-0.1.0-SNAPSHOT.jar` (not self-contained; see the
`javafx-maven-plugin` docs or `jpackage` for a native installer).

## Fuzz testing (Jazzer)

Project ships with [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer)
pre-wired through `jazzer-junit`. Example target is
`test/com/game01/fuzz/JsonMessageFuzzTest.java`, which fuzzes the server's
JSON dispatch path from `TestServer.onMessage`.

**One quick run:**

```bash
mvn test -Dtest=JsonMessageFuzzTest
```

**Continuous fuzzing for 60 seconds:**

```bash
mvn test -Dtest=JsonMessageFuzzTest -Djazzer.max_duration=60
```

**How to add a new fuzz target:**

1. Add a class under `test/com/game01/fuzz/`
2. Mark a method with `@FuzzTest` and accept either `String`, `byte[]` or
   `FuzzedDataProvider` as the single parameter
3. Inside the method call the code you want to fuzz; any uncaught exception
   (except the ones you explicitly ignore) is reported as a finding

## Project layout

```
src/                       Main Java sources (Eclipse-style flat layout)
  com/game01/              Game code
    Main.java              JavaFX entry point
    SceneManager.java      Scene switch + controller injection
    controller/            FXML controllers
    character/             GameCharacter + subclasses
    platform/              BasePlatform + subclasses
    map/                   MapController (loads platforms from FXML)
    network/               TestServer / TestClient (WebSocket)
test/                      Test & fuzz sources
resources/                 FXML, CSS, images (resource root on classpath)
pom.xml                    Maven build
module-info.java           JPMS module declaration (requires javafx.*, gson, …)
```

## Eclipse import

Right-click project → **Configure → Convert to Maven Project**. m2e will
regenerate `.classpath` from `pom.xml`; the pre-existing `.classpath` with
absolute paths becomes obsolete after this step.

## Known issues

- Platforms in multiplayer mode are hard-coded inside
  `GameSceneControllerMulti.initialize()` instead of loaded from `map.fxml`
  via `MapController.loadPlatforms()`. The root cause is a reparent bug
  (moving FXML children to a new parent empties `mapPane.getChildren()`
  before `loadPlatforms()` is called). Fix planned.
- `StartScene.fxml` and `RankingScene.fxml` exist but are not registered in
  `Main.java`'s `SceneManager`.
