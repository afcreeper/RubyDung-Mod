package rubydung.mod;

import vintage.api.VintageContext;
import vintage.api.VintageGraphics;
import vintage.api.VintageInput;
import vintage.api.VintagePlayerAccess;
import vintage.api.VintageScreen;
import vintage.api.VintageScreenManager;
import vintage.api.VintageWorldAccess;
import vintage.loader.Vintage;
import vintage.loader.VintageKeybindManager;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * VintageScreen implementation that hosts RubyDungTitleScreen, saved-world
 * management (LevelDB), options, and the in-game pause menu.
 */
public final class RubyDungScreenHost implements VintageScreen, RubyDungTitleScreen.Host {
    public enum Mode { TITLE, SAVED_WORLDS, OPTIONS, PAUSE }

    private static final int KEY_BACKSPACE = 14;
    private static final int KEY_ESCAPE = 1;
    private static final int KEY_RETURN = 28;

    private final VintageContext context;
    private final RubyDungTitleScreen titleScreen = new RubyDungTitleScreen();
    private final RubyDungMod mod;

    private Mode mode = Mode.TITLE;
    private VintageScreenManager manager;
    private VintageGraphics activeGraphics;

    private int mouseX;
    private int mouseY;
    private boolean clickedThisFrame;
    private String activeFieldId;
    private String activeFieldBuffer = "";
    private String statusMessage = "";

    private List<RubyDungBedrockWorldStore.WorldInfo> savedWorlds = Collections.emptyList();
    private int selectedSavedIndex = -1;
    private boolean renamingWorld;
    private String renameBuffer = "";

    public RubyDungScreenHost(VintageContext context, RubyDungMod mod) {
        this.context = context;
        this.mod = mod;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
        this.statusMessage = "";
        this.activeFieldId = null;
        this.renamingWorld = false;
        if (mode == Mode.SAVED_WORLDS) {
            refreshSavedWorlds();
        }
    }

    public Mode getMode() {
        return mode;
    }

    public RubyDungTitleScreen getTitleScreen() {
        return titleScreen;
    }

