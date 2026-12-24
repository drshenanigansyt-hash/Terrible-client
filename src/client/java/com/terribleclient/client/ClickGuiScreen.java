package com.terribleclient.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Right Shift menu: toggles, sliders and colour pickers for every feature. */
public class ClickGuiScreen extends Screen {
	private static final int ACCENT = 0xFF3FA9F5;
	private static final int PANEL_BG = 0xFF14161C;
	private static final int TITLE_BG = 0xFF1E222E;
	private static final int ROW_HOVER = 0xFF232936;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int MUTED = 0xFF9AA3B2;
	private static final int ON = 0xFF46E646;
	private static final int OFF = 0xFFFF5050;

	private enum Kind {
		HEADER, TOGGLE, SLIDER, COLOR
	}

	private static final class Row {
		final Kind kind;
		final String label;
		String section = "Player ESP";
		final BooleanSupplier boolGet;
		final Consumer<Boolean> boolSet;
		final DoubleSupplier numGet;
		final DoubleConsumer numSet;
		final double min;
		final double max;
		final String suffix;
		final IntSupplier colorGet;
		final Consumer<Integer> colorSet;

		private Row(Kind kind, String label,
					BooleanSupplier boolGet, Consumer<Boolean> boolSet,
					DoubleSupplier numGet, DoubleConsumer numSet, double min, double max, String suffix,
					IntSupplier colorGet, Consumer<Integer> colorSet) {
			this.kind = kind;
			this.label = label;
			this.boolGet = boolGet;
			this.boolSet = boolSet;
			this.numGet = numGet;
			this.numSet = numSet;
			this.min = min;
			this.max = max;
			this.suffix = suffix;
			this.colorGet = colorGet;
			this.colorSet = colorSet;
		}

		static Row header(String label) {
			return new Row(Kind.HEADER, label, null, null, null, null, 0, 0, "", null, null);
		}

		static Row toggle(String label, BooleanSupplier get, Consumer<Boolean> set) {
			return new Row(Kind.TOGGLE, label, get, set, null, null, 0, 0, "", null, null);
		}

		static Row slider(String label, DoubleSupplier get, DoubleConsumer set,
						  double min, double max, String suffix) {
			return new Row(Kind.SLIDER, label, null, null, get, set, min, max, suffix, null, null);
		}

		static Row color(String label, IntSupplier get, Consumer<Integer> set) {
			return new Row(Kind.COLOR, label, null, null, null, null, 0, 0, "", get, set);
		}

		int height() {
			return switch (kind) {
				case HEADER -> 20;
				case SLIDER -> 24;
				default -> 18;
			};
		}
	}

	private record Placed(Row row, int y) {
	}

	private static final String[] TABS = {"Player ESP", "Containers", "Base Finder", "Freecam"};
	private String activeTab = "Player ESP";

	private final List<Row> rows = buildRows();

	private List<Row> visibleRows() {
		List<Row> out = new ArrayList<>();
		for (Row row : rows) {
			if (row.section.equals(activeTab)) {
				out.add(row);
			}
		}
		return out;
	}

	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private boolean placed;
	private int scrollOffset;
	private boolean draggingPanel;
	private Row activeSlider;

	public ClickGuiScreen() {
		super(Component.literal("TerribleClient Menu"));
	}

