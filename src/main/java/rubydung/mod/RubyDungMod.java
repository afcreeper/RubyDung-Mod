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
import vintage.loader.Vintage;
import vintage.loader.VintageGameHooks;
import vintage.loader.VintageKeybindManager;

import java.io.IOException;
import java.util.List;

/**
 * Main Vintage mod entry point for RubyDung-Mod.
 * Connects RubyDung's title screen, inventory, custom Ruby Block,
 * LevelDB world storage, world generation, and block interaction to Vintage APIs.
 */
public final class RubyDungMod implements VintageMod {
    private static final int KEY_ESCAPE = 1;
    private static final int KEY_1 = 2;
    private static final int KEY_E = 18;
    private static final int KEY_LBRACKET = 26;
    private static final int KEY_RBRACKET = 27;
    private static final int KEY_F5 = 63;

    private VintageContext context;
    private RubyDungBedrockWorldStore worldStore;
    private RubyDungScreenHost screenHost;
    private RubyDungInventoryScreen inventoryScreen;
    private final RubyDungInventory inventory = new RubyDungInventory();
    private final RubyDungBlockRenderer blockRenderer = new RubyDungBlockRenderer();
    private final RubyDungDroppedItemManager droppedItems = new RubyDungDroppedItemManager();
    private final RubyDungBlockRegistry blockRegistry = new RubyDungBlockRegistry();
    private final RubyDungSunRenderer sunRenderer = new RubyDungSunRenderer();
    private String activeWorldId;

    private boolean wasMenuDown;
    private boolean wasInventoryDown;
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
        inventory.giveStarterItems();
        syncHeldSelection();

        // Suppress prototype's inverted Mouse.next() click loop so clicks only go through RubyDungInteraction.
        try {
            context.input().setGameplayMouseSuppressed(true);
        } catch (Throwable ignored) {
        }

        this.screenHost = new RubyDungScreenHost(context, this);
        this.inventoryScreen = new RubyDungInventoryScreen(context, inventory, this);
        context.screens().registerScreen("rubydung:main", screenHost);
        context.screens().registerScreen("rubydung:inventory", inventoryScreen);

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

        // Keep the prototype camera projection dimensions and OpenGL viewport
        // synchronized with the actual window size before each frame. The
        // prototype initializes these dimensions once, so resizing can stretch
        // the 3D view unless the mod refreshes them.
        context.on("game.render.before", new VintageEventListener() {
            public void handle(Object data) {
                syncCameraViewport(data);
            }
        });

        context.on("world.render.3d", new VintageEventListener() {
            public void handle(Object data) {
                if (context.hasWorld() && context.hasPlayer()) {
                    sunRenderer.render(context.player());
                    blockRenderer.renderCustomBlocks(context.world(), context.player(), sunRenderer.getDaylightFactor());
                    droppedItems.render(context.player());
                }
            }
        });

        context.on("hud.render", new VintageEventListener() {
            public void handle(Object data) {
                if (data instanceof VintageGameHooks.HudRenderEvent) {
                    onHudRender(((VintageGameHooks.HudRenderEvent) data).getGraphics());
                }
            }
        });

        context.on("block.changed", new VintageEventListener() {
            public void handle(Object data) {
                if (data instanceof VintageGameHooks.BlockChangeEvent) {
                    VintageGameHooks.BlockChangeEvent e = (VintageGameHooks.BlockChangeEvent) data;
                    blockRenderer.onBlockChanged(e.getX(), e.getY(), e.getZ(), e.isSolid() ? e.getTileId() : 0);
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
                droppedItems.clear();
                resetInputState();
                if (context.hasWorld()) {
                    blockRenderer.rebuildIndex(context.world());
                }
            }
        });

        context.on("world.unloaded", new VintageEventListener() {
            public void handle(Object data) {
                saveActiveWorld();
                RubyDungInteraction.reset();
                droppedItems.clear();
                resetInputState();
                blockRenderer.clear();
                activeWorldId = null;
            }
        });

        context.on("screen.close", new VintageEventListener() {
            public void handle(Object data) {
                RubyDungInteraction.reset();
                resetInputState();
            }
        });

        context.log("RubyDung-Mod initialized (logical block ID registry, 36-slot inventory).");
    }

