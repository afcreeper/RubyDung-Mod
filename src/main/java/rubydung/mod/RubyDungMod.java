package rubydung.mod;

import vintage.api.VintageBlockDefinition;
import vintage.api.VintageContext;
import vintage.api.VintageEventListener;
import vintage.api.VintageGraphics;
import vintage.api.VintageItemDefinition;
import vintage.api.VintageMod;
import vintage.api.VintagePlayerAccess;
import vintage.api.VintageRegistry;
import vintage.api.VintageWorldAccess;
import vintage.loader.VintageGameHooks;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Main Vintage mod entry point for RubyDung-Mod.
 * Connects RubyDung's title screen, LevelDB world storage, world generation,
 * block/item registry, and block interaction to Vintage's APIs.
 */
public final class RubyDungMod implements VintageMod {
    private static final int KEY_ESCAPE = 1;
    private static final int KEY_1 = 2;
    private static final int KEY_Q = 16;
    private static final int KEY_E = 18;
    private static final int KEY_F5 = 63;

    private VintageContext context;
    private RubyDungBedrockWorldStore worldStore;
    private RubyDungScreenHost screenHost;
    private final List<VintageBlockDefinition> hotbarBlocks = new ArrayList<VintageBlockDefinition>();
    private int selectedSlot = 1; // Default to grass (index 1 -> ID 2)
    private String activeWorldId;

    private boolean wasMenuDown;
    private boolean wasSaveDown;
    private boolean wasNextDown;
    private boolean wasPrevDown;
    private String hudNotice = "";
    private int hudNoticeTicks;

    @Override
    public void onInitialize(VintageContext context) {
        this.context = context;
        try {
            this.worldStore = new RubyDungBedrockWorldStore(context.storage().getGameDirectory());
        } catch (IOException ex) {
            throw new IllegalStateException("Could not initialize RubyDung LevelDB world store", ex);
        }

        registerContent(context.registry());
        registerKeybinds(context);

        this.screenHost = new RubyDungScreenHost(context, this);
        context.screens().registerScreen("rubydung:main", screenHost);

        RubyDungInteraction.setSelectedTileId(getSelectedBlock().getNumericId());

        context.on("game.initialized", new VintageEventListener() {
            public void handle(Object data) {
                screenHost.setMode(RubyDungScreenHost.Mode.TITLE);
                context.screens().openScreen("rubydung:main");
            }
        });

        context.on("game.tick.end", new VintageEventListener() {
            public void handle(Object data) {
                onGameTick();
            }
        });

        context.on("hud.render", new VintageEventListener() {
            public void handle(Object data) {
                if (data instanceof VintageGameHooks.HudRenderEvent) {
                    onHudRender(((VintageGameHooks.HudRenderEvent) data).getGraphics());
                }
            }
        });

        context.on("world.save.before", new VintageEventListener() {
            public void handle(Object data) {
                saveActiveWorld();
            }
        });

        context.on("world.created", new VintageEventListener() {
            public void handle(Object data) {
                RubyDungInteraction.reset();
                resetInputState();
            }
        });

        context.on("world.unloaded", new VintageEventListener() {
            public void handle(Object data) {
                saveActiveWorld();
                RubyDungInteraction.reset();
                resetInputState();
                activeWorldId = null;
            }
        });

        context.on("screen.close", new VintageEventListener() {
            public void handle(Object data) {
                RubyDungInteraction.reset();
                resetInputState();
            }
        });

        context.log("RubyDung-Mod initialized with " + hotbarBlocks.size() + " registered blocks.");
    }

    private void resetInputState() {
        wasMenuDown = false;
        wasSaveDown = false;
        wasNextDown = false;
        wasPrevDown = false;
    }

    private void registerContent(VintageRegistry registry) {
        hotbarBlocks.clear();
        hotbarBlocks.add(registry.registerBlock(
                new VintageBlockDefinition("rubydung:stone", "Stone", 1.5f, "blocks/stone.png"), 1));
        hotbarBlocks.add(registry.registerBlock(
                new VintageBlockDefinition("rubydung:grass", "Grass", 0.6f, "blocks/grass.png"), 2));
        hotbarBlocks.add(registry.registerBlock(
                new VintageBlockDefinition("rubydung:dirt", "Dirt", 0.5f, "blocks/dirt.png"), 3));
        hotbarBlocks.add(registry.registerBlock(
                new VintageBlockDefinition("rubydung:cobblestone", "Cobblestone", 2.0f, "blocks/cobblestone.png"), 4));
        hotbarBlocks.add(registry.registerBlock(
                new VintageBlockDefinition("rubydung:planks", "Wood Planks", 2.0f, "blocks/planks.png"), 5));
        hotbarBlocks.add(registry.registerBlock(
                new VintageBlockDefinition("rubydung:sapling", "Sapling", 0.0f, "blocks/sapling.png", false, false), 6));

        registry.registerItem(new VintageItemDefinition("rubydung:pickaxe", "Pickaxe", 1));
        registry.registerItem(new VintageItemDefinition("rubydung:shovel", "Shovel", 1));
    }

