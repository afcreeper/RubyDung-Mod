package rubydung.mod;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * RubyDung standalone interaction layer.
 *
 * Uses the prototype's world storage and player pose, but owns targeting,
 * mouse actions, and the HUD crosshair. No original game bytecode is changed.
 */
public final class RubyDungInteraction {
    private static final double REACH = 5.0;
    private static boolean wasBreakDown;
    private static boolean wasPlaceDown;
    private static Target currentTarget;
    private static int selectedTileId = 1;

    private static InteractionListener listener;

    private RubyDungInteraction() {}

    /** Receives interaction notifications; the listener does not own world mutation. */
    public interface InteractionListener {
        void onBlockInteract(Object world, Object player, int x, int y, int z, int face);
    }

    public static void setListener(InteractionListener value) { listener = value; }

    public static void setSelectedTileId(int tileId) {
        if (tileId > 0) selectedTileId = tileId;
    }

    public static int getSelectedTileId() {
        return selectedTileId;
    }

    public static void reset() {
        currentTarget = null;
        resetButtons();
    }

    public static void tick(vintage.api.VintageWorldAccess world,
                            vintage.api.VintagePlayerAccess player,
                            vintage.api.VintageInput input) {
        tick(world, player, input, null, null);
    }

    /**
     * Inventory-aware interaction tick:
     * - Breaking removes the block and adds its matching item to {@code inventory} (if valid).
     * - Placing uses the currently held hotbar item and consumes 1 ONLY if placement succeeds.
     */
    public static void tick(vintage.api.VintageWorldAccess world,
                            vintage.api.VintagePlayerAccess player,
                            vintage.api.VintageInput input,
                            RubyDungInventory inventory,
                            RubyDungBlockRenderer blockRenderer) {
        tick(world, player, input, inventory, blockRenderer, null);
    }

    public static void tick(vintage.api.VintageWorldAccess world,
                            vintage.api.VintagePlayerAccess player,
                            vintage.api.VintageInput input,
                            RubyDungInventory inventory,
                            RubyDungBlockRenderer blockRenderer,
                            RubyDungDroppedItemManager droppedItems) {
        if (world == null || player == null || input == null) {
            reset();
            return;
        }
        try {
            currentTarget = raycast(world, player.getHandle());
            boolean breakDown = input.isMouseButtonDown(0);
            boolean placeDown = input.isMouseButtonDown(1);

            if (currentTarget != null && breakDown && !wasBreakDown) {
                breakBlockAt(world, player, currentTarget.x, currentTarget.y, currentTarget.z,
                        currentTarget.face, inventory, blockRenderer, droppedItems);
            }
            if (currentTarget != null && placeDown && !wasPlaceDown) {
                int[] adjacent = currentTarget.adjacent;
                if (adjacent != null) {
                    placeBlockAt(world, player, adjacent[0], adjacent[1], adjacent[2],
                            currentTarget.face, inventory, blockRenderer);
                }
            }
            wasBreakDown = breakDown;
            wasPlaceDown = placeDown;
        } catch (Throwable ex) {
            reset();
            if (!(ex instanceof ClassNotFoundException)) {
                System.err.println("[RubyDung-Mod] Interaction tick failed: " + ex);
            }
        }
    }

    /** Breaks a block at (x, y, z) and adds it to inventory only if the world actually changed. */
    public static boolean breakBlockAt(vintage.api.VintageWorldAccess world,
                                       vintage.api.VintagePlayerAccess player,
                                       int x, int y, int z, int face,
                                       RubyDungInventory inventory,
                                       RubyDungBlockRenderer blockRenderer) {
        return breakBlockAt(world, player, x, y, z, face, inventory, blockRenderer, null);
    }