	private static List<Row> buildRows() {
		List<Row> r = new ArrayList<>();
		r.add(Row.header("Player ESP"));
		r.add(Row.toggle("Enabled", () -> Settings.playerEsp, v -> Settings.playerEsp = v));
		r.add(Row.toggle("Boxes", () -> Settings.playerBox, v -> Settings.playerBox = v));
		r.add(Row.toggle("Filled box", () -> Settings.playerFill, v -> Settings.playerFill = v));
		r.add(Row.toggle("Tracers", () -> Settings.playerTracers, v -> Settings.playerTracers = v));
		r.add(Row.toggle("Glow (through walls)", () -> Settings.playerGlow, v -> Settings.playerGlow = v));
		r.add(Row.toggle("Name tags", () -> Settings.playerNames, v -> Settings.playerNames = v));
		r.add(Row.toggle("Distance colours", () -> Settings.playerDistanceColors,
				v -> Settings.playerDistanceColors = v));
		r.add(Row.toggle("Through walls (underground)", () -> Settings.playerThroughWalls,
				v -> Settings.playerThroughWalls = v));
		r.add(Row.slider("Range", () -> Settings.playerRange, v -> Settings.playerRange = v,
				16, 256, "m"));
		r.add(Row.color("Colour (when distance colours off)",
				() -> Settings.playerColor, v -> Settings.playerColor = v));

		r.add(Row.header("Container ESP"));
		r.add(Row.toggle("Enabled", () -> Settings.containerEsp, v -> Settings.containerEsp = v));
		r.add(Row.toggle("Boxes", () -> Settings.containerBox, v -> Settings.containerBox = v));
		r.add(Row.toggle("Tracers", () -> Settings.containerTracers,
				v -> Settings.containerTracers = v));
		r.add(Row.toggle("Through walls (underground)", () -> Settings.containerThroughWalls,
				v -> Settings.containerThroughWalls = v));
		r.add(Row.slider("Range", () -> Settings.containerRange, v -> Settings.containerRange = v,
				8, 256, "m"));
		r.add(Row.color("Colour", () -> Settings.containerColor, v -> Settings.containerColor = v));
		r.add(Row.header("Container types"));
		r.add(Row.toggle("Chests (incl. trapped)", () -> Settings.showChests,
				v -> Settings.showChests = v));
		r.add(Row.toggle("Barrels", () -> Settings.showBarrels, v -> Settings.showBarrels = v));
		r.add(Row.toggle("Shulker boxes", () -> Settings.showShulkers,
				v -> Settings.showShulkers = v));
		r.add(Row.toggle("Ender chests", () -> Settings.showEnderChests,
				v -> Settings.showEnderChests = v));
		r.add(Row.toggle("Dispensers / droppers / crafters", () -> Settings.showDispensers,
				v -> Settings.showDispensers = v));
		r.add(Row.toggle("Hoppers", () -> Settings.showHoppers, v -> Settings.showHoppers = v));
		r.add(Row.toggle("Furnaces (incl. blast / smoker)", () -> Settings.showFurnaces,
				v -> Settings.showFurnaces = v));
		r.add(Row.toggle("Brewing stands", () -> Settings.showBrewingStands,
				v -> Settings.showBrewingStands = v));

		r.add(Row.header("Base Finder"));
		r.add(Row.toggle("Enabled", () -> Settings.baseFinder, v -> Settings.baseFinder = v));
		r.add(Row.toggle("Through walls (underground)", () -> Settings.baseThroughWalls,
				v -> Settings.baseThroughWalls = v));
		r.add(Row.slider("Range", () -> Settings.baseRange, v -> Settings.baseRange = v,
				32, 256, "m"));
		r.add(Row.slider("Min blocks in cluster", () -> Settings.baseMinBlocks,
				v -> Settings.baseMinBlocks = v, 2, 30, ""));
		r.add(Row.color("Colour", () -> Settings.baseColor, v -> Settings.baseColor = v));

		r.add(Row.header("Freecam"));
		r.add(Row.toggle("Enabled (F8)", () -> Settings.freecam,
				v -> Freecam.setActive(Minecraft.getInstance(), v)));
		r.add(Row.slider("Speed", () -> Settings.freecamSpeed, v -> Settings.freecamSpeed = v,
				5, 120, "m/s"));

		// Assign rows to tabs based on their section header
		String section = "Player ESP";
		for (Row row : r) {
			if (row.kind == Kind.HEADER) {
				switch (row.label) {
					case "Player ESP" -> section = "Player ESP";
					case "Container ESP", "Container types" -> section = "Containers";
					case "Base Finder" -> section = "Base Finder";
					case "Freecam" -> section = "Freecam";
					default -> {
					}
				}
			}
			row.section = section;
		}
		return r;
	}

