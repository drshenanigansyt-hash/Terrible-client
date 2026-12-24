package com.terribleclient.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import com.terribleclient.client.BlockEsp.BlockEntry;

/**
 * Searchable block picker for Block ESP. Lists every block in the registry;
 * click a row to add/remove it. The remaining options live on the menu's Block ESP page.
 */
public class BlockEspScreen extends Screen {
	private static final int ACCENT = 0xFFF59E0B;
	private static final int PANEL_TOP = 0xFF1A1D27;
	private static final int PANEL_BOTTOM = 0xFF12141B;
	private static final int CARD = 0xFF20242F;
	private static final int TRACK = 0xFF363C4C;
	private static final int TEXT = 0xFFF2F4F8;
	private static final int MUTED = 0xFF98A1B3;

	private static final int PAD = 12;
	private static final int ROW_H = 22;
	private static final int BUTTON_H = 18;
	private static final int CLEAR_W = 90;
	private static final int DONE_W = 54;

	/** Screen to return to, or null for the game. */
	private final Screen parent;
	private final List<BlockEntry> filtered = new ArrayList<>();
	private final Map<Block, ItemStack> icons = new HashMap<>();
	private EditBox search;
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private float scroll;
	private int scrollTarget;
	private long lastFrame;

	public BlockEspScreen(Screen parent) {
		super(Component.literal("Block ESP"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		super.init();
		panelW = Math.min(440, this.width - 16);
		panelH = Math.min(300, this.height - 16);
		panelX = (this.width - panelW) / 2;
		panelY = (this.height - panelH) / 2;
		String query = search == null ? "" : search.getValue();
		search = new EditBox(this.font, panelX + PAD + 20, searchY() + 6, panelW - PAD * 2 - 28, 12,
				Component.literal("Search blocks"));
		search.setBordered(false);
		search.setMaxLength(64);
		search.setTextColor(TEXT);
		search.setTextShadow(false);
		search.setValue(query);
		search.setResponder(this::applyFilter);
		addRenderableWidget(search);
		setInitialFocus(search);
		applyFilter(query);
	}

	/** Matching blocks: selected ones first, then names starting with the search, then the rest. */
	private void applyFilter(String text) {
		filtered.clear();
		String q = text.trim().toLowerCase(Locale.ROOT);
		List<BlockEntry> starting = new ArrayList<>();
		List<BlockEntry> rest = new ArrayList<>();
		for (BlockEntry entry : BlockEsp.allBlocks()) {
			String name = entry.displayName().toLowerCase(Locale.ROOT);
			if (!name.contains(q) && !entry.id().toString().contains(q)) {
				continue;
			}
			if (BlockEsp.isSelected(entry.block())) {
				filtered.add(entry);
			} else {
				(name.startsWith(q) ? starting : rest).add(entry);
			}
		}
		filtered.addAll(starting);
		filtered.addAll(rest);
		scroll = 0;
		scrollTarget = 0;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ---- Layout ----

	private int searchY() {
		return panelY + 40;
	}

	private int listTop() {
		return panelY + 68;
	}

	private int listBottom() {
		return panelY + panelH - 32;
	}

	private int buttonY() {
		return panelY + panelH - 25;
	}

	private int doneX() {
		return panelX + panelW - PAD - DONE_W;
	}

	private int maxScroll() {
		return Math.max(0, filtered.size() * ROW_H - (listBottom() - listTop()));
	}

	private int rowAt(double mx, double my) {
		if (!inside(mx, my, panelX + PAD, listTop(), panelW - PAD * 2, listBottom() - listTop())) {
			return -1;
		}
		int i = (int) ((my - listTop() + scroll) / ROW_H);
		return i < filtered.size() ? i : -1;
	}

	private boolean overClear(double mx, double my) {
		return BlockEsp.selectedCount() > 0
				&& inside(mx, my, panelX + PAD, buttonY(), CLEAR_W, BUTTON_H);
	}

	private boolean overDone(double mx, double my) {
		return inside(mx, my, doneX(), buttonY(), DONE_W, BUTTON_H);
	}

	// ---- Rendering ----

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		renderBlurredBackground(g);
		g.fillGradient(0, 0, this.width, this.height, 0x70080A10, 0xA0080A10);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		scroll += (scrollTarget - scroll) * (1f - (float) Math.exp(-20f * dt));
		if (Math.abs(scrollTarget - scroll) < 0.1f) {
			scroll = scrollTarget;
		}

		Shapes.glow(g, panelX, panelY + 4, panelW, panelH, 12, 26, 0x80000000);
		Shapes.glow(g, panelX, panelY, panelW, panelH, 12, 12, Shapes.fade(ACCENT, 0.16f));
		Shapes.gradient(g, panelX, panelY, panelW, panelH, 12, PANEL_TOP, PANEL_BOTTOM, false);
		Shapes.outline(g, panelX, panelY, panelW, panelH, 12, 0.75f, 0x24FFFFFF);

		int count = BlockEsp.selectedCount();
		g.drawString(this.font, "Choose blocks", panelX + PAD + 2, panelY + 13, TEXT, false);
		g.drawString(this.font, "Click to highlight them in the world", panelX + PAD + 2, panelY + 25, MUTED, false);
		String label = count + " selected";
		int pillW = this.font.width(label) + 14;
		int pillX = panelX + panelW - PAD - pillW;
		Shapes.rect(g, pillX, panelY + 10, pillW, 15, 7.5f, count > 0 ? Shapes.fade(ACCENT, 0.2f) : CARD);
		g.drawString(this.font, label, pillX + 7, panelY + 14, count > 0 ? ACCENT : MUTED, false);

		renderSearch(g);
		renderList(g, mouseX, mouseY);

		if (count > 0) {
			button(g, panelX + PAD, CLEAR_W, "Clear all", TRACK, TEXT, overClear(mouseX, mouseY));
		}
		button(g, doneX(), DONE_W, "Done", ACCENT, 0xFF1A1206, overDone(mouseX, mouseY));

		if (rowAt(mouseX, mouseY) >= 0 || overClear(mouseX, mouseY) || overDone(mouseX, mouseY)) {
			g.requestCursor(CursorTypes.POINTING_HAND);
		}
		super.render(g, mouseX, mouseY, partialTick);
	}

	private void renderSearch(GuiGraphics g) {
		int x = panelX + PAD;
		int y = searchY();
		int w = panelW - PAD * 2;
		Shapes.rect(g, x, y, w, 20, 7, CARD);
		Shapes.outline(g, x, y, w, 20, 7, 0.75f, Shapes.fade(ACCENT, search.isFocused() ? 0.7f : 0.2f));
		// Magnifier: lens plus a stepped handle
		Shapes.ring(g, x + 10, y + 9, 3.5f, 1, MUTED);
		for (int i = 0; i < 3; i++) {
			Shapes.circle(g, x + 13 + i, y + 12 + i, 0.75f, MUTED);
		}
		// EditBox hides its own hint while focused, and this box always starts focused
		if (search.getValue().isEmpty()) {
			g.drawString(this.font, "Search blocks...", x + 20, y + 6, Shapes.fade(MUTED, 0.7f), false);
		}
	}

	private void renderList(GuiGraphics g, int mouseX, int mouseY) {
		int x = panelX + PAD;
		int w = panelW - PAD * 2;
		int top = listTop();
		int bottom = listBottom();
		if (filtered.isEmpty()) {
			g.drawCenteredString(this.font, "No blocks match your search", panelX + panelW / 2,
					(top + bottom) / 2 - 4, MUTED);
			return;
		}
		int hovered = rowAt(mouseX, mouseY);
		int offset = Math.round(scroll);
		g.enableScissor(x, top, x + w, bottom);
		int last = Math.min(filtered.size() - 1, (offset + bottom - top) / ROW_H);
		for (int i = offset / ROW_H; i <= last; i++) {
			BlockEntry entry = filtered.get(i);
			int y = top + i * ROW_H - offset;
			boolean selected = BlockEsp.isSelected(entry.block());
			if (selected) {
				Shapes.rect(g, x, y + 1, w - 6, ROW_H - 2, 6, Shapes.fade(ACCENT, i == hovered ? 0.24f : 0.15f));
			} else if (i == hovered) {
				Shapes.rect(g, x, y + 1, w - 6, ROW_H - 2, 6, 0x14FFFFFF);
			}
			// Some blocks, such as fire, have no item form and so no icon
			ItemStack icon = icons.computeIfAbsent(entry.block(), ItemStack::new);
			if (!icon.isEmpty()) {
				g.renderFakeItem(icon, x + 5, y + 3);
			}
			check(g, x + w - 22, y + ROW_H / 2f, selected);

			int nameX = x + 27;
			int right = x + w - 34;
			String name = clip(entry.displayName(), right - nameX);
			g.drawString(this.font, name, nameX, y + 7, selected ? TEXT : 0xFFD5DAE4, false);
			String id = entry.id().toString();
			int idX = right - this.font.width(id);
			if (nameX + this.font.width(name) + 12 < idX) {
				g.drawString(this.font, id, idX, y + 7, Shapes.fade(MUTED, 0.6f), false);
			}
		}
		g.disableScissor();

		if (maxScroll() > 0) {
			float view = bottom - top;
			float thumb = Math.max(18, view * view / (filtered.size() * ROW_H));
			float ty = top + scroll / maxScroll() * (view - thumb);
			Shapes.rect(g, x + w - 2.5f, ty, 2.5f, thumb, 1.25f, Shapes.fade(ACCENT, 0.7f));
		}
	}

	private static void check(GuiGraphics g, float cx, float cy, boolean on) {
		if (on) {
			Shapes.circle(g, cx, cy, 5, ACCENT);
			Shapes.circle(g, cx, cy, 2, 0xFFFFFFFF);
		} else {
			Shapes.ring(g, cx, cy, 5, 1, 0xFF4A5265);
		}
	}

	private void button(GuiGraphics g, int x, int w, String label, int color, int textColor, boolean hover) {
		Shapes.rect(g, x, buttonY(), w, BUTTON_H, 6, hover ? Shapes.mix(color, 0xFFFFFFFF, 0.18f) : color);
		g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, buttonY() + 5, textColor, false);
	}

	private String clip(String s, int width) {
		if (this.font.width(s) <= width) {
			return s;
		}
		return this.font.plainSubstrByWidth(s, Math.max(0, width - this.font.width("..."))) + "...";
	}

	// ---- Input ----

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dblClick) {
		if (super.mouseClicked(e, dblClick)) {
			return true;
		}
		if (e.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			return false;
		}
		if (overDone(e.x(), e.y())) {
			click(1.0f);
			this.onClose();
			return true;
		}
		if (overClear(e.x(), e.y())) {
			click(0.9f);
			BlockEsp.clearSelection();
			BlockEsp.save();
			return true;
		}
		int row = rowAt(e.x(), e.y());
		if (row < 0) {
			return false;
		}
		Block block = filtered.get(row).block();
		BlockEsp.toggleBlock(block);
		BlockEsp.save();
		click(BlockEsp.isSelected(block) ? 1.25f : 0.9f);
		return true;
	}

	private void click(float pitch) {
		this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget - (int) Math.round(scrollY * ROW_H * 2)));
		return true;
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
		this.minecraft.setScreen(parent);
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}
}