    public static boolean breakBlockAt(vintage.api.VintageWorldAccess world,
                                       vintage.api.VintagePlayerAccess player,
                                       int x, int y, int z, int face,
                                       RubyDungInventory inventory,
                                       RubyDungBlockRenderer blockRenderer,
                                       RubyDungDroppedItemManager droppedItems) {
        if (world == null || !inBounds(world, x, y, z)) return false;
        int targetId = world.getBlockId(x, y, z);
        if (targetId == 0) return false;
        if (targetId == RubyDungBlockRenderer.ID_BEDROCK) return false;
        Object playerHandle = player != null ? player.getHandle() : null;
        if (listener != null) {
            listener.onBlockInteract(world.getHandle(), playerHandle, x, y, z, face);
        }
        if (vintage.loader.VintageGameHooks.blockInteract(
                world.getHandle(), playerHandle, Integer.valueOf(targetId), x, y, z, face)) {
            return false;
        }
        if (!world.setBlockId(x, y, z, 0)) {
            return false;
        }
        if (blockRenderer != null) {
            blockRenderer.onBlockChanged(x, y, z, 0);
        }
        if (droppedItems != null && (inventory == null || inventory.isValidItemId(targetId))) {
            // Every broken block becomes a world entity; pickup happens only on contact.
            droppedItems.spawn(targetId, 1, x + 0.5, y + 0.25, z + 0.5);
        } else if (inventory != null && inventory.isValidItemId(targetId)) {
            // Compatibility path for callers using the legacy overload without an entity manager.
            inventory.add(targetId, 1);
        }
        return true;
    }

    /**
     * Places the held hotbar block (or {@link #selectedTileId} if inventory is null)
     * at (x, y, z). Consumes 1 item from inventory ONLY if placement succeeds.
     */
    public static boolean placeBlockAt(vintage.api.VintageWorldAccess world,
                                       vintage.api.VintagePlayerAccess player,
                                       int x, int y, int z, int face,
                                       RubyDungInventory inventory,
                                       RubyDungBlockRenderer blockRenderer) {
        if (world == null || !inBounds(world, x, y, z)) return false;
        if (world.getBlockId(x, y, z) != 0) return false;
        Object playerHandle = player != null ? player.getHandle() : null;
        if (playerHandle != null && insidePlayer(playerHandle, x, y, z)) return false;

        int placeId;
        if (inventory != null) {
            RubyDungInventory.ItemStack held = inventory.getHeldItem();
            if (held == null || !inventory.isPlaceableBlock(held.itemId)) {
                return false;
            }
            placeId = held.itemId;
        } else {
            placeId = selectedTileId > 0 ? selectedTileId : 1;
        }

        if (listener != null) {
            listener.onBlockInteract(world.getHandle(), playerHandle, x, y, z, face);
        }
        if (vintage.loader.VintageGameHooks.blockInteract(
                world.getHandle(), playerHandle, Integer.valueOf(placeId), x, y, z, face)) {
            return false;
        }
        if (!world.setBlockId(x, y, z, placeId)) {
            return false;
        }
        if (inventory != null) {
            inventory.consumeHeldItem(1);
        }
        if (blockRenderer != null) {
            blockRenderer.onBlockChanged(x, y, z, placeId);
        }
        return true;
    }

    private static boolean inBounds(vintage.api.VintageWorldAccess world, int x, int y, int z) {
        int w = world.getWidth();
        int h = world.getHeight();
        int d = world.getDepth();
        if (w <= 0 || h <= 0 || d <= 0) return true;
        return x >= 0 && y >= 0 && z >= 0 && x < w && y < d && z < h;
    }

    private static Target raycast(vintage.api.VintageWorldAccess world, Object player) throws Exception {
        double px = number(player, "x");
        double py = number(player, "y") + 1.62;
        double pz = number(player, "z");
        double yaw = Math.toRadians(number(player, "yRot"));
        double pitch = Math.toRadians(number(player, "xRot"));
        double dx = -Math.sin(yaw) * Math.cos(pitch);
        double dy = -Math.sin(pitch);
        double dz = Math.cos(yaw) * Math.cos(pitch);

        int lastX = floor(px), lastY = floor(py), lastZ = floor(pz);
        int steps = (int) Math.ceil(REACH * 40.0);
        for (int i = 1; i <= steps; i++) {
            double distance = REACH * i / steps;
            int x = floor(px + dx * distance);
            int y = floor(py + dy * distance);
            int z = floor(pz + dz * distance);
            if (x != lastX || y != lastY || z != lastZ) {
                if (inBounds(world, x, y, z) && world.getBlockId(x, y, z) != 0) {
                    return new Target(x, y, z, new int[] { lastX, lastY, lastZ }, 1);
                }
                lastX = x; lastY = y; lastZ = z;
            }
        }
        return null;
    }