    @Override
    public void onOpen(VintageScreenManager manager) {
        this.manager = manager;
        this.clickedThisFrame = false;
        this.activeFieldId = null;
        if (mode == Mode.SAVED_WORLDS) {
            refreshSavedWorlds();
        }
        try {
            context.input().setMouseGrabbed(false);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onClose() {
        this.clickedThisFrame = false;
        this.activeFieldId = null;
        try {
            context.input().setMouseGrabbed(true);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void render(VintageGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        this.activeGraphics = graphics;
        this.mouseX = mouseX;
        this.mouseY = mouseY;

        int w = graphics.getWidth();
        int h = graphics.getHeight();
        if (w <= 0 || h <= 0) return;

        // Translucent dark backdrop over the prototype world
        graphics.fillRect(0, 0, w, h, mode == Mode.PAUSE ? 0xAA000000 : 0xD014181E);

        if (mode == Mode.TITLE) {
            titleScreen.render(this);
            // Extra button on WORLD_SELECT to jump to Saved Worlds
            if (titleScreen.getScreen() == RubyDungTitleScreen.Screen.WORLD_SELECT) {
                int center = w / 2;
                if (drawButton("Load Saved World...", center - 100, h / 2 + 96, 200, 22)) {
                    setMode(Mode.SAVED_WORLDS);
                }
            }
        } else if (mode == Mode.SAVED_WORLDS) {
            renderSavedWorlds(graphics, w, h);
        } else if (mode == Mode.OPTIONS) {
            renderOptions(graphics, w, h);
        } else if (mode == Mode.PAUSE) {
            renderPauseMenu(graphics, w, h);
        }

        if (statusMessage != null && !statusMessage.isEmpty()) {
            int msgW = graphics.measureTextWidth(statusMessage, 1.5f);
            graphics.drawText(statusMessage, (w - msgW) / 2.0f, h - 28.0f, 1.5f, 0xFFFFD54F);
        }

        clickedThisFrame = false;
    }

    private void renderSavedWorlds(VintageGraphics g, int w, int h) {
        int center = w / 2;
        drawTitle("Saved Worlds", center, Math.max(24, h / 10));

        int listTop = Math.max(70, h / 6);
        int visible = Math.min(6, savedWorlds.size());
        if (savedWorlds.isEmpty()) {
            drawLabel("No saved worlds found.", center - 80, listTop + 20);
        } else {
            for (int i = 0; i < visible; i++) {
                RubyDungBedrockWorldStore.WorldInfo info = savedWorlds.get(i);
                int y = listTop + i * 28;
                String prefix = (i == selectedSavedIndex ? "> " : "");
                String label = prefix + info.name + " [" + info.type.displayName + "]";
                if (drawButton(label, center - 160, y, 320, 24)) {
                    selectedSavedIndex = i;
                    renamingWorld = false;
                }
            }
        }

        int btnY = listTop + Math.max(1, visible) * 28 + 16;
        boolean hasSelection = selectedSavedIndex >= 0 && selectedSavedIndex < savedWorlds.size();
        if (hasSelection) {
            RubyDungBedrockWorldStore.WorldInfo selected = savedWorlds.get(selectedSavedIndex);
            if (renamingWorld) {
                renameBuffer = editText("New Name", renameBuffer, center - 100, btnY, 200);
                if (drawButton("Confirm Rename", center - 100, btnY + 30, 96, 22)) {
                    try {
                        mod.getWorldStore().rename(selected.id, renameBuffer);
                        renamingWorld = false;
                        refreshSavedWorlds();
                        statusMessage = "World renamed.";
                    } catch (Exception ex) {
                        statusMessage = "Rename failed: " + ex.getMessage();
                    }
                }
                if (drawButton("Cancel", center + 4, btnY + 30, 96, 22)) {
                    renamingWorld = false;
                }
            } else {
                if (drawButton("Play Selected", center - 154, btnY, 100, 24)) {
                    loadSavedWorld(selected);
                }
                if (drawButton("Rename", center - 48, btnY, 96, 24)) {
                    renamingWorld = true;
                    renameBuffer = selected.name;
                    activeFieldId = "New Name";
                    activeFieldBuffer = selected.name;
                }
                if (drawButton("Delete", center + 54, btnY, 100, 24)) {
                    try {
                        mod.getWorldStore().delete(selected.id);
                        selectedSavedIndex = -1;
                        refreshSavedWorlds();
                        statusMessage = "World deleted.";
                    } catch (Exception ex) {
                        statusMessage = "Delete failed: " + ex.getMessage();
                    }
                }
            }
        }

        if (drawButton("Back", center - 100, h - 62, 200, 24)) {
            setMode(Mode.TITLE);
            titleScreen.showWorldSelection();
        }
    }

    private void renderOptions(VintageGraphics g, int w, int h) {
        int center = w / 2;
        drawTitle("Options & Keybinds", center, Math.max(24, h / 8));
        List<VintageKeybindManager.BindingInfo> binds = Vintage.getKeybinds();
        int y = Math.max(80, h / 4);
        if (binds.isEmpty()) {
            drawLabel("No mod keybinds registered.", center - 90, y);
        } else {
            VintageInput input = context.input();
            int count = Math.min(8, binds.size());
            for (int i = 0; i < count; i++) {
                VintageKeybindManager.BindingInfo b = binds.get(i);
                String keyName = input.getKeyName(b.getKeyCode());
                drawLabel(b.getDescription() + ": [" + keyName + "]", center - 130, y + i * 22);
            }
        }
        if (drawButton("Back", center - 100, h - 64, 200, 24)) {
            if (mod.hasLoadedWorldSession()) {
                setMode(Mode.PAUSE);
            } else {
                setMode(Mode.TITLE);
                titleScreen.showMainMenu();
            }
        }
    }

    private void renderPauseMenu(VintageGraphics g, int w, int h) {
        int center = w / 2;
        drawTitle("Game Paused", center, Math.max(24, h / 5));
        int y = h / 2 - 48;
        if (drawButton("Resume Game", center - 100, y, 200, 24)) {
            closeToGame();
        }
        if (drawButton("Save World", center - 100, y + 30, 200, 24)) {
            if (mod.saveActiveWorld()) {
                statusMessage = "World saved to LevelDB.";
            } else {
                statusMessage = "No active world to save.";
            }
        }
        if (drawButton("Options", center - 100, y + 60, 200, 24)) {
            setMode(Mode.OPTIONS);
        }
        if (drawButton("Main Menu", center - 100, y + 90, 200, 24)) {
            setMode(Mode.TITLE);
            titleScreen.showMainMenu();
        }
    }

    @Override
    public boolean onMouse(int button, boolean down, int mouseX, int mouseY) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        if (button == 0 && down) {
            this.clickedThisFrame = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean onKey(int keyCode, char typedChar, boolean down, int modifiers) {
        if (!down) return false;
        if (keyCode == KEY_ESCAPE) {
            if (activeFieldId != null) {
                activeFieldId = null;
                return true;
            }
            if (mode == Mode.PAUSE) {
                closeToGame();
                return true;
            }
            if (mode == Mode.SAVED_WORLDS || mode == Mode.OPTIONS) {
                setMode(mod.hasLoadedWorldSession() ? Mode.PAUSE : Mode.TITLE);
                titleScreen.showMainMenu();
                return true;
            }
        }
        if (activeFieldId != null) {
            if (keyCode == KEY_RETURN) {
                activeFieldId = null;
                return true;
            }
            if (keyCode == KEY_BACKSPACE) {
                if (!activeFieldBuffer.isEmpty()) {
                    activeFieldBuffer = activeFieldBuffer.substring(0, activeFieldBuffer.length() - 1);
                }
                return true;
            }
            if (typedChar >= 32 && typedChar < 127 && activeFieldBuffer.length() < 48) {
                activeFieldBuffer += typedChar;
                return true;
            }
        }
        return false;
    }

    private void closeToGame() {
        if (manager != null) {
            manager.closeScreen();
        } else {
            context.screens().closeScreen();
        }
    }

    private void refreshSavedWorlds() {
        try {
            savedWorlds = mod.getWorldStore().list();
            if (selectedSavedIndex >= savedWorlds.size()) {
                selectedSavedIndex = savedWorlds.isEmpty() ? -1 : 0;
            }
        } catch (IOException ex) {
            savedWorlds = Collections.emptyList();
            statusMessage = "Could not list worlds: " + ex.getMessage();
        }
    }

    private void loadSavedWorld(RubyDungBedrockWorldStore.WorldInfo info) {
        if (!context.hasWorld()) {
            statusMessage = "Prototype world is not active yet.";
            return;
        }
        try {
            RubyDungWorldStore.WorldData data = mod.getWorldStore().load(info.id);
            VintageWorldAccess world = context.world();
            VintagePlayerAccess player = context.hasPlayer() ? context.player() : null;
            RubyDungWorldGenerator.applyWorldData(world, player, data);
            mod.onWorldLoadedFromStore(info.id, world);
            statusMessage = "";
            closeToGame();
        } catch (Exception ex) {
            statusMessage = "Failed to load world: " + ex.getMessage();
        }
    }

    // --- RubyDungTitleScreen.Host implementation ---

    @Override
    public int getScreenWidth() {
        return activeGraphics != null ? activeGraphics.getWidth() : 0;
    }

    @Override
    public int getScreenHeight() {
        return activeGraphics != null ? activeGraphics.getHeight() : 0;
    }

    @Override
    public void beginScreen() {}

    @Override
    public void drawTitle(String title, int centerX, int y) {
        if (activeGraphics == null || title == null) return;
        float scale = 3.0f;
        int tw = activeGraphics.measureTextWidth(title, scale);
        activeGraphics.drawText(title, centerX - tw / 2.0f + 2, y + 2, scale, 0xFF1A1A1A);
        activeGraphics.drawText(title, centerX - tw / 2.0f, y, scale, 0xFFFFFFFF);
    }

    @Override
    public boolean drawButton(String label, int x, int y, int width, int height) {
        if (activeGraphics == null) return false;
        boolean hovered = mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        int bg = hovered ? 0xFF4A6482 : 0xFF2E3846;
        int border = hovered ? 0xFFFFFFFF : 0xFF8899AA;
        activeGraphics.fillRect(x, y, width, height, bg);
        activeGraphics.drawRectOutline(x, y, width, height, 1.5f, border);

        float scale = 1.5f;
        String text = label != null ? label : "";
        int tw = activeGraphics.measureTextWidth(text, scale);
        float tx = x + (width - tw) / 2.0f;
        float ty = y + (height - 7.0f * scale) / 2.0f;
        activeGraphics.drawText(text, tx, ty, scale, hovered ? 0xFFFFFFA0 : 0xFFFFFFFF);

        if (hovered && clickedThisFrame) {
            clickedThisFrame = false;
            return true;
        }
        return false;
    }

    @Override
    public void drawLabel(String text, int x, int y) {
        if (activeGraphics == null || text == null) return;
        activeGraphics.drawText(text, x, y, 1.5f, 0xFFD0D8E0);
    }

    @Override
    public String editText(String label, String value, int x, int y, int width) {
        String current = value == null ? "" : value;
        boolean editing = label.equals(activeFieldId);
        String shown = editing ? activeFieldBuffer + "_" : current;
        if (drawButton(label + ": " + shown, x, y, width, 22)) {
            activeFieldId = label;
            activeFieldBuffer = current;
        }
        return editing ? activeFieldBuffer : current;
    }

    @Override
    public long editLong(String label, long value, int x, int y, int width) {
        String res = editText(label, Long.toString(value), x, y, width);
        try {
            return Long.parseLong(res.trim());
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    @Override
    public int editInt(String label, int value, int min, int max, int x, int y, int width) {
        String res = editText(label, Integer.toString(value), x, y, width);
        try {
            int parsed = Integer.parseInt(res.trim());
            return Math.max(min, Math.min(max, parsed));
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    @Override
    public void endScreen() {}

    @Override
    public void startWorld(RubyDungTitleScreen.WorldSettings settings) {
        if (!context.hasWorld()) {
            statusMessage = "Prototype world is not active yet.";
            return;
        }
        try {
            long seed = RubyDungWorldGenerator.resolveSeed(settings);
            RubyDungTitleScreen.WorldSettings resolved = settings.copy();
            resolved.seed = seed;
            VintageWorldAccess world = context.world();
            VintagePlayerAccess player = context.hasPlayer() ? context.player() : null;
            RubyDungWorldGenerator.generate(world, player, resolved, seed);
            RubyDungWorldStore.WorldData data = RubyDungWorldGenerator.captureWorldData(world, player);
            mod.getInventory().giveStarterItems();
            mod.syncHeldSelection();
            byte[] invBytes = mod.getInventory().encode();
            String worldId = mod.getWorldStore().create(resolved, data, invBytes);
            mod.onWorldCreatedInStore(worldId, world);
            statusMessage = "";
            closeToGame();
        } catch (Exception ex) {
            statusMessage = "Could not create world: " + ex.getMessage();
        }
    }

    @Override
    public void openOptions() {
        setMode(Mode.OPTIONS);
    }

    @Override
    public void quit() {
        closeToGame();
        try {
            Class<?> display = Class.forName("org.lwjgl.opengl.Display");
            display.getMethod("destroy").invoke(null);
        } catch (Throwable ignored) {
        }
        System.exit(0);
    }
}
