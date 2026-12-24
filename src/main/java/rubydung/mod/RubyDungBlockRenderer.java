package rubydung.mod;

import vintage.api.VintagePlayerAccess;
import vintage.api.VintageWorldAccess;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/**
 * Lightweight 3D renderer for custom RubyDung-Mod blocks (such as Ruby Block, ID 7)
 * invoked during Vintage's {@code world.render.3d} hook without modifying the
 * original prototype JAR.
 *
 * Uses a packed-coordinate cache so per-frame rendering scales with the number
 * of custom blocks rather than total world volume.
 */
public final class RubyDungBlockRenderer {
    public static final int ID_ROCK = 1;
    public static final int ID_STONE = 9;
    public static final int ID_GRASS = 2;
    public static final int ID_DIRT = 3;
    public static final int ID_COBBLESTONE = 4;
    public static final int ID_PLANKS = 5;
    public static final int ID_SAPLING = 6;
    public static final int ID_RUBY_BLOCK = 7;
    public static final int ID_BEDROCK = 8;

    private static final int GL_CURRENT_BIT = 0x00000001;
    private static final int GL_ENABLE_BIT = 0x00002000;
    private static final int GL_LINES = 0x0001;
    private static final int GL_QUADS = 0x0007;
    private static final int GL_TEXTURE_2D = 0x0DE1;
    private static final double RENDER_DISTANCE_SQ = 48.0 * 48.0;

    private final Set<Long> customCoords = new HashSet<Long>();

    public static boolean isCustomRendered(int blockId) {
        return blockId == ID_RUBY_BLOCK
                || blockId == ID_COBBLESTONE
                || blockId == ID_PLANKS
                || blockId == ID_SAPLING
                || blockId == ID_BEDROCK;
    }

    /** Returns an ARGB preview swatch color for hotbar/inventory icons. */
    public static int iconColor(int itemId) {
        switch (itemId) {
            case ID_ROCK: return 0xFF777B82;
            case ID_STONE: return 0xFF888C92;
            case ID_GRASS: return 0xFF56A844;
            case ID_DIRT: return 0xFF8C6239;
            case ID_COBBLESTONE: return 0xFF6B6F75;
            case ID_PLANKS: return 0xFFB08452;
            case ID_SAPLING: return 0xFF3E9E47;
            case ID_RUBY_BLOCK: return 0xFFD11F4C;
            case ID_BEDROCK: return 0xFF393B40;
            case 101: return 0xFF7EC8E3; // Pickaxe
            case 102: return 0xFFD9C096; // Shovel
            default: return 0xFFAAAAAA;
        }
    }

    public synchronized void clear() {
        customCoords.clear();
    }

    public synchronized int trackedCount() {
        return customCoords.size();
    }

    public synchronized void onBlockChanged(int x, int y, int z, int newId) {
        long key = pack(x, y, z);
        if (isCustomRendered(newId)) customCoords.add(key);
        else customCoords.remove(key);
    }

    public synchronized void rebuildIndex(VintageWorldAccess world) {
        customCoords.clear();
        if (world == null) return;
        int w = world.getWidth();
        int h = world.getHeight();
        int d = world.getDepth();
        byte[] raw = world.getBlocksCopy();
        if (raw == null || w <= 0 || h <= 0 || d <= 0) return;
        for (int y = 0; y < d; y++) {
            for (int z = 0; z < h; z++) {
                for (int x = 0; x < w; x++) {
                    int id = raw[(y * h + z) * w + x] & 0xFF;
                    if (isCustomRendered(id)) {
                        customCoords.add(Long.valueOf(pack(x, y, z)));
                    }
                }
            }
        }
    }

    public void renderCustomBlocks(VintageWorldAccess world, VintagePlayerAccess player) {
        renderCustomBlocks(world, player, 1.0f);
    }