    public static void render(vintage.api.VintageGraphics graphics) {
        if (graphics == null || graphics.getWidth() <= 0 || graphics.getHeight() <= 0) return;
        float cx = graphics.getWidth() / 2.0f;
        float cy = graphics.getHeight() / 2.0f;
        graphics.drawLine(cx - 5.0f, cy, cx - 2.0f, cy, 2.0f, 0xFFFFFFFF);
        graphics.drawLine(cx + 2.0f, cy, cx + 5.0f, cy, 2.0f, 0xFFFFFFFF);
        graphics.drawLine(cx, cy - 5.0f, cx, cy - 2.0f, 2.0f, 0xFFFFFFFF);
        graphics.drawLine(cx, cy + 2.0f, cx, cy + 5.0f, 2.0f, 0xFFFFFFFF);
    }

    public static void tick(Object game) {
        try {
            Object player = field(game, "player");
            Object level = field(game, "level");
            if (player == null || level == null) {
                currentTarget = null;
                resetButtons();
                return;
            }

            currentTarget = raycast(player, level);
            Class<?> mouse = Class.forName("org.lwjgl.input.Mouse");
            boolean breakDown = ((Boolean) mouse.getMethod("isButtonDown", int.class)
                    .invoke(null, Integer.valueOf(0))).booleanValue();
            boolean placeDown = ((Boolean) mouse.getMethod("isButtonDown", int.class)
                    .invoke(null, Integer.valueOf(1))).booleanValue();

            if (currentTarget != null && breakDown && !wasBreakDown) {
                interact(level, player, currentTarget);
                invokeSetTile(level, currentTarget.x, currentTarget.y, currentTarget.z, 0);
            }
            if (currentTarget != null && placeDown && !wasPlaceDown) {
                int[] adjacent = currentTarget.adjacent;
                if (adjacent != null && !isOccupied(level, adjacent[0], adjacent[1], adjacent[2])
                        && !insidePlayer(player, adjacent[0], adjacent[1], adjacent[2])) {
                    int placeId = selectedTileId > 0 ? selectedTileId : grassId();
                    if (placeId > 0) {
                        interact(level, player, currentTarget);
                        invokeSetTile(level, adjacent[0], adjacent[1], adjacent[2], placeId);
                    }
                }
            }
            wasBreakDown = breakDown;
            wasPlaceDown = placeDown;
        } catch (Throwable ex) {
            currentTarget = null;
            resetButtons();
            if (!(ex instanceof ClassNotFoundException)) {
                System.err.println("[RubyDung-Mod] Interaction tick unavailable: " + ex);
            }
        }
    }

