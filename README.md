# RubyDung-Mod

RubyDung-Mod is the gameplay-modification project for the original RubyDung / rd-132211 prototype. The original game JAR is treated as an input and must not be modified.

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

The implementation uses reflection for LWJGL and game access so the source can
be compiled without bundling the original game classes or LWJGL. At runtime it
expects the original rd-132211 class names and fields, and an active LWJGL 2
input / OpenGL environment. It has not yet been built or runtime-tested in
this repository.