    private void syncCameraViewport(Object game) {
        try {
            Class<?> display = Class.forName("org.lwjgl.opengl.Display");
            int width = ((Integer) display.getMethod("getWidth").invoke(null)).intValue();
            int height = ((Integer) display.getMethod("getHeight").invoke(null)).intValue();
            if (width <= 0 || height <= 0) return;

            if (game != null) {
                java.lang.reflect.Field widthField = game.getClass().getDeclaredField("width");
                java.lang.reflect.Field heightField = game.getClass().getDeclaredField("height");
                widthField.setAccessible(true);
                heightField.setAccessible(true);
                if (widthField.getInt(game) != width) widthField.setInt(game, width);
                if (heightField.getInt(game) != height) heightField.setInt(game, height);
            }

            Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
            gl11.getMethod("glViewport", int.class, int.class, int.class, int.class)
                    .invoke(null, 0, 0, width, height);
        } catch (Throwable ex) {
            if (context != null) {
                context.log("Could not synchronize RubyDung camera viewport: " + ex.getMessage());
            }
        }
    }

    private void resetInputState() {
        wasMenuDown = false;
        wasInventoryDown = false;
        wasSaveDown = false;
        wasNextDown = false;
        wasPrevDown = false;
    }

    private void registerContent(VintageRegistry registry) {
        // Public IDs are decimal strings; storage IDs remain byte-sized for the prototype.
        blockRegistry.registerBlock("0000008", RubyDungBlockRenderer.ID_ROCK,
                new VintageBlockDefinition("rubydung:rock", "Rock", 1.5f, "blocks/stone.png"));
        blockRegistry.registerBlock("0000004", RubyDungBlockRenderer.ID_STONE,
                new VintageBlockDefinition("rubydung:stone", "Stone", 1.5f, "blocks/stone.png"));
        blockRegistry.registerBlock("0000002", RubyDungBlockRenderer.ID_GRASS,
                new VintageBlockDefinition("rubydung:grass", "Grass Block", 0.6f, "blocks/grass.png"));
        blockRegistry.registerBlock("0000003", RubyDungBlockRenderer.ID_DIRT,
                new VintageBlockDefinition("rubydung:dirt", "Dirt", 0.5f, "blocks/dirt.png"));

        VintageBlockDefinition cobble = new VintageBlockDefinition(
                "rubydung:cobblestone", "Cobblestone", 2.0f, "blocks/cobblestone.png");
        cobble.setUsesCustomRenderer(true);
        blockRegistry.registerBlock("0000009", RubyDungBlockRenderer.ID_COBBLESTONE, cobble);

        VintageBlockDefinition planks = new VintageBlockDefinition(
                "rubydung:planks", "Wood Planks", 2.0f, "blocks/planks.png");
        planks.setUsesCustomRenderer(true);
        blockRegistry.registerBlock("0000005", RubyDungBlockRenderer.ID_PLANKS, planks);

        VintageBlockDefinition sapling = new VintageBlockDefinition(
                "rubydung:sapling", "Sapling", 0.0f, "blocks/sapling.png", false, false);
        sapling.setUsesCustomRenderer(true);
        blockRegistry.registerBlock("0000006", RubyDungBlockRenderer.ID_SAPLING, sapling);

        VintageBlockDefinition rubyBlock = new VintageBlockDefinition(
                "rubydung:ruby_block", "Ruby Block", 3.0f, "blocks/ruby_block.png", true, true);
        rubyBlock.setUsesCustomRenderer(true);
        blockRegistry.registerBlock("0000007", RubyDungBlockRenderer.ID_RUBY_BLOCK, rubyBlock);

        VintageBlockDefinition bedrock = new VintageBlockDefinition(
                "rubydung:bedrock", "Bedrock", -1.0f, "textures/bedrock.png", true, true);
        bedrock.setUsesCustomRenderer(true);
        blockRegistry.registerBlock("0000001", RubyDungBlockRenderer.ID_BEDROCK, bedrock);

        blockRegistry.registerAll(registry);
        registry.registerItem(new VintageItemDefinition("rubydung:pickaxe", "Pickaxe", 1));
        registry.registerItem(new VintageItemDefinition("rubydung:shovel", "Shovel", 1));
    }

    private void registerKeybinds(VintageContext context) {
        context.registerKeybind("rubydung.menu", "Pause / Main Menu", KEY_ESCAPE, 0);
        context.registerKeybind("rubydung.inventory", "Open Inventory", KEY_E, 0);
        context.registerKeybind("rubydung.save", "Save World", KEY_F5, 0);
        context.registerKeybind("rubydung.slot_next", "Next Hotbar Slot", KEY_RBRACKET, 0);
        context.registerKeybind("rubydung.slot_prev", "Previous Hotbar Slot", KEY_LBRACKET, 0);
    }