    public static void render(Object game) {
        try {
            int width = ((Integer) field(game, "width")).intValue();
            int height = ((Integer) field(game, "height")).intValue();
            if (width <= 0 || height <= 0) return;
            Class<?> gl = Class.forName("org.lwjgl.opengl.GL11");
            call(gl, "glPushAttrib", new Class<?>[] { int.class }, 0x000FFFFF);
            call(gl, "glMatrixMode", new Class<?>[] { int.class }, 5889);
            call(gl, "glPushMatrix", new Class<?>[0]);
            call(gl, "glLoadIdentity", new Class<?>[0]);
            call(gl, "glOrtho", new Class<?>[] {
                    double.class, double.class, double.class, double.class, double.class, double.class
            }, 0.0, (double) width, (double) height, 0.0, -1.0, 1.0);
            call(gl, "glMatrixMode", new Class<?>[] { int.class }, 5888);
            call(gl, "glPushMatrix", new Class<?>[0]);
            call(gl, "glLoadIdentity", new Class<?>[0]);
            call(gl, "glDisable", new Class<?>[] { int.class }, 3553);
            call(gl, "glDisable", new Class<?>[] { int.class }, 2929);
            call(gl, "glLineWidth", new Class<?>[] { float.class }, 2.0f);
            call(gl, "glColor4f", new Class<?>[] {
                    float.class, float.class, float.class, float.class
            }, 1.0f, 1.0f, 1.0f, 1.0f);
            float cx = width / 2.0f;
            float cy = height / 2.0f;
            call(gl, "glBegin", new Class<?>[] { int.class }, 1);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx - 5.0f, cy);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx - 2.0f, cy);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx + 2.0f, cy);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx + 5.0f, cy);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx, cy - 5.0f);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx, cy - 2.0f);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx, cy + 2.0f);
            call(gl, "glVertex2f", new Class<?>[] { float.class, float.class }, cx, cy + 5.0f);
            call(gl, "glEnd", new Class<?>[0]);
            call(gl, "glMatrixMode", new Class<?>[] { int.class }, 5888);
            call(gl, "glPopMatrix", new Class<?>[0]);
            call(gl, "glMatrixMode", new Class<?>[] { int.class }, 5889);
            call(gl, "glPopMatrix", new Class<?>[0]);
            call(gl, "glMatrixMode", new Class<?>[] { int.class }, 5888);
            call(gl, "glPopAttrib", new Class<?>[0]);
        } catch (Throwable ex) {
            if (!(ex instanceof ClassNotFoundException)) {
                System.err.println("[RubyDung-Mod] Crosshair render unavailable: " + ex);
            }
        }
    }

    private static Target raycast(Object player, Object level) throws Exception {
        double px = number(player, "x");
        double py = number(player, "y") + 1.62;
        double pz = number(player, "z");
        double yaw = Math.toRadians(number(player, "yRot"));
        double pitch = Math.toRadians(number(player, "xRot"));
        double dx = -Math.sin(yaw) * Math.cos(pitch);
        double dy = -Math.sin(pitch);
        double dz = Math.cos(yaw) * Math.cos(pitch);

        int lastX = floor(px), lastY = floor(py), lastZ = floor(pz);
        int steps = (int) Math.ceil(REACH * 40.0);
        for (int i = 1; i <= steps; i++) {
            double distance = REACH * i / steps;
            int x = floor(px + dx * distance);
            int y = floor(py + dy * distance);
            int z = floor(pz + dz * distance);
            if (x != lastX || y != lastY || z != lastZ) {
                if (isOccupied(level, x, y, z)) {
                    return new Target(x, y, z, new int[] { lastX, lastY, lastZ }, 1);
                }
                lastX = x; lastY = y; lastZ = z;
            }
        }
        return null;
    }

    private static boolean isOccupied(Object level, int x, int y, int z) throws Exception {
        return ((Boolean) level.getClass().getMethod("isTile",
                int.class, int.class, int.class).invoke(level, x, y, z)).booleanValue();
    }

    private static void invokeSetTile(Object level, int x, int y, int z, int id) throws Exception {
        level.getClass().getMethod("setTile", int.class, int.class, int.class, int.class)
                .invoke(level, x, y, z, id);
    }

    private static int grassId() throws Exception {
        Class<?> tile = Class.forName("com.mojang.rubydung.level.Tile");
        Field grass = tile.getField("grass");
        Object value = grass.get(null);
        Field tex = tile.getDeclaredField("tex");
        tex.setAccessible(true);
        return tex.getInt(value);
    }

    private static void interact(Object level, Object player, Target target) {
        InteractionListener current = listener;
        if (current != null) current.onBlockInteract(level, player,
                target.x, target.y, target.z, target.face);
    }

    private static boolean insidePlayer(Object player, int x, int y, int z) {
        try {
            Object box = field(player, "bb");
            double minX = number(box, "x0"), minY = number(box, "y0"), minZ = number(box, "z0");
            double maxX = number(box, "x1"), maxY = number(box, "y1"), maxZ = number(box, "z1");
            return x < maxX && x + 1 > minX && y < maxY && y + 1 > minY
                    && z < maxZ && z + 1 > minZ;
        } catch (Exception ex) {
            return false;
        }
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static double number(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getType() == Float.TYPE ? field.getFloat(target) : field.getDouble(target);
    }

    private static int floor(double value) {
        int integer = (int) value;
        return value < integer ? integer - 1 : integer;
    }

    private static void call(Class<?> type, String name, Class<?>[] signature, Object... args)
            throws Exception {
        Method method = type.getMethod(name, signature);
        method.invoke(null, args);
    }

    private static void resetButtons() {
        wasBreakDown = false;
        wasPlaceDown = false;
    }

    private static final class Target {
        final int x, y, z;
        final int[] adjacent;
        final int face;
        Target(int x, int y, int z, int[] adjacent, int face) {
            this.x = x; this.y = y; this.z = z; this.adjacent = adjacent; this.face = face;
        }
    }
}
