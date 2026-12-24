package com.terribleclient.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.terribleclient.client.BlockEsp.BlockEntry;

/**
 * Searchable block picker for Block ESP. Lists every block in the registry;
 * click a row to add/remove it from the ESP selection. Also holds the
 * enable / through-walls / tracers / range / colour controls.
 */
public class BlockEspScreen extends Screen {
	private static final int ACCENT = 0xFF3FA9F5;
	private static final int PANEL_BG = 0xFF14161C;
	private static final int TITLE_BG = 0xFF1E222E;
	private static final int ROW_HOVER = 0xFF232936;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int MUTED = 0xFF9AA3B2;
	private static final int ON = 0xFF46E646;
	private static final int OFF = 0xFFFF5050;
	private static final int ROW_H = 18;
	private static final int OPT_H = 16;

	private final List<BlockEntry> all = BlockEsp.allBlocks();
	private final List<BlockEntry> filtered = new ArrayList<>();
	private EditBox search;
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int firstRow;

	public BlockEspScreen() {
		super(Component.literal("Block ESP"));
	}

	@Override
	protected void init() {
		super.init();
		panelW = Math.min(440, this.width - 16);
		panelH = Math.min(340, this.height - 16);
		panelX = (this.width - panelW) / 2;
		panelY = (this.height - panelH) / 2;
		search = addRenderableWidget(new EditBox(this.font, panelX + 12, panelY + 24, panelW - 24, 18,
				Component.literal("Search blocks...")));
		search.setMaxLength(64);
		search.setResponder(this::applyFilter);
		setInitialFocus(search);
		applyFilter(search.getValue());
	}

