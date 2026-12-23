# RubyDung-Mod

RubyDung-Mod is the gameplay-modification project for the original RubyDung / rd-132211 prototype. The original game JAR is treated as an input and must not be modified. This project is separate from Vintage.

## Title screen and world setup

`src/main/java/rubydung/mod/RubyDungTitleScreen.java` contains the title-screen controller and world-creation settings.

The menu flow includes:

- **Play** opens world selection.
- **Classic** selects the original RubyDung world.
- **Default** selects an infinite generated world.
- **Flat** selects an infinite flat world.
- **Customize** lets the host edit the world name, seed behavior, seed value, and flat-layer count.
- **Options** delegates to the host's options screen.
- **Quit** delegates shutdown to the host.

The controller passes a `WorldSettings` snapshot to `Host.startWorld(...)`. The host must implement the actual world loading/generation behavior for each `WorldType`; this class defines the menu choices and settings but does not itself implement infinite terrain generation.


### Compact Bedrock-inspired storage

The preferred storage implementation is `RubyDungBedrockWorldStore.java`. It uses LevelDB (via the pure-Java iq80 implementation) to store a compact RubyDung-specific world snapshot in a database directory under each save. This follows Bedrock's broad database-backed approach, but it is **not compatible with Minecraft Bedrock save files**. The LevelDB dependency is declared in `pom.xml`.

The store supports create/list/load/save/rename/delete and stores world metadata separately from the LevelDB data. It currently stores a snapshot of block coordinates/IDs and player position/rotation as one versioned value. A future chunk-key layout can make updates more granular as the world engine grows. The existing `RubyDungWorldStore` binary-file class remains as the initial storage prototype; new integration should use `RubyDungBedrockWorldStore`.

The actual game adapter still needs to translate RubyDung's live level and player state into the snapshot model. The save API is not yet connected to the title screen or original game loop, and no runtime build/test has been performed yet.

### Integration boundary

Create a `RubyDungTitleScreen` and call `render(host)` while the game's render context is active. Implement `RubyDungTitleScreen.Host` to draw text/buttons, collect input, open options, start the selected world, and quit. This adapter boundary is intentional: the repository currently has no game bootstrap or screen hook, so the controller is not yet automatically displayed by the original JAR.


### World saving and loading API

`src/main/java/rubydung/mod/RubyDungWorldStore.java` adds a versioned save store. Construct it with the game's data directory; saves are placed in its `saves/` subdirectory. It supports creating, listing, loading, saving, renaming, and deleting worlds by stable ID. Each save has metadata in `world.properties` and a versioned `world.dat` snapshot. Writes use temporary files and replace the destination after the write completes.

The storage API uses a game-independent `WorldData` snapshot containing block coordinates/IDs and player position/rotation. A game adapter must convert the real RubyDung level to and from this snapshot. The original prototype's level internals are not wired in yet, so this commit provides persistence infrastructure—not automatic in-game save/load, an integrated world list screen, or infinite terrain generation. The Classic/Default/Flat generation implementations still belong to the host adapter.

## Independent interaction layer

The first interaction implementation lives in
[`src/main/java/rubydung/mod/RubyDungInteraction.java`](src/main/java/rubydung/mod/RubyDungInteraction.java).
It is independent of Vintage and does not call the prototype's original picking
or mouse-interaction code.

The class exposes two integration points:

- Call `RubyDungInteraction.tick(game)` once during the game's tick.
- Call `RubyDungInteraction.render(game)` after the normal game render, while
  the LWJGL OpenGL context is current.
- Optionally register a listener with `setListener(...)` to receive target
  interaction notifications.

Current behavior:

- Casts a ray from the player's eye position up to 5 blocks.
- Left mouse button (LWJGL button 0) breaks the targeted occupied tile.
- Right mouse button (LWJGL button 1) places a grass tile in the adjacent empty
  position when it does not overlap the player.
- Actions trigger once per press, not continuously while held.
- Draws a small centered crosshair.

This is an initial prototype, not a complete interaction/inventory system.
Placement currently uses the original grass tile ID; there is no hotbar,
inventory, item selection, or custom block registry integration yet. The
target-face value is provisional, and mouse mapping depends on the launcher.

The interaction implementation uses reflection for LWJGL and game access so the source can
be compiled without bundling the original game classes or LWJGL. At runtime it
expects the original rd-132211 class names and fields, and an active LWJGL 2
input / OpenGL environment.

## Build and testing status

The repository does not yet include a build configuration or automatic game
integration. Neither the interaction layer nor the title-screen controller
has been built or runtime-tested in this repository.
