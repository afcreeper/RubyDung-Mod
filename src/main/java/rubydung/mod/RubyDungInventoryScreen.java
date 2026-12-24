package rubydung.mod;

import vintage.api.VintageContext;
import vintage.api.VintageGraphics;
import vintage.api.VintageScreen;
import vintage.api.VintageScreenManager;

/**
 * VintageScreen-based inventory GUI connected directly to {@link RubyDungInventory}.
 *
 * Controls:
 * - Left-click: select slot, move stack, combine matching stacks, or swap stacks.
 * - Right-click: split half into an empty slot, or move 1 item into a matching/empty slot.
 * - Keys 1-9: select active hotbar slot.
 * - E (or configured inventory key) / ESC: close inventory.
 */
public final class RubyDungInventoryScreen implements VintageScreen {
    private static final int KEY_ESCAPE = 1;
    private static final int KEY_1 = 2;
    private static final int KEY_E = 18;

    private static final int COLS = 9;
    private static final int STORAGE_ROWS = 3;
    private static final int SLOT_SIZE = 44;
    private static final int SLOT_GAP = 4;

    private final VintageContext context;
    private final RubyDungInventory inventory;
    private final RubyDungMod mod;

    private VintageScreenManager manager;
    private int selectedSourceSlot = -1;
    private int hoveredSlot = -1;
    private int lastWidth;
    private int lastHeight;
    private String statusText = "";

    public RubyDungInventoryScreen(VintageContext context, RubyDungInventory inventory, RubyDungMod mod) {
        this.context = context;
        this.inventory = inventory;
        this.mod = mod;
    }

