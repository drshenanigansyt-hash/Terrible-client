package com.terribleclient.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Config profile manager opened from the Right Shift menu. Profiles save every
 * module's settings (main settings, Block ESP, Spawner/Structure/Entity configs)
 * under config/terribleclient-profiles/&lt;name&gt; and can be loaded/deleted live.
 */
public class ProfilesScreen extends Screen {
	private static final int ACCENT = 0xFF8B9DFF;
	private static final int PANEL_TOP = 0xFF1A1D27;
	private static final int PANEL_BOTTOM = 0xFF12141B;
	private static final int CARD = 0xFF20242F;
	private static final int CARD_HOVER = 0xFF2A3142;
	private static final int TRACK = 0xFF363C4C;
	private static final int TEXT = 0xFFF2F4F8;
	private static final int MUTED = 0xFF98A1B3;
	private static final int PAD = 12;
	private static final int ROW_H = 24;

	private final Screen parent;
	private final List<String> names = new ArrayList<>();
	private EditBox nameField;
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int firstRow;
	private String status = "Save the current settings as a profile, or load one below.";

	public ProfilesScreen(Screen parent) {
		super(Component.literal("Config profiles"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		super.init();
		panelW = Math.min(430, this.width - 16);
		panelH = Math.min(290, this.height - 16);
		panelX = (this.width - panelW) / 2;
		panelY = (this.height - panelH) / 2;
		nameField = new EditBox(this.font, fieldX() + 8, fieldY() + 5, fieldW() - 16, 12,
				Component.literal("Profile name"));
		nameField.setBordered(false);
		nameField.setMaxLength(32);
		nameField.setTextColor(TEXT);
		nameField.setTextShadow(false);
		addRenderableWidget(nameField);
		setInitialFocus(nameField);
		refresh();
	}

	private int fieldX() {
		return panelX + PAD;
	}

	private int fieldY() {
		return panelY + 42;
	}

	private int fieldW() {
		return panelW - PAD * 2 - 90;
	}

	private int saveX() {
		return panelX + panelW - PAD - 82;
	}

	private int saveY() {
		return panelY + 40;
	}

	private int listTop() {
		return panelY + 84;
	}

	private int listBottom() {
		return panelY + panelH - 34;
	}

	private int maxRows() {
		return Math.max(1, (listBottom() - listTop()) / ROW_H);
	}

	private int loadX() {
		return panelX + panelW - PAD - 44 - 4 - 44;
	}

	private int deleteX() {
		return panelX + panelW - PAD - 44;
	}

	private int rowButtonY(int rowY) {
		return rowY + 3;
	}

	private void refresh() {
		names.clear();
		names.addAll(Profiles.list());
		int maxFirst = Math.max(0, names.size() - maxRows());
		firstRow = Math.max(0, Math.min(maxFirst, firstRow));
	}

	private void saveProfile() {
		String name = Profiles.cleanName(nameField.getValue());
		if (name.isEmpty()) {
			status = "Type a profile name first (letters, numbers, _ -).";
			return;
		}
		if (Profiles.saveCurrent(name)) {
			status = "Saved current settings to '" + name + "'.";
			nameField.setValue("");
			refresh();
		} else {
			status = "Could not save profile '" + name + "'.";
		}
	}

	private void loadProfile(String name) {
		if (Profiles.load(name)) {
			status = "Loaded profile '" + name + "'.";
		} else {
			status = "Could not load profile '" + name + "'.";
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, this.width, this.height, 0xB0000000);
		Shapes.glow(g, panelX, panelY + 4, panelW, panelH, 12, 24, 0x80000000);
		Shapes.glow(g, panelX, panelY, panelW, panelH, 12, 12, Shapes.fade(ACCENT, 0.15f));
		Shapes.gradient(g, panelX, panelY, panelW, panelH, 12, PANEL_TOP, PANEL_BOTTOM, false);
		Shapes.outline(g, panelX, panelY, panelW, panelH, 12, 0.75f, 0x24FFFFFF);

		g.drawString(this.font, "Config profiles", panelX + PAD + 2, panelY + 12, TEXT, false);
		g.drawString(this.font, "Save every setting/selection and switch between presets", panelX + PAD + 2,
				panelY + 25, MUTED, false);

		// Name field background + hint
		Shapes.rect(g, fieldX(), fieldY(), fieldW(), 20, 6, TRACK);
		if (nameField != null && nameField.getValue().isEmpty()) {
			g.drawString(this.font, "New profile name...", fieldX() + 8, fieldY() + 6, MUTED, false);
		}
		boolean saveHover = inside(mouseX, mouseY, saveX(), saveY(), 82, 20);
		drawButton(g, saveX(), saveY(), 82, 20, "Save current", saveHover, true);

		g.drawString(this.font, "Saved profiles", panelX + PAD + 2, panelY + 70,
				Shapes.mix(MUTED, ACCENT, 0.55f), false);

		int top = listTop();
		int bottom = listBottom();
		int rows = maxRows();
		int maxFirst = Math.max(0, names.size() - rows);
		firstRow = Math.max(0, Math.min(maxFirst, firstRow));
		g.enableScissor(panelX + 4, top, panelX + panelW - 4, bottom);
		if (names.isEmpty()) {
			g.drawString(this.font, "No saved profiles yet - type a name above and press Save current.",
					panelX + PAD + 2, top + 6, MUTED, false);
		}
		for (int i = 0; i < rows; i++) {
			int idx = firstRow + i;
			if (idx >= names.size()) {
				break;
			}
			String name = names.get(idx);
			int y = top + i * ROW_H;
			boolean rowHover = mouseX >= panelX + PAD && mouseX < panelX + panelW - PAD
					&& mouseY >= y && mouseY < y + ROW_H - 3 && mouseY >= top && mouseY < bottom;
			Shapes.rect(g, panelX + PAD, y, panelW - PAD * 2, ROW_H - 4, 6, rowHover ? CARD_HOVER : CARD);
			String clipped = this.font.plainSubstrByWidth(name, loadX() - (panelX + PAD) - 12);
			g.drawString(this.font, clipped, panelX + PAD + 7, y + 6, TEXT, false);
			boolean loadHover = inside(mouseX, mouseY, loadX(), rowButtonY(y), 44, 16);
			boolean delHover = inside(mouseX, mouseY, deleteX(), rowButtonY(y), 44, 16);
			drawButton(g, loadX(), rowButtonY(y), 44, 16, "Load", loadHover, false);
			drawButton(g, deleteX(), rowButtonY(y), 44, 16, "Delete", delHover, false);
		}
		g.disableScissor();

		if (names.size() > rows) {
			int viewH = bottom - top;
			int thumbH = Math.max(14, (int) ((double) viewH * rows / names.size()));
			int thumbY = top + (int) ((double) (viewH - thumbH) * firstRow / (names.size() - rows));
			Shapes.rect(g, panelX + panelW - 8, top, 3, viewH, 1.5f, TRACK);
			Shapes.rect(g, panelX + panelW - 8, thumbY, 3, thumbH, 1.5f, ACCENT);
		}

		g.drawString(this.font, status, panelX + PAD + 2, panelY + panelH - 27, MUTED, false);
		g.drawString(this.font, "Esc to go back", panelX + PAD + 2, panelY + panelH - 15,
				Shapes.fade(MUTED, 0.75f), false);
		super.render(g, mouseX, mouseY, partialTick);
	}

	private void drawButton(GuiGraphics g, int x, int y, int w, int h, String label, boolean hover, boolean primary) {
		int bg = primary ? Shapes.mix(CARD, ACCENT, hover ? 0.35f : 0.2f)
				: Shapes.mix(CARD, ACCENT, hover ? 0.28f : 0.08f);
		Shapes.rect(g, x, y, w, h, 5, bg);
		Shapes.outline(g, x, y, w, h, 5, 0.5f, Shapes.fade(ACCENT, hover ? 0.7f : 0.35f));
		g.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, TEXT);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dblClick) {
		if (super.mouseClicked(e, dblClick)) {
			return true;
		}
		if (e.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			return false;
		}
		double mx = e.x();
		double my = e.y();
		if (inside(mx, my, saveX(), saveY(), 82, 20)) {
			saveProfile();
			return true;
		}
		if (my >= listTop() && my < listBottom() && mx >= panelX + PAD && mx < panelX + panelW - PAD) {
			int idx = firstRow + (int) ((my - listTop()) / ROW_H);
			if (idx < 0 || idx >= names.size()) {
				return false;
			}
			String name = names.get(idx);
			int y = listTop() + (idx - firstRow) * ROW_H;
			if (inside(mx, my, deleteX(), rowButtonY(y), 44, 16)) {
				if (Profiles.delete(name)) {
					status = "Deleted profile '" + name + "'.";
					refresh();
				} else {
					status = "Could not delete profile '" + name + "'.";
				}
				return true;
			}
			loadProfile(name);
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseY >= listTop() && mouseY <= listBottom()) {
			int maxFirst = Math.max(0, names.size() - maxRows());
			firstRow = Math.max(0, Math.min(maxFirst, firstRow - (int) Math.signum(scrollY)));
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
		this.minecraft.setScreen(parent);
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}
}
