package com.terribleclient.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * In-menu keybind editor. Lists every module hotkey; click one, then press a
 * keyboard key or mouse button to bind it. Backspace/Delete clears a binding,
 * Esc cancels capture (or closes when not capturing). Changes are saved to
 * options.txt through Options.save(). Menu key (Right Shift) is not listed.
 */
public class KeybindScreen extends Screen {
	private static final int ACCENT = 0xFF8B9DFF;
	private static final int PANEL_TOP = 0xFF1A1D27;
	private static final int PANEL_BOTTOM = 0xFF12141B;
	private static final int CARD = 0xFF20242F;
	private static final int CARD_HOVER = 0xFF2A3142;
	private static final int TRACK = 0xFF363C4C;
	private static final int TEXT = 0xFFF2F4F8;
	private static final int MUTED = 0xFF98A1B3;
	private static final int PAD = 12;
	private static final int ROW_H = 22;

	private final Screen parent;
	private final List<KeyMapping> bindings = new ArrayList<>();
	private KeyMapping capturing;
	private int firstRow;
	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;

	public KeybindScreen(Screen parent) {
		super(Component.literal("Keybind editor"));
		this.parent = parent;
	}

	private static List<KeyMapping> allKeys() {
		List<KeyMapping> all = new ArrayList<>();
		all.addAll(TerribleClientClient.moduleKeys());
		all.addAll(DetectorClient.moduleKeys());
		return all;
	}

	public static int boundCount() {
		int count = 0;
		for (KeyMapping key : allKeys()) {
			if (key != null && !key.isUnbound()) {
				count++;
			}
		}
		return count;
	}

	@Override
	protected void init() {
		super.init();
		bindings.clear();
		bindings.addAll(allKeys());
		panelW = Math.min(430, this.width - 16);
		panelH = Math.min(340, this.height - 16);
		panelX = (this.width - panelW) / 2;
		panelY = (this.height - panelH) / 2;
		clampFirstRow();
	}

	private int listTop() {
		return panelY + 46;
	}

	private int listBottom() {
		return panelY + panelH - 24;
	}

	private int maxRows() {
		return Math.max(1, (listBottom() - listTop()) / ROW_H);
	}

	private void clampFirstRow() {
		int maxFirst = Math.max(0, bindings.size() - maxRows());
		firstRow = Math.max(0, Math.min(maxFirst, firstRow));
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

		g.drawString(this.font, "Keybind editor", panelX + PAD + 2, panelY + 12, TEXT, false);
		g.drawString(this.font, "Click a module, then press a key or mouse button. Backspace clears.",
				panelX + PAD + 2, panelY + 25, MUTED, false);

		int top = listTop();
		int bottom = listBottom();
		int rows = maxRows();
		clampFirstRow();
		g.enableScissor(panelX + 4, top, panelX + panelW - 4, bottom);
		for (int i = 0; i < rows; i++) {
			int idx = firstRow + i;
			if (idx >= bindings.size()) {
				break;
			}
			KeyMapping mapping = bindings.get(idx);
			int y = top + i * ROW_H;
			boolean isCapturing = mapping == capturing;
			boolean rowHover = mouseX >= panelX + PAD && mouseX < panelX + panelW - PAD
					&& mouseY >= y && mouseY < y + ROW_H - 3 && mouseY >= top && mouseY < bottom;
			Shapes.rect(g, panelX + PAD, y, panelW - PAD * 2, ROW_H - 4, 6,
					isCapturing ? Shapes.mix(CARD, ACCENT, 0.3f) : rowHover ? CARD_HOVER : CARD);
			if (isCapturing) {
				Shapes.outline(g, panelX + PAD, y, panelW - PAD * 2, ROW_H - 4, 6, 1.0f, ACCENT);
			}
			String name = Component.translatable(mapping.getName()).getString();
			String keyText = isCapturing ? "Press a key..." : mapping.isUnbound() ? "Not bound"
					: mapping.getTranslatedKeyMessage().getString();
			int keyW = this.font.width(keyText);
			int keyX = panelX + panelW - PAD - 8 - keyW;
			String label = this.font.plainSubstrByWidth(name, Math.max(10, keyX - (panelX + PAD + 8) - 8));
			g.drawString(this.font, label, panelX + PAD + 8, y + 6, TEXT, false);
			g.drawString(this.font, keyText, keyX, y + 6,
					isCapturing ? ACCENT : mapping.isUnbound() ? MUTED : TEXT, false);
		}
		g.disableScissor();

		if (bindings.size() > rows) {
			int viewH = bottom - top;
			int thumbH = Math.max(14, (int) ((double) viewH * rows / bindings.size()));
			int maxFirst = bindings.size() - rows;
			int thumbY = top + (int) ((double) (viewH - thumbH) * firstRow / maxFirst);
			Shapes.rect(g, panelX + panelW - 8, top, 3, viewH, 1.5f, TRACK);
			Shapes.rect(g, panelX + panelW - 8, thumbY, 3, thumbH, 1.5f, ACCENT);
		}

		g.drawString(this.font, "Esc to go back", panelX + PAD + 2, panelY + panelH - 15,
				Shapes.fade(MUTED, 0.75f), false);
		g.drawString(this.font, boundCount() + " of " + bindings.size() + " modules bound",
				panelX + panelW - PAD - 2 - this.font.width(boundCount() + " of " + bindings.size() + " modules bound"),
				panelY + panelH - 15, MUTED, false);
		super.render(g, mouseX, mouseY, partialTick);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dblClick) {
		if (capturing != null) {
			if (e.button() >= 0) {
				capturing.setKey(InputConstants.Type.MOUSE.getOrCreate(e.button()));
				KeyMapping.resetMapping();
				this.minecraft.options.save();
				capturing = null;
			}
			return true;
		}
		if (super.mouseClicked(e, dblClick)) {
			return true;
		}
		if (e.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			return false;
		}
		double mx = e.x();
		double my = e.y();
		if (my >= listTop() && my < listBottom()
				&& mx >= panelX + PAD && mx < panelX + panelW - PAD) {
			int idx = firstRow + (int) ((my - listTop()) / ROW_H);
			if (idx >= 0 && idx < bindings.size()) {
				capturing = bindings.get(idx);
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseY >= listTop() && mouseY <= listBottom()) {
			int maxFirst = Math.max(0, bindings.size() - maxRows());
			firstRow = Math.max(0, Math.min(maxFirst, firstRow - (int) Math.signum(scrollY)));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (capturing != null) {
			if (e.key() == GLFW.GLFW_KEY_ESCAPE) {
				capturing = null;
				return true;
			}
			InputConstants.Key key;
			if (e.key() == GLFW.GLFW_KEY_BACKSPACE || e.key() == GLFW.GLFW_KEY_DELETE) {
				key = InputConstants.UNKNOWN;
			} else {
				key = InputConstants.Type.KEYSYM.getOrCreate(e.key());
			}
			capturing.setKey(key);
			// setKey only updates the field; rebuild KeyMapping.MAP so clicks reach this binding.
			KeyMapping.resetMapping();
			this.minecraft.options.save();
			capturing = null;
			return true;
		}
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
}