	@Override
	protected void init() {
		super.init();
		panelW = Math.min(420, this.width - 16);
		panelH = Math.min(330, this.height - 16);
		if (!placed) {
			panelX = (this.width - panelW) / 2;
			panelY = (this.height - panelH) / 2;
			placed = true;
		}
		panelX = clamp(panelX, 4, Math.max(4, this.width - panelW - 4));
		panelY = clamp(panelY, 4, Math.max(4, this.height - panelH - 4));
		scrollOffset = clamp(scrollOffset, 0, maxScroll());
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private int contentTop() {
		return panelY + 46;
	}

	private List<Row> visible() {
		return visibleRows();
	}

	private int contentBottom() {
		return panelY + panelH - 18;
	}

	private int contentHeight() {
		int h = 0;
		for (Row row : visible()) {
			h += row.height() + 2;
		}
		return h;
	}

	private int maxScroll() {
		return Math.max(0, contentHeight() - (contentBottom() - contentTop()));
	}

	private List<Placed> layout() {
		List<Row> vis = visible();
		List<Placed> out = new ArrayList<>(vis.size());
		int y = contentTop() - scrollOffset;
		for (Row row : vis) {
			out.add(new Placed(row, y));
			y += row.height() + 2;
		}
		return out;
	}

	private int sliderTrackX() {
		return panelX + 12;
	}

	private int sliderTrackW() {
		return panelW - 70;
	}

	private void applySlider(Row row, double mouseX) {
		double t = (mouseX - sliderTrackX()) / (double) sliderTrackW();
		t = Math.max(0.0, Math.min(1.0, t));
		double v = row.min + t * (row.max - row.min);
		// No save here: mouseReleased/removed() persist once per drag, not per event
		row.numSet.accept(Math.round(v));
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, this.width, this.height, 0xB0000000);

		// Panel + border + title bar
		g.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, ACCENT);
		g.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG);
		g.fill(panelX, panelY, panelX + panelW, panelY + 22, TITLE_BG);
		g.drawCenteredString(this.font, "Terrible Client", panelX + panelW / 2, panelY + 7, TEXT);

		// Tabs
		int tabY = panelY + 22;
		int tabW = panelW / TABS.length;
		for (int i = 0; i < TABS.length; i++) {
			int tx = panelX + i * tabW;
			int tw = i == TABS.length - 1 ? panelX + panelW - tx : tabW;
			boolean selected = TABS[i].equals(activeTab);
			boolean hover = mouseX >= tx && mouseX < tx + tw && mouseY >= tabY && mouseY < tabY + 22;
			g.fill(tx, tabY, tx + tw, tabY + 22, selected ? 0xFF2A4A6B : hover ? ROW_HOVER : PANEL_BG);
			if (selected) {
				g.fill(tx, tabY + 20, tx + tw, tabY + 22, ACCENT);
			}
			g.drawCenteredString(this.font, TABS[i], tx + tw / 2, tabY + 7, selected ? TEXT : MUTED);
		}
		g.fill(panelX, tabY + 22, panelX + panelW, tabY + 24, 0xFF2A3040);

		int cTop = contentTop();
		int cBottom = contentBottom();
		g.enableScissor(panelX + 4, cTop, panelX + panelW - 4, cBottom);
		for (Placed p : layout()) {
			Row row = p.row();
			int y = p.y();
			if (y + row.height() < cTop || y > cBottom) {
				continue;
			}
			int x = panelX + 10;
			int w = panelW - 20;
			boolean hover = mouseX >= panelX + 4 && mouseX <= panelX + panelW - 4
					&& mouseY >= y && mouseY < y + row.height()
					&& mouseY >= cTop && mouseY < cBottom;
			if (hover && row.kind != Kind.HEADER) {
				g.fill(panelX + 4, y, panelX + panelW - 4, y + row.height(), ROW_HOVER);
			}
			switch (row.kind) {
				case HEADER -> g.drawString(this.font, row.label, x, y + 6, ACCENT, false);
				case TOGGLE -> {
					g.drawString(this.font, row.label, x, y + 5, TEXT, false);
					boolean on = row.boolGet.getAsBoolean();
					String state = on ? "ON" : "OFF";
					// Switch-style pill on the right, state text left of it
					int pillW = 26;
					int pillH = 12;
					int px = panelX + panelW - 10 - pillW;
					int py = y + (row.height() - pillH) / 2;
					g.fill(px, py, px + pillW, py + pillH, on ? ON : 0xFF3A4256);
					int knob = 8;
					int kx = on ? px + pillW - knob - 2 : px + 2;
					g.fill(kx, py + 2, kx + knob, py + pillH - 2, TEXT);
					g.drawString(this.font, state, px - this.font.width(state) - 6, y + 5,
							on ? ON : OFF, false);
				}
				case SLIDER -> {
					double val = row.numGet.getAsDouble();
					g.drawString(this.font, row.label, x, y + 1, TEXT, false);
					String valText = (int) val + row.suffix;
					int vw = this.font.width(valText);
					g.drawString(this.font, valText, panelX + panelW - 10 - vw, y + 1, TEXT, false);
					int tx = sliderTrackX();
					int tw = sliderTrackW();
					int ty = y + 15;
					g.fill(tx, ty, tx + tw, ty + 4, 0xFF333A4A);
					double t = (val - row.min) / (row.max - row.min);
					int fillW = (int) (tw * Math.max(0.0, Math.min(1.0, t)));
					g.fill(tx, ty, tx + fillW, ty + 4, ACCENT);
					g.fill(tx + fillW - 2, ty - 2, tx + fillW + 3, ty + 6, TEXT);
				}
				case COLOR -> {
					int rgb = row.colorGet.getAsInt();
					g.drawString(this.font, row.label, x, y + 5, TEXT, false);
					String name = Settings.paletteName(rgb);
					int nw = this.font.width(name);
					int sw = 26;
					int sx = panelX + panelW - 10 - sw;
					g.drawString(this.font, name, sx - nw - 6, y + 5, MUTED, false);
					g.fill(sx, y + 3, sx + sw, y + row.height() - 3, 0xFFFFFFFF);
					g.fill(sx + 1, y + 4, sx + sw - 1, y + row.height() - 4, 0xFF000000 | rgb);
				}
			}
		}
		g.disableScissor();

		// Scrollbar
		if (maxScroll() > 0) {
			int viewH = cBottom - cTop;
			int thumbH = Math.max(16, (int) ((double) viewH * viewH / contentHeight()));
			int thumbY = cTop + (int) ((double) scrollOffset / maxScroll() * (viewH - thumbH));
			g.fill(panelX + panelW - 6, cTop, panelX + panelW - 2, cBottom, 0xFF2A3040);
			g.fill(panelX + panelW - 6, thumbY, panelX + panelW - 2, thumbY + thumbH, ACCENT);
		}

		g.drawCenteredString(this.font, "Right Shift / Esc to close  -  scroll to browse  -  drag title bar",
				panelX + panelW / 2, panelY + panelH - 12, MUTED);

		super.render(g, mouseX, mouseY, partialTick);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dblClick) {
		double mx = e.x();
		double my = e.y();
		if (e.button() == 0 && mx >= panelX && mx <= panelX + panelW
				&& my >= panelY && my < panelY + 22) {
			draggingPanel = true;
			return true;
		}
		// Tab clicks
		if (mx >= panelX && mx <= panelX + panelW && my >= panelY + 22 && my < panelY + 44) {
			int tabW = Math.max(1, panelW / TABS.length);
			int idx = Math.min(TABS.length - 1, Math.max(0, (int) ((mx - panelX) / tabW)));
			if (!TABS[idx].equals(activeTab)) {
				activeTab = TABS[idx];
				scrollOffset = 0;
			}
			return true;
		}
		if (my < contentTop() || my > contentBottom()) {
			return false;
		}
		for (Placed p : layout()) {
			Row row = p.row();
			if (my < p.y() || my >= p.y() + row.height()) {
				continue;
			}
			switch (row.kind) {
				case TOGGLE -> {
					row.boolSet.accept(!row.boolGet.getAsBoolean());
					Settings.save();
					return true;
				}
				case SLIDER -> {
					activeSlider = row;
					applySlider(row, mx);
					return true;
				}
				case COLOR -> {
					int dir = e.button() == 1 ? -1 : 1;
					row.colorSet.accept(Settings.cycleColor(row.colorGet.getAsInt(), dir));
					Settings.save();
					return true;
				}
				default -> {
					return false;
				}
			}
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dragX, double dragY) {
		if (draggingPanel) {
			panelX = clamp(panelX + (int) dragX, 4, Math.max(4, this.width - panelW - 4));
			panelY = clamp(panelY + (int) dragY, 4, Math.max(4, this.height - panelH - 4));
			return true;
		}
		if (activeSlider != null) {
			applySlider(activeSlider, e.x());
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		if (draggingPanel || activeSlider != null) {
			draggingPanel = false;
			activeSlider = null;
			Settings.save();
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scrollOffset = clamp(scrollOffset - (int) (scrollY * 12), 0, maxScroll());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == GLFW.GLFW_KEY_ESCAPE) {
			this.onClose();
			return true;
		}
		// Right Shift closing is handled by the tick keybind drain in
		// TerribleClientClient to avoid a double-toggle.
		return e.key() == GLFW.GLFW_KEY_RIGHT_SHIFT || super.keyPressed(e);
	}

	@Override
	public void onClose() {
		Settings.save();
		super.onClose();
	}

	@Override
	public void removed() {
		Settings.save();
		super.removed();
	}

	private static int clamp(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