    public void renderCustomBlocks(VintageWorldAccess world, VintagePlayerAccess player, float daylightFactor) {
        if (world == null || player == null) return;
        float ambient = Math.max(0.12f, Math.min(1.0f, daylightFactor));
        Long[] snapshot;
        synchronized (this) {
            if (customCoords.isEmpty()) return;
            snapshot = customCoords.toArray(new Long[customCoords.size()]);
        }

        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        Class<?> gl = null;
        boolean pushed = false;
        try {
            gl = Class.forName("org.lwjgl.opengl.GL11");
            call(gl, "glPushAttrib", new Class<?>[] { int.class },
                    Integer.valueOf(GL_ENABLE_BIT | GL_CURRENT_BIT));
            pushed = true;
            call(gl, "glDisable", new Class<?>[] { int.class }, Integer.valueOf(GL_TEXTURE_2D));

            for (int i = 0; i < snapshot.length; i++) {
                long key = snapshot[i].longValue();
                int x = unpackX(key);
                int y = unpackY(key);
                int z = unpackZ(key);

                double dx = (x + 0.5) - px;
                double dy = (y + 0.5) - py;
                double dz = (z + 0.5) - pz;
                if (dx * dx + dy * dy + dz * dz > RENDER_DISTANCE_SQ) continue;

                int id = world.getBlockId(x, y, z);
                if (!isCustomRendered(id)) {
                    synchronized (this) { customCoords.remove(snapshot[i]); }
                    continue;
                }
                float light = world.getBrightness(x, y, z) * ambient;
                if (id == ID_SAPLING) {
                    drawSapling(gl, x, y, z, light);
                } else {
                    drawBlockCube(gl, id, x, y, z, light);
                }
            }
        } catch (ClassNotFoundException ignored) {
            // Headless test environment without LWJGL.
        } catch (Throwable ex) {
            System.err.println("[RubyDung-Mod] Custom block render failed: " + ex);
        } finally {
            if (pushed && gl != null) {
                try {
                    call(gl, "glPopAttrib", new Class<?>[0]);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void drawBlockCube(Class<?> gl, int id, int x, int y, int z, float light) throws Exception {
        int argb = iconColor(id);
        float baseR = (((argb >>> 16) & 0xFF) / 255.0f) * light;
        float baseG = (((argb >>> 8) & 0xFF) / 255.0f) * light;
        float baseB = ((argb & 0xFF) / 255.0f) * light;

        float x0 = x, x1 = x + 1f;
        float y0 = y, y1 = y + 1f;
        float z0 = z, z1 = z + 1f;

        call(gl, "glBegin", new Class<?>[] { int.class }, Integer.valueOf(GL_QUADS));
        // Top (+Y) brightest
        float topShade = id == ID_RUBY_BLOCK ? 1.15f : 1.05f;
        setColor(gl, baseR * topShade, baseG * topShade, baseB * topShade);
        v3(gl, x0, y1, z1); v3(gl, x1, y1, z1); v3(gl, x1, y1, z0); v3(gl, x0, y1, z0);
        // Bottom (-Y) darkest
        setColor(gl, baseR * 0.55f, baseG * 0.55f, baseB * 0.55f);
        v3(gl, x0, y0, z0); v3(gl, x1, y0, z0); v3(gl, x1, y0, z1); v3(gl, x0, y0, z1);
        // North/South (-Z/+Z)
        setColor(gl, baseR * 0.85f, baseG * 0.85f, baseB * 0.85f);
        v3(gl, x0, y0, z0); v3(gl, x0, y1, z0); v3(gl, x1, y1, z0); v3(gl, x1, y0, z0);
        v3(gl, x1, y0, z1); v3(gl, x1, y1, z1); v3(gl, x0, y1, z1); v3(gl, x0, y0, z1);
        // East/West (+X/-X)
        setColor(gl, baseR * 0.72f, baseG * 0.72f, baseB * 0.72f);
        v3(gl, x0, y0, z1); v3(gl, x0, y1, z1); v3(gl, x0, y1, z0); v3(gl, x0, y0, z0);
        v3(gl, x1, y0, z0); v3(gl, x1, y1, z0); v3(gl, x1, y1, z1); v3(gl, x1, y0, z1);
        call(gl, "glEnd", new Class<?>[0]);

        // Crisp bevel outline so faceted Ruby Block / Planks / Cobblestone pop visually
        float e = 0.002f;
        float outline = id == ID_RUBY_BLOCK ? 0.35f : 0.45f;
        setColor(gl, baseR * outline, baseG * outline, baseB * outline);
        call(gl, "glLineWidth", new Class<?>[] { float.class }, Float.valueOf(id == ID_RUBY_BLOCK ? 1.5f : 1.0f));
        call(gl, "glBegin", new Class<?>[] { int.class }, Integer.valueOf(GL_LINES));
        edge(gl, x0 - e, y1 + e, z0 - e, x1 + e, y1 + e, z0 - e);
        edge(gl, x1 + e, y1 + e, z0 - e, x1 + e, y1 + e, z1 + e);
        edge(gl, x1 + e, y1 + e, z1 + e, x0 - e, y1 + e, z1 + e);
        edge(gl, x0 - e, y1 + e, z1 + e, x0 - e, y1 + e, z0 - e);
        edge(gl, x0 - e, y0 - e, z0 - e, x1 + e, y0 - e, z0 - e);
        edge(gl, x1 + e, y0 - e, z0 - e, x1 + e, y0 - e, z1 + e);
        edge(gl, x1 + e, y0 - e, z1 + e, x0 - e, y0 - e, z1 + e);
        edge(gl, x0 - e, y0 - e, z1 + e, x0 - e, y0 - e, z0 - e);
        edge(gl, x0 - e, y0 - e, z0 - e, x0 - e, y1 + e, z0 - e);
        edge(gl, x1 + e, y0 - e, z0 - e, x1 + e, y1 + e, z0 - e);
        edge(gl, x1 + e, y0 - e, z1 + e, x1 + e, y1 + e, z1 + e);
        edge(gl, x0 - e, y0 - e, z1 + e, x0 - e, y1 + e, z1 + e);
        call(gl, "glEnd", new Class<?>[0]);
    }

    private static void drawSapling(Class<?> gl, int x, int y, int z, float light) throws Exception {
        float cx = x + 0.5f;
        float cz = z + 0.5f;
        call(gl, "glBegin", new Class<?>[] { int.class }, Integer.valueOf(GL_QUADS));
        // Trunk
        setColor(gl, 0.45f * light, 0.28f * light, 0.14f * light);
        v3(gl, cx - 0.08f, y, cz); v3(gl, cx - 0.08f, y + 0.45f, cz);
        v3(gl, cx + 0.08f, y + 0.45f, cz); v3(gl, cx + 0.08f, y, cz);
        // Foliage cross
        setColor(gl, 0.22f * light, 0.65f * light, 0.25f * light);
        v3(gl, cx - 0.32f, y + 0.35f, cz - 0.32f); v3(gl, cx - 0.32f, y + 0.85f, cz - 0.32f);
        v3(gl, cx + 0.32f, y + 0.85f, cz + 0.32f); v3(gl, cx + 0.32f, y + 0.35f, cz + 0.32f);
        v3(gl, cx + 0.32f, y + 0.35f, cz - 0.32f); v3(gl, cx + 0.32f, y + 0.85f, cz - 0.32f);
        v3(gl, cx - 0.32f, y + 0.85f, cz + 0.32f); v3(gl, cx - 0.32f, y + 0.35f, cz + 0.32f);
        call(gl, "glEnd", new Class<?>[0]);
    }

    private static void setColor(Class<?> gl, float r, float g, float b) throws Exception {
        call(gl, "glColor3f", new Class<?>[] { float.class, float.class, float.class },
                Float.valueOf(Math.min(1f, Math.max(0f, r))),
                Float.valueOf(Math.min(1f, Math.max(0f, g))),
                Float.valueOf(Math.min(1f, Math.max(0f, b))));
    }

    private static void v3(Class<?> gl, float x, float y, float z) throws Exception {
        call(gl, "glVertex3f", new Class<?>[] { float.class, float.class, float.class },
                Float.valueOf(x), Float.valueOf(y), Float.valueOf(z));
    }

    private static void edge(Class<?> gl, float x0, float y0, float z0, float x1, float y1, float z1) throws Exception {
        v3(gl, x0, y0, z0);
        v3(gl, x1, y1, z1);
    }

    private static Object call(Class<?> cls, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = cls.getMethod(name, types);
        return m.invoke(null, args);
    }

    private static long pack(int x, int y, int z) {
        return (((long) (x & 0x3FFFFF)) << 42)
                | (((long) (y & 0xFFFFF)) << 22)
                | ((long) (z & 0x3FFFFF));
    }

    private static int unpackX(long key) {
        return (int) (key >>> 42);
    }

    private static int unpackY(long key) {
        return (int) ((key >> 22) & 0xFFFFF);
    }

    private static int unpackZ(long key) {
        return (int) (key & 0x3FFFFF);
    }
}
