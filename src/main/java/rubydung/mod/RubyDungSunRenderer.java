package rubydung.mod;

import vintage.api.VintagePlayerAccess;

import java.lang.reflect.Method;

/**
 * Mod-owned 24,000-tick day/night cycle and simple billboard Sun/Moon renderer.
 * One game tick is 1/20 second, so a full cycle lasts 20 real-time minutes.
 */
public final class RubyDungSunRenderer {
    public static final int TICKS_PER_DAY = 24000;
    private static final int GL_ENABLE_BIT = 0x00002000;
    private static final int GL_CURRENT_BIT = 0x00000001;
    private static final int GL_TEXTURE_2D = 0x0DE1;
    private static final int GL_TRIANGLE_FAN = 0x0006;
    private static final int GL_POINTS = 0x0000;

    private long worldTime;

    public void tick() {
        worldTime = (worldTime + 1L) % TICKS_PER_DAY;
    }

    public long getWorldTime() {
        return worldTime;
    }

    public void setWorldTime(long ticks) {
        worldTime = ((ticks % TICKS_PER_DAY) + TICKS_PER_DAY) % TICKS_PER_DAY;
    }

    /** Smooth daylight multiplier: 1 at noon and a dim ambient 0.12 at night. */
    public float getDaylightFactor() {
        double angle = getSolarAngle();
        double elevation = Math.sin(angle);
        return (float) (0.12 + 0.88 * Math.max(0.0, elevation));
    }

    public boolean isNight() {
        return Math.sin(getSolarAngle()) <= 0.0;
    }

    private double getSolarAngle() {
        return (worldTime / (double) TICKS_PER_DAY) * Math.PI * 2.0;
    }

    public void render(VintagePlayerAccess player) {
        if (player == null) return;
        Class<?> gl = null;
        boolean attribPushed = false;
        try {
            gl = Class.forName("org.lwjgl.opengl.GL11");
            call(gl, "glPushAttrib", new Class<?>[] { int.class },
                    Integer.valueOf(GL_ENABLE_BIT | GL_CURRENT_BIT));
            attribPushed = true;
            call(gl, "glDisable", new Class<?>[] { int.class }, Integer.valueOf(GL_TEXTURE_2D));

            double angle = getSolarAngle();
            double dx = Math.cos(angle);
            double dy = Math.sin(angle);
            drawCelestialBody(gl, player, dx, dy, 0.0, 2.8f, 1.0f, 0.88f, 0.22f);
            drawCelestialBody(gl, player, -dx, -dy, 0.0, 2.1f, 0.78f, 0.86f, 1.0f);

            if (isNight()) drawStars(gl, player);
        } catch (ClassNotFoundException ignored) {
            // Headless test environment without LWJGL.
        } catch (Throwable ex) {
            System.err.println("[RubyDung-Mod] Sun rendering failed: " + ex);
        } finally {
            if (attribPushed && gl != null) {
                try { call(gl, "glPopAttrib", new Class<?>[0]); }
                catch (Throwable ignored) { }
            }
        }
    }

    private static void drawCelestialBody(Class<?> gl, VintagePlayerAccess player,
                                          double dx, double dy, double dz, float radius,
                                          float red, float green, float blue) throws Exception {
        call(gl, "glPushMatrix", new Class<?>[0]);
        try {
            double distance = 96.0;
            call(gl, "glTranslated", new Class<?>[] { double.class, double.class, double.class },
                    Double.valueOf(player.getX() + dx * distance),
                    Double.valueOf(player.getY() + dy * distance),
                    Double.valueOf(player.getZ() + dz * distance));
            // Keep the disc facing the camera while it follows its orbital path.
            call(gl, "glRotatef", new Class<?>[] { float.class, float.class, float.class, float.class },
                    Float.valueOf(-player.getYaw()), Float.valueOf(0f), Float.valueOf(1f), Float.valueOf(0f));
            call(gl, "glRotatef", new Class<?>[] { float.class, float.class, float.class, float.class },
                    Float.valueOf(player.getPitch()), Float.valueOf(1f), Float.valueOf(0f), Float.valueOf(0f));
            call(gl, "glColor3f", new Class<?>[] { float.class, float.class, float.class },
                    Float.valueOf(red), Float.valueOf(green), Float.valueOf(blue));
            call(gl, "glBegin", new Class<?>[] { int.class }, Integer.valueOf(GL_TRIANGLE_FAN));
            call(gl, "glVertex3f", new Class<?>[] { float.class, float.class, float.class },
                    Float.valueOf(0f), Float.valueOf(0f), Float.valueOf(0f));
            for (int i = 0; i <= 32; i++) {
                double a = i * Math.PI * 2.0 / 32.0;
                call(gl, "glVertex3f", new Class<?>[] { float.class, float.class, float.class },
                        Float.valueOf((float) Math.cos(a) * radius),
                        Float.valueOf((float) Math.sin(a) * radius), Float.valueOf(0f));
            }
            call(gl, "glEnd", new Class<?>[0]);
        } finally {
            call(gl, "glPopMatrix", new Class<?>[0]);
        }
    }

    private static void drawStars(Class<?> gl, VintagePlayerAccess player) throws Exception {
        call(gl, "glPushMatrix", new Class<?>[0]);
        try {
            call(gl, "glTranslated", new Class<?>[] { double.class, double.class, double.class },
                    Double.valueOf(player.getX()), Double.valueOf(player.getY()), Double.valueOf(player.getZ()));
            call(gl, "glRotatef", new Class<?>[] { float.class, float.class, float.class, float.class },
                    Float.valueOf(-player.getYaw()), Float.valueOf(0f), Float.valueOf(1f), Float.valueOf(0f));
            call(gl, "glRotatef", new Class<?>[] { float.class, float.class, float.class, float.class },
                    Float.valueOf(player.getPitch()), Float.valueOf(1f), Float.valueOf(0f), Float.valueOf(0f));
            call(gl, "glPointSize", new Class<?>[] { float.class }, Float.valueOf(2f));
            call(gl, "glColor3f", new Class<?>[] { float.class, float.class, float.class },
                    Float.valueOf(0.82f), Float.valueOf(0.88f), Float.valueOf(1f));
            call(gl, "glBegin", new Class<?>[] { int.class }, Integer.valueOf(GL_POINTS));
            for (int i = 0; i < 72; i++) {
                // Deterministic pseudo-random points distributed over the upper sky.
                double x = (((i * 73) % 101) - 50) * 1.35;
                double y = 14.0 + ((i * 37) % 43) * 0.72;
                double z = -82.0 - ((i * 29) % 31);
                call(gl, "glVertex3f", new Class<?>[] { float.class, float.class, float.class },
                        Float.valueOf((float) x), Float.valueOf((float) y), Float.valueOf((float) z));
            }
            call(gl, "glEnd", new Class<?>[0]);
        } finally {
            call(gl, "glPopMatrix", new Class<?>[0]);
        }
    }

    private static Object call(Class<?> cls, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = cls.getMethod(name, types);
        return method.invoke(null, args);
    }
}
