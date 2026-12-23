package rubydung.mod;

/**
 * RubyDung-Mod title-screen controller.
 *
 * This class owns menu state and world-creation choices. A host integration
 * supplies drawing, input, game startup, options, and shutdown callbacks.
 * Keeping those callbacks outside this class avoids changing the original JAR.
 */
public final class RubyDungTitleScreen {
    public enum Screen { MAIN, WORLD_SELECT, WORLD_CUSTOMIZE, OPTIONS }

    public enum WorldType {
        CLASSIC("Classic", "Original RubyDung world"),
        DEFAULT("Default", "Infinite generated world"),
        FLAT("Flat", "Infinite flat world");

        public final String displayName;
        public final String description;

        WorldType(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }
    }

    /** Settings passed to the host when the player starts a world. */
    public static final class WorldSettings {
        public WorldType type = WorldType.CLASSIC;
        public String name = "New World";
        public long seed = 0L;
        public boolean randomSeed = true;
        public int flatLayers = 4;

        public WorldSettings copy() {
            WorldSettings copy = new WorldSettings();
            copy.type = type;
            copy.name = name;
            copy.seed = seed;
            copy.randomSeed = randomSeed;
            copy.flatLayers = flatLayers;
            return copy;
        }
    }

    /**
     * Adapter implemented by the game integration.
     *
     * drawButton should return true only when the button was activated this
     * frame. The host is responsible for drawing readable text and handling
     * mouse/keyboard input in its own rendering environment.
     */
    public interface Host {
        int getScreenWidth();
        int getScreenHeight();
        void beginScreen();
        void drawTitle(String title, int centerX, int y);
        boolean drawButton(String label, int x, int y, int width, int height);
        void drawLabel(String text, int x, int y);
        String editText(String label, String value, int x, int y, int width);
        long editLong(String label, long value, int x, int y, int width);
        int editInt(String label, int value, int min, int max, int x, int y, int width);
        void endScreen();
        void startWorld(WorldSettings settings);
        void openOptions();
        void quit();
    }

    private Screen screen = Screen.MAIN;
    private final WorldSettings settings = new WorldSettings();
    private int selectedType;

    public Screen getScreen() { return screen; }

    public WorldSettings getWorldSettings() { return settings.copy(); }

    /** Select a world preset without starting it. */
    public void selectWorldType(WorldType type) {
        if (type == null) throw new IllegalArgumentException("World type cannot be null");
        settings.type = type;
        selectedType = type.ordinal();
    }

    /** Return to the main menu. */
    public void showMainMenu() { screen = Screen.MAIN; }

    /** Open the world-type selection screen. */
    public void showWorldSelection() { screen = Screen.WORLD_SELECT; }

    /** Open the customization screen for the selected world type. */
    public void showWorldCustomization() { screen = Screen.WORLD_CUSTOMIZE; }

    /** Render one frame and process button activations through the host. */
    public void render(Host host) {
        if (host == null) throw new IllegalArgumentException("Host cannot be null");
        int width = host.getScreenWidth();
        int height = host.getScreenHeight();
        if (width <= 0 || height <= 0) return;

        host.beginScreen();
        int center = width / 2;
        host.drawTitle("RubyDung", center, Math.max(24, height / 5));

        if (screen == Screen.MAIN) {
            int y = height / 2 - 30;
            if (host.drawButton("Play", center - 100, y, 200, 24)) {
                screen = Screen.WORLD_SELECT;
            }
            if (host.drawButton("Options", center - 100, y + 30, 200, 24)) {
                screen = Screen.OPTIONS;
                host.openOptions();
            }
            if (host.drawButton("Quit", center - 100, y + 60, 200, 24)) {
                host.quit();
            }
        } else if (screen == Screen.WORLD_SELECT) {
            host.drawLabel("Choose world type", center - 100, height / 2 - 72);
            WorldType[] types = WorldType.values();
            for (int i = 0; i < types.length; i++) {
                int y = height / 2 - 42 + i * 30;
                String label = (i == selectedType ? "> " : "") + types[i].displayName
                        + " - " + types[i].description;
                if (host.drawButton(label, center - 150, y, 300, 24)) {
                    selectedType = i;
                    settings.type = types[i];
                    screen = Screen.WORLD_CUSTOMIZE;
                }
            }
            if (host.drawButton("Back", center - 100, height / 2 + 66, 200, 24)) {
                screen = Screen.MAIN;
            }
        } else if (screen == Screen.WORLD_CUSTOMIZE) {
            int y = height / 2 - 60;
            settings.name = host.editText("World name", settings.name, center - 100, y, 200);
            host.drawLabel("Type: " + settings.type.displayName, center - 100, y + 28);
            settings.randomSeed = host.drawButton(
                    "Random seed: " + (settings.randomSeed ? "ON" : "OFF"),
                    center - 100, y + 48, 200, 24) ? !settings.randomSeed : settings.randomSeed;
            if (!settings.randomSeed) {
                settings.seed = host.editLong("Seed", settings.seed, center - 100, y + 78, 200);
            }
            if (settings.type == WorldType.FLAT) {
                settings.flatLayers = host.editInt("Flat layers", settings.flatLayers,
                        1, 64, center - 100, y + 108, 200);
            }
            if (host.drawButton("Create world", center - 100, y + 142, 200, 24)) {
                host.startWorld(settings.copy());
            }
            if (host.drawButton("Back", center - 100, y + 172, 200, 24)) {
                screen = Screen.WORLD_SELECT;
            }
        } else if (screen == Screen.OPTIONS) {
            host.drawLabel("Options are provided by the game integration.", center - 145,
                    height / 2);
            if (host.drawButton("Back", center - 100, height / 2 + 36, 200, 24)) {
                screen = Screen.MAIN;
            }
        }
        host.endScreen();
    }
}