    int getInventoryKeyCode() {
        List<VintageKeybindManager.BindingInfo> binds = Vintage.getKeybinds();
        for (int i = 0; i < binds.size(); i++) {
            if ("rubydung.inventory".equals(binds.get(i).getId())) {
                return binds.get(i).getKeyCode();
            }
        }
        return KEY_E;
    }

    private void onGameTick() {
        if (hudNoticeTicks > 0) hudNoticeTicks--;
        // Vintage's game.tick.end callback is one simulation tick (20 ticks per second).
        // Age dropped items while the world is loaded, including while a menu is open.
        if (context.hasWorld()) {
            sunRenderer.tick();
            droppedItems.tick(context.world(), context.hasPlayer() ? context.player() : null, inventory);
        }
        if (context.screens().isScreenOpen()) {
            wasMenuDown = context.isKeybindPressed("rubydung.menu");
            wasInventoryDown = context.isKeybindPressed("rubydung.inventory");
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

        int invKey = getInventoryKeyCode();
        boolean invDown = context.isKeybindPressed("rubydung.inventory") || context.input().isKeyDown(invKey);
        if (invDown && !wasInventoryDown) {
            context.screens().openScreen("rubydung:inventory");
            wasInventoryDown = true;
            return;
        }
        wasInventoryDown = invDown;

        boolean saveDown = context.isKeybindPressed("rubydung.save") || context.input().isKeyDown(KEY_F5);
        if (saveDown && !wasSaveDown) {
            if (saveActiveWorld()) showNotice("World & inventory saved");
        }
        wasSaveDown = saveDown;

        boolean nextDown = context.isKeybindPressed("rubydung.slot_next");
        if (nextDown && !wasNextDown) {
            inventory.cycleHotbarSlot(1);
            onHotbarChanged();
        }
        wasNextDown = nextDown;

        boolean prevDown = context.isKeybindPressed("rubydung.slot_prev");
        if (prevDown && !wasPrevDown) {
            inventory.cycleHotbarSlot(-1);
            onHotbarChanged();
        }
        wasPrevDown = prevDown;

        int wheel = context.input().getMouseDWheel();
        if (wheel > 0) {
            inventory.cycleHotbarSlot(-1);
            onHotbarChanged();
        } else if (wheel < 0) {
            inventory.cycleHotbarSlot(1);
            onHotbarChanged();
        }

        for (int i = 0; i < RubyDungInventory.HOTBAR_SIZE; i++) {
            if (context.input().isKeyDown(KEY_1 + i)) {
                if (inventory.getSelectedSlot() != i) {
                    inventory.selectHotbarSlot(i);
                    onHotbarChanged();
                }
            }
        }

        if (context.hasWorld() && context.hasPlayer()) {
            RubyDungInteraction.tick(context.world(), context.player(), context.input(), inventory, blockRenderer, droppedItems);
            syncHeldSelection();
        }
    }

    private void onHotbarChanged() {
        syncHeldSelection();
        RubyDungInventory.ItemStack held = inventory.getHeldItem();
        if (held != null) {
            showNotice(inventory.getItemName(held.itemId) + " x" + held.count);
        } else {
            showNotice("Empty hand");
        }
    }

    void syncHeldSelection() {
        RubyDungInventory.ItemStack held = inventory.getHeldItem();
        if (held != null && inventory.isPlaceableBlock(held.itemId)) {
            RubyDungInteraction.setSelectedTileId(held.itemId);
        }
    }

    private void onHudRender(VintageGraphics graphics) {
        if (graphics == null || graphics.getWidth() <= 0 || graphics.getHeight() <= 0) return;
        if (context.screens().isScreenOpen()) return;

        RubyDungInteraction.render(graphics);

        int w = graphics.getWidth();
        int h = graphics.getHeight();

        // 9-slot hotbar synchronized directly with RubyDungInventory
        int slotSize = 40;
        int gap = 3;
        int totalW = RubyDungInventory.HOTBAR_SIZE * slotSize + (RubyDungInventory.HOTBAR_SIZE - 1) * gap;
        int startX = (w - totalW) / 2;
        int y = h - slotSize - 10;

        for (int i = 0; i < RubyDungInventory.HOTBAR_SIZE; i++) {
            int sx = startX + i * (slotSize + gap);
            boolean active = (i == inventory.getSelectedSlot());
            graphics.fillRect(sx, y, slotSize, slotSize, active ? 0xCC2C3E50 : 0xAA141A21);
            graphics.drawRectOutline(sx, y, slotSize, slotSize, active ? 2.5f : 1.0f,
                    active ? 0xFFFFD54F : 0xFF708090);

            RubyDungInventory.ItemStack stack = inventory.getSlot(i);
            if (stack != null) {
                int color = RubyDungBlockRenderer.iconColor(stack.itemId);
                graphics.fillRect(sx + 8, y + 6, slotSize - 16, slotSize - 18, color);
                graphics.drawRectOutline(sx + 8, y + 6, slotSize - 16, slotSize - 18, 1.0f, 0xAA000000);
                String qty = Integer.toString(stack.count);
                int qw = graphics.measureTextWidth(qty, 1.1f);
                graphics.drawText(qty, sx + slotSize - qw - 3, y + slotSize - 10, 1.1f, 0xFFFFFFFF);
            }
            graphics.drawText(Integer.toString(i + 1), sx + 3, y + 2, 1.0f, 0xFF90A4AE);
        }

        if (hudNoticeTicks > 0 && hudNotice != null && !hudNotice.isEmpty()) {
            int nw = graphics.measureTextWidth(hudNotice, 1.4f);
            graphics.drawText(hudNotice, (w - nw) / 2.0f, y - 22.0f, 1.4f, 0xFFFFE082);
        }
    }

    private void showNotice(String text) {
        this.hudNotice = text;
        this.hudNoticeTicks = 90;
    }

    public RubyDungInventory getInventory() {
        return inventory;
    }

    public RubyDungBlockRenderer getBlockRenderer() {
        return blockRenderer;
    }

    public RubyDungBlockRegistry getBlockRegistry() {
        return blockRegistry;
    }

    public RubyDungSunRenderer getSunRenderer() {
        return sunRenderer;
    }

    /**
     * Registers a mod block using a seven-or-more-digit logical ID. The
     * registry allocates a free byte-sized storage slot for the original game.
     */
    public int registerBlock(String logicalId, VintageBlockDefinition definition) {
        if (context == null) throw new IllegalStateException("RubyDung-Mod is not initialized");
        int storageId = blockRegistry.registerBlock(logicalId, definition);
        context.registry().registerBlock(definition, storageId);
        return storageId;
    }

    /** Registers a mod block at an explicitly chosen, unused byte-sized storage slot. */
    public void registerBlock(String logicalId, int storageId, VintageBlockDefinition definition) {
        if (context == null) throw new IllegalStateException("RubyDung-Mod is not initialized");
        blockRegistry.registerBlock(logicalId, storageId, definition);
        context.registry().registerBlock(definition, storageId);
    }

    public RubyDungBedrockWorldStore getWorldStore() {
        return worldStore;
    }

    public void setActiveWorldId(String worldId) {
        this.activeWorldId = worldId;
    }

    void onWorldCreatedInStore(String worldId, VintageWorldAccess world) {
        this.activeWorldId = worldId;
        blockRenderer.rebuildIndex(world);
        droppedItems.clear();
        RubyDungInteraction.reset();
        resetInputState();
    }

    void onWorldLoadedFromStore(String worldId, VintageWorldAccess world) {
        this.activeWorldId = worldId;
        blockRenderer.rebuildIndex(world);
        droppedItems.clear();
        try {
            byte[] rawDroppedItems = worldStore.loadDroppedItems(worldId);
            if (rawDroppedItems != null && !droppedItems.decode(rawDroppedItems, inventory)) {
                droppedItems.clear();
                context.log("Saved dropped items were invalid/corrupted; discarded them.");
            }
        } catch (IOException ex) {
            context.log("Could not load dropped items for " + worldId + ": " + ex.getMessage());
        }
        try {
            byte[] rawInv = worldStore.loadInventory(worldId);
            if (rawInv == null || !inventory.decode(rawInv)) {
                inventory.giveStarterItems();
                if (rawInv != null) {
                    context.log("Saved inventory was invalid/corrupted; initialized starter inventory.");
                }
            }
        } catch (IOException ex) {
            context.log("Could not load inventory for " + worldId + ": " + ex.getMessage());
            inventory.giveStarterItems();
        }
        syncHeldSelection();
        RubyDungInteraction.reset();
        resetInputState();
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
            byte[] invBytes = inventory.encode();
            byte[] droppedBytes = droppedItems.encode();
            worldStore.save(activeWorldId, data, invBytes, droppedBytes);
            return true;
        } catch (IOException ex) {
            context.log("Failed to save world " + activeWorldId + ": " + ex.getMessage());
            return false;
        }
    }
}