	private void applyFilter(String text) {
		filtered.clear();
		String q = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
		for (BlockEntry entry : all) {
			if (q.isEmpty()
					|| entry.displayName().toLowerCase(Locale.ROOT).contains(q)
					|| entry.id().toString().contains(q)) {
				filtered.add(entry);
			}
		}
		firstRow = 0;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private int innerX() {
		return panelX + 12;
	}

	private int innerW() {
		return panelW - 24;
	}

	private int optY1() {
		return panelY + 46;
	}

	private int optY2() {
		return panelY + 64;
	}

	private int row1X(int i) {
		return innerX() + i * (row1W() + 4);
	}

	private int row1W() {
		return (innerW() - 8) / 3;
	}

	private int colorW() {
		return Math.min(150, innerW() / 3);
	}

	private int rangeW() {
		return innerW() - colorW() - 18 - 18 - 12;
	}

	private int minusX() {
		return innerX() + rangeW() + 4;
	}

	private int plusX() {
		return minusX() + 18 + 4;
	}

	private int colorX() {
		return plusX() + 18 + 4;
	}

	private int listTop() {
		return panelY + 86;
	}

	private int listBottom() {
		return panelY + panelH - 26;
	}

	private int maxRows() {
		return Math.max(1, (listBottom() - listTop()) / ROW_H);
	}

	private int clearX() {
		return innerX();
	}

	private int clearY() {
		return panelY + panelH - 20;
	}

	private int doneX() {
		return panelX + panelW - 12 - 50;
	}

	private int doneY() {
		return panelY + panelH - 20;
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, this.width, this.height, 0xB0000000);
		g.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, ACCENT);
		g.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG);
		g.fill(panelX, panelY, panelX + panelW, panelY + 22, TITLE_BG);
		g.drawString(this.font, "Block ESP", panelX + 12, panelY + 7, TEXT, false);
		String count = BlockEsp.selectedCount() + " selected";
		g.drawString(this.font, count, panelX + panelW - 12 - this.font.width(count), panelY + 7, MUTED, false);

		// Option row 1: feature toggles
		int y1 = optY1();
		int w1 = row1W();
		drawToggle(g, row1X(0), y1, w1, "Enabled: " + onOff(BlockEsp.isEnabled()),
				BlockEsp.isEnabled(), inside(mouseX, mouseY, row1X(0), y1, w1, OPT_H));
		drawToggle(g, row1X(1), y1, w1, "Walls: " + onOff(BlockEsp.isThroughWalls()),
				BlockEsp.isThroughWalls(), inside(mouseX, mouseY, row1X(1), y1, w1, OPT_H));
		drawToggle(g, row1X(2), y1, w1, "Tracers: " + onOff(BlockEsp.hasTracers()),
				BlockEsp.hasTracers(), inside(mouseX, mouseY, row1X(2), y1, w1, OPT_H));

		// Option row 2: range and colour
		int y2 = optY2();
		drawLabel(g, innerX(), y2, rangeW(), OPT_H, "Range: " + (int) BlockEsp.getRange() + "m",
				inside(mouseX, mouseY, innerX(), y2, rangeW(), OPT_H));
		drawLabel(g, minusX(), y2, 18, OPT_H, "-",
				inside(mouseX, mouseY, minusX(), y2, 18, OPT_H));
		drawLabel(g, plusX(), y2, 18, OPT_H, "+",
				inside(mouseX, mouseY, plusX(), y2, 18, OPT_H));
		drawColour(g, colorX(), y2, colorW(), OPT_H, mouseX, mouseY);

		// Block list
		int top = listTop();
		int bottom = listBottom();
		int rows = maxRows();
		int maxFirst = Math.max(0, filtered.size() - rows);
		if (firstRow > maxFirst) {
			firstRow = maxFirst;
		}
		g.enableScissor(panelX + 4, top, panelX + panelW - 4, bottom);
		if (filtered.isEmpty()) {
			g.drawCenteredString(this.font, "No blocks match your search", panelX + panelW / 2, top + 10, MUTED);
		}
		for (int i = 0; i < rows; i++) {
			int idx = firstRow + i;
			if (idx >= filtered.size()) {
				break;
			}
			BlockEntry entry = filtered.get(idx);
			int y = top + i * ROW_H;
			boolean hover = mouseX >= panelX + 4 && mouseX < panelX + panelW - 4
					&& mouseY >= y && mouseY < y + ROW_H && mouseY >= top && mouseY < bottom;
			if (hover) {
				g.fill(panelX + 4, y, panelX + panelW - 4, y + ROW_H - 1, ROW_HOVER);
			}
			boolean selected = BlockEsp.isSelected(entry.block());
			int bx = panelX + 12;
			int by = y + 4;
			g.fill(bx, by, bx + 10, by + 10, selected ? ON : 0xFF333A4A);
			if (selected) {
				g.fill(bx + 2, by + 2, bx + 8, by + 8, PANEL_BG);
			}
			String name = entry.displayName();
			int nx = bx + 16;
			g.drawString(this.font, name, nx, y + 5, selected ? ON : TEXT, false);
			String id = entry.id().toString();
			int idW = this.font.width(id);
			int idxX = panelX + panelW - 14 - idW;
			if (nx + this.font.width(name) + 10 < idxX) {
				g.drawString(this.font, id, idxX, y + 5, MUTED, false);
			}
		}
		g.disableScissor();

		// Scrollbar
		if (filtered.size() > rows) {
			int viewH = bottom - top;
			int thumbH = Math.max(16, (int) ((double) viewH * rows / filtered.size()));
			int thumbY = top + (int) ((double) (viewH - thumbH) * firstRow / (filtered.size() - rows));
			int sx = panelX + panelW - 8;
			g.fill(sx, top, sx + 3, bottom, 0xFF2A3040);
			g.fill(sx, thumbY, sx + 3, thumbY + thumbH, ACCENT);
		}

		// Bottom buttons
		drawLabel(g, clearX(), clearY(), 110, 14, "Clear selection",
				inside(mouseX, mouseY, clearX(), clearY(), 110, 14));
		drawLabel(g, doneX(), doneY(), 50, 14, "Done", inside(mouseX, mouseY, doneX(), doneY(), 50, 14));

		super.render(g, mouseX, mouseY, partialTick);
	}

	private static String onOff(boolean value) {
		return value ? "ON" : "OFF";
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private void drawToggle(GuiGraphics g, int x, int y, int w, String label, boolean on, boolean hover) {
		g.fill(x, y, x + w, y + OPT_H, hover ? 0xFF2A3142 : 0xFF1B202C);
		g.fill(x, y + OPT_H - 1, x + w, y + OPT_H, on ? ON : 0xFF333A4A);
		g.drawCenteredString(this.font, label, x + w / 2, y + (OPT_H - 8) / 2, on ? ON : OFF);
	}

	private void drawLabel(GuiGraphics g, int x, int y, int w, int h, String label, boolean hover) {
		g.fill(x, y, x + w, y + h, hover ? 0xFF2A3142 : 0xFF1B202C);
		g.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, TEXT);
	}

	private void drawColour(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY) {
		boolean hover = inside(mouseX, mouseY, x, y, w, h);
		g.fill(x, y, x + w, y + h, hover ? 0xFF2A3142 : 0xFF1B202C);
		int rgb = BlockEsp.getColor();
		int sw = 10;
		int sx = x + w - sw - 4;
		int sy = y + (h - sw) / 2;
		g.fill(sx - 1, sy - 1, sx + sw + 1, sy + sw + 1, 0xFFFFFFFF);
		g.fill(sx, sy, sx + sw, sy + sw, 0xFF000000 | rgb);
		String label = "Colour: " + Settings.paletteName(rgb);
		int maxTextW = w - sw - 12;
		if (this.font.width(label) > maxTextW) {
			label = "Colour";
		}
		g.drawString(this.font, label, x + 6, y + (h - 8) / 2, TEXT, false);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dblClick) {
		if (super.mouseClicked(e, dblClick)) {
			return true;
		}
		if (e.button() != 0) {
			return false;
		}
		double mx = e.x();
		double my = e.y();
		int y1 = optY1();
		int w1 = row1W();
		if (inside(mx, my, row1X(0), y1, w1, OPT_H)) {
			BlockEsp.setEnabled(!BlockEsp.isEnabled());
			BlockEsp.save();
			return true;
		}
		if (inside(mx, my, row1X(1), y1, w1, OPT_H)) {
			BlockEsp.setThroughWalls(!BlockEsp.isThroughWalls());
			BlockEsp.save();
			return true;
		}
		if (inside(mx, my, row1X(2), y1, w1, OPT_H)) {
			BlockEsp.setTracers(!BlockEsp.hasTracers());
			BlockEsp.save();
			return true;
		}
		int y2 = optY2();
		if (inside(mx, my, minusX(), y2, 18, OPT_H)) {
			BlockEsp.setRange(BlockEsp.getRange() - 8);
			BlockEsp.save();
			return true;
		}
		if (inside(mx, my, plusX(), y2, 18, OPT_H)) {
			BlockEsp.setRange(BlockEsp.getRange() + 8);
			BlockEsp.save();
			return true;
		}
		if (inside(mx, my, colorX(), y2, colorW(), OPT_H)) {
			BlockEsp.setColor(Settings.cycleColor(BlockEsp.getColor(), 1));
			BlockEsp.save();
			return true;
		}
		if (inside(mx, my, clearX(), clearY(), 110, 14)) {
			BlockEsp.clearSelection();
			BlockEsp.save();
			return true;
		}
		if (inside(mx, my, doneX(), doneY(), 50, 14)) {
			this.onClose();
			return true;
		}
		if (my >= listTop() && my < listBottom() && mx >= panelX && mx <= panelX + panelW) {
			int idx = firstRow + (int) ((my - listTop()) / ROW_H);
			if (idx >= 0 && idx < filtered.size()) {
				BlockEsp.toggleBlock(filtered.get(idx).block());
				BlockEsp.save();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseX >= panelX && mouseX <= panelX + panelW
				&& mouseY >= listTop() && mouseY <= listBottom()) {
			int maxFirst = Math.max(0, filtered.size() - maxRows());
			firstRow = Math.max(0, Math.min(maxFirst, firstRow - (int) Math.signum(scrollY) * 3));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == GLFW.GLFW_KEY_ESCAPE) {
			this.onClose();
			return true;
		}
		return super.keyPressed(e);
	}

	@Override
	public void onClose() {
		BlockEsp.save();
		super.onClose();
	}
}