    @Override
    public void onOpen(VintageScreenManager manager) {
        this.manager = manager;
        this.selectedSourceSlot = -1;
        this.hoveredSlot = -1;
        this.statusText = "";
        try {
            context.input().setMouseGrabbed(false);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onClose() {
        this.selectedSourceSlot = -1;
        this.hoveredSlot = -1;
        RubyDungInteraction.reset();
        try {
            context.input().setMouseGrabbed(true);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean pausesGame() {
        return true;
    }

    @Override
    public void render(VintageGraphics g, int mouseX, int mouseY, float partialTicks) {
        int w = g.getWidth();
        int h = g.getHeight();
        if (w <= 0 || h <= 0) return;
        this.lastWidth = w;
        this.lastHeight = h;
        this.hoveredSlot = hitTestSlot(mouseX, mouseY, w, h);

        // Backdrop
        g.fillRect(0, 0, w, h, 0xB810141A);

        int gridW = COLS * SLOT_SIZE + (COLS - 1) * SLOT_GAP;
        int panelPad = 18;
        int panelW = gridW + panelPad * 2;
        int storageH = STORAGE_ROWS * (SLOT_SIZE + SLOT_GAP);
        int hotbarGap = 14;
        int panelH = 44 + storageH + hotbarGap + SLOT_SIZE + 54;
        int px = (w - panelW) / 2;
        int py = (h - panelH) / 2;

        g.fillRect(px, py, panelW, panelH, 0xEE1F2630);
        g.drawRectOutline(px, py, panelW, panelH, 2.0f, 0xFF8FA3B8);

        String title = "Inventory";
        int tw = g.measureTextWidth(title, 2.0f);
        g.drawText(title, px + (panelW - tw) / 2.0f, py + 12, 2.0f, 0xFFFFFFFF);

        int gridX = px + panelPad;
        int storageY = py + 42;

        // Main storage (slots 9..35)
        for (int row = 0; row < STORAGE_ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int slotIndex = RubyDungInventory.HOTBAR_SIZE + row * COLS + col;
                int sx = gridX + col * (SLOT_SIZE + SLOT_GAP);
                int sy = storageY + row * (SLOT_SIZE + SLOT_GAP);
                drawSlot(g, slotIndex, sx, sy, false);
            }
        }

        // Hotbar (slots 0..8)
        int hotbarY = storageY + storageH + hotbarGap;
        for (int col = 0; col < COLS; col++) {
            int sx = gridX + col * (SLOT_SIZE + SLOT_GAP);
            drawSlot(g, col, sx, hotbarY, col == inventory.getSelectedSlot());
        }

        // Tooltip / status line
        String info = buildInfoLine();
        int iw = g.measureTextWidth(info, 1.3f);
        g.drawText(info, px + (panelW - iw) / 2.0f, hotbarY + SLOT_SIZE + 12, 1.3f, 0xFFFFE082);

        String hint = "LMB: Select/Move/Combine | RMB: Split/Place 1 | 1-9: Hold | E/ESC: Close";
        int hw = g.measureTextWidth(hint, 1.0f);
        g.drawText(hint, px + (panelW - hw) / 2.0f, hotbarY + SLOT_SIZE + 32, 1.0f, 0xFFB0BEC5);
    }

    private void drawSlot(VintageGraphics g, int slotIndex, int sx, int sy, boolean isActiveHotbar) {
        boolean selected = (slotIndex == selectedSourceSlot);
        boolean hovered = (slotIndex == hoveredSlot);

        int bg = selected ? 0xFF3E5A7A : (hovered ? 0xFF344457 : 0xFF141920);
        int border = selected ? 0xFFFFD54F : (isActiveHotbar ? 0xFFFFFFFF : (hovered ? 0xFF90CAF9 : 0xFF566573));
        float bw = (selected || isActiveHotbar) ? 2.0f : 1.0f;

        g.fillRect(sx, sy, SLOT_SIZE, SLOT_SIZE, bg);
        g.drawRectOutline(sx, sy, SLOT_SIZE, SLOT_SIZE, bw, border);

        RubyDungInventory.ItemStack stack = inventory.getSlot(slotIndex);
        if (stack != null) {
            int swatch = RubyDungBlockRenderer.iconColor(stack.itemId);
            g.fillRect(sx + 8, sy + 6, SLOT_SIZE - 16, SLOT_SIZE - 20, swatch);
            g.drawRectOutline(sx + 8, sy + 6, SLOT_SIZE - 16, SLOT_SIZE - 20, 1.0f, 0xAA000000);

            String countStr = Integer.toString(stack.count);
            int cw = g.measureTextWidth(countStr, 1.2f);
            g.drawText(countStr, sx + SLOT_SIZE - cw - 4, sy + SLOT_SIZE - 11, 1.2f, 0xFFFFFFFF);
        }

        if (slotIndex < RubyDungInventory.HOTBAR_SIZE) {
            g.drawText(Integer.toString(slotIndex + 1), sx + 3, sy + 2, 1.0f, 0xFF90A4AE);
        }
    }

    private String buildInfoLine() {
        if (!statusText.isEmpty()) return statusText;
        int inspect = hoveredSlot >= 0 ? hoveredSlot
                : (selectedSourceSlot >= 0 ? selectedSourceSlot : inventory.getSelectedSlot());
        RubyDungInventory.ItemStack stack = inventory.getSlot(inspect);
        if (stack == null) {
            return inspect < RubyDungInventory.HOTBAR_SIZE
                    ? "Hotbar Slot " + (inspect + 1) + " (empty)"
                    : "Slot " + (inspect + 1) + " (empty)";
        }
        String name = inventory.getItemName(stack.itemId);
        String kind = inventory.isPlaceableBlock(stack.itemId) ? "Block" : "Item";
        return name + " [" + kind + " #" + stack.itemId + "] x" + stack.count + "/" + stack.maxStack;
    }

    @Override
    public boolean onMouse(int button, boolean down, int mouseX, int mouseY) {
        if (!down) return false;
        int slot = hitTestSlot(mouseX, mouseY, lastWidth, lastHeight);
        if (slot < 0) {
            selectedSourceSlot = -1;
            return true;
        }
        if (button == 0) {
            handleLeftClickSlot(slot);
            return true;
        }
        if (button == 1) {
            handleRightClickSlot(slot);
            return true;
        }
        return false;
    }

    /** Exposed for headless unit testing of slot click logic. */
    void handleLeftClickSlot(int slot) {
        statusText = "";
        if (selectedSourceSlot == -1) {
            if (inventory.getSlot(slot) != null) {
                selectedSourceSlot = slot;
            }
            return;
        }
        if (selectedSourceSlot == slot) {
            selectedSourceSlot = -1;
            return;
        }
        boolean moved = inventory.moveSlot(selectedSourceSlot, slot);
        if (!moved) {
            statusText = "Cannot move/combine stack there";
        }
        selectedSourceSlot = -1;
        mod.syncHeldSelection();
    }

    /** Exposed for headless unit testing of right-click split/single-move logic. */
    void handleRightClickSlot(int slot) {
        statusText = "";
        if (selectedSourceSlot == -1) {
            if (inventory.getSlot(slot) != null) {
                selectedSourceSlot = slot;
            }
            return;
        }
        if (selectedSourceSlot == slot) {
            selectedSourceSlot = -1;
            return;
        }
        boolean ok;
        if (inventory.getSlot(slot) == null) {
            ok = inventory.splitSlot(selectedSourceSlot, slot);
        } else {
            ok = inventory.moveSingle(selectedSourceSlot, slot);
        }
        if (!ok) {
            statusText = "Cannot split/place 1 item there";
        } else if (inventory.getSlot(selectedSourceSlot) == null) {
            selectedSourceSlot = -1;
        }
        mod.syncHeldSelection();
    }

    @Override
    public boolean onKey(int keyCode, char typedChar, boolean down, int modifiers) {
        if (!down) return false;
        int invKey = mod.getInventoryKeyCode();
        if (keyCode == KEY_ESCAPE || keyCode == invKey || keyCode == KEY_E) {
            close();
            return true;
        }
        if (keyCode >= KEY_1 && keyCode < KEY_1 + RubyDungInventory.HOTBAR_SIZE) {
            inventory.selectHotbarSlot(keyCode - KEY_1);
            mod.syncHeldSelection();
            return true;
        }
        return false;
    }

    private void close() {
        if (manager != null) manager.closeScreen();
        else context.screens().closeScreen();
    }

    int hitTestSlot(int mx, int my, int w, int h) {
        if (w <= 0 || h <= 0) return -1;
        int gridW = COLS * SLOT_SIZE + (COLS - 1) * SLOT_GAP;
        int panelPad = 18;
        int panelW = gridW + panelPad * 2;
        int storageH = STORAGE_ROWS * (SLOT_SIZE + SLOT_GAP);
        int hotbarGap = 14;
        int panelH = 44 + storageH + hotbarGap + SLOT_SIZE + 54;
        int px = (w - panelW) / 2;
        int py = (h - panelH) / 2;
        int gridX = px + panelPad;
        int storageY = py + 42;
        int hotbarY = storageY + storageH + hotbarGap;

        for (int row = 0; row < STORAGE_ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int sx = gridX + col * (SLOT_SIZE + SLOT_GAP);
                int sy = storageY + row * (SLOT_SIZE + SLOT_GAP);
                if (mx >= sx && mx <= sx + SLOT_SIZE && my >= sy && my <= sy + SLOT_SIZE) {
                    return RubyDungInventory.HOTBAR_SIZE + row * COLS + col;
                }
            }
        }
        for (int col = 0; col < COLS; col++) {
            int sx = gridX + col * (SLOT_SIZE + SLOT_GAP);
            if (mx >= sx && mx <= sx + SLOT_SIZE && my >= hotbarY && my <= hotbarY + SLOT_SIZE) {
                return col;
            }
        }
        return -1;
    }
}