    private void registerKeybinds(VintageContext context) {
        context.registerKeybind("rubydung.menu", "Pause / Main Menu", KEY_ESCAPE, 0);
        context.registerKeybind("rubydung.save", "Save World", KEY_F5, 0);
        context.registerKeybind("rubydung.slot_next", "Next Block", KEY_E, 0);
        context.registerKeybind("rubydung.slot_prev", "Previous Block", KEY_Q, 0);
    }

    private void onGameTick() {
        if (hudNoticeTicks > 0) hudNoticeTicks--;
        if (context.screens().isScreenOpen()) {
            wasMenuDown = context.isKeybindPressed("rubydung.menu");
            return;
        }

        boolean menuDown = context.isKeybindPressed("rubydung.menu") || context.input().isKeyDown(KEY_ESCAPE);
        if (menuDown && !wasMenuDown) {
            screenHost.setMode(RubyDungScreenHost.Mode.PAUSE);
            context.screens().openScreen("rubydung:main");
            wasMenuDown = true;
            return;
        }
        wasMenuDown = menuDown;

        boolean saveDown = context.isKeybindPressed("rubydung.save") || context.input().isKeyDown(KEY_F5);
        if (saveDown && !wasSaveDown) {
            if (saveActiveWorld()) {
                showNotice("World saved");
            }
        }
        wasSaveDown = saveDown;

        boolean nextDown = context.isKeybindPressed("rubydung.slot_next");
        if (nextDown && !wasNextDown) {
            selectSlot((selectedSlot + 1) % hotbarBlocks.size());
        }
        wasNextDown = nextDown;

        boolean prevDown = context.isKeybindPressed("rubydung.slot_prev");
        if (prevDown && !wasPrevDown) {
            selectSlot((selectedSlot - 1 + hotbarBlocks.size()) % hotbarBlocks.size());
        }
        wasPrevDown = prevDown;

        for (int i = 0; i < hotbarBlocks.size() && i < 9; i++) {
            if (context.input().isKeyDown(KEY_1 + i)) {
                selectSlot(i);
            }
        }

        if (context.hasWorld() && context.hasPlayer()) {
            RubyDungInteraction.tick(context.world(), context.player(), context.input());
        }
    }

    private void onHudRender(VintageGraphics graphics) {
        if (graphics == null || graphics.getWidth() <= 0 || graphics.getHeight() <= 0) return;
        if (context.screens().isScreenOpen()) return;

        RubyDungInteraction.render(graphics);

        int w = graphics.getWidth();
        int h = graphics.getHeight();

        // Compact hotbar at bottom center
        int slotW = 54;
        int slotH = 22;
        int totalW = hotbarBlocks.size() * slotW;
        int startX = (w - totalW) / 2;
        int y = h - slotH - 8;

        for (int i = 0; i < hotbarBlocks.size(); i++) {
            int sx = startX + i * slotW;
            boolean active = (i == selectedSlot);
            graphics.fillRect(sx, y, slotW - 2, slotH, active ? 0xCC3B5370 : 0xAA182028);
            graphics.drawRectOutline(sx, y, slotW - 2, slotH, active ? 2.0f : 1.0f,
                    active ? 0xFFFFFFFF : 0xFF708090);
            String shortName = hotbarBlocks.get(i).getName();
            if (shortName.length() > 7) shortName = shortName.substring(0, 7);
            graphics.drawText((i + 1) + ":" + shortName, sx + 4, y + 6, 1.0f,
                    active ? 0xFFFFFFA0 : 0xFFD0D8E0);
        }

        if (hudNoticeTicks > 0 && hudNotice != null && !hudNotice.isEmpty()) {
            int nw = graphics.measureTextWidth(hudNotice, 1.5f);
            graphics.drawText(hudNotice, (w - nw) / 2.0f, y - 22.0f, 1.5f, 0xFF90EE90);
        }
    }

    private void selectSlot(int index) {
        if (hotbarBlocks.isEmpty()) return;
        selectedSlot = Math.max(0, Math.min(hotbarBlocks.size() - 1, index));
        VintageBlockDefinition block = hotbarBlocks.get(selectedSlot);
        RubyDungInteraction.setSelectedTileId(block.getNumericId());
        showNotice("Selected: " + block.getName());
    }

    private void showNotice(String text) {
        this.hudNotice = text;
        this.hudNoticeTicks = 90;
    }

    public VintageBlockDefinition getSelectedBlock() {
        return hotbarBlocks.get(selectedSlot);
    }

    public RubyDungBedrockWorldStore getWorldStore() {
        return worldStore;
    }

    public void setActiveWorldId(String worldId) {
        this.activeWorldId = worldId;
    }

    public boolean hasLoadedWorldSession() {
        return activeWorldId != null || context.hasWorld();
    }

    public boolean saveActiveWorld() {
        if (activeWorldId == null || !context.hasWorld()) return false;
        try {
            VintageWorldAccess world = context.world();
            VintagePlayerAccess player = context.hasPlayer() ? context.player() : null;
            RubyDungWorldStore.WorldData data = RubyDungWorldGenerator.captureWorldData(world, player);
            worldStore.save(activeWorldId, data);
            return true;
        } catch (IOException ex) {
            context.log("Failed to save world " + activeWorldId + ": " + ex.getMessage());
            return false;
        }
    }
}
