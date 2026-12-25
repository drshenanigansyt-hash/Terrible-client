package com.terribleclient.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.sounds.SoundEvents;

import com.terribleclient.TerribleClient;

/** Right Shift menu: toggles, sliders and colour pickers for every feature. */
public class ClickGuiScreen extends Screen {
	private static final int PANEL_TOP = 0xFF1A1D27;
	private static final int PANEL_BOTTOM = 0xFF12141B;
	private static final int SIDEBAR = 0x40000000;
	private static final int CARD = 0xFF20242F;
	private static final int LINE = 0x14FFFFFF;
	private static final int TRACK = 0xFF363C4C;
	private static final int TEXT = 0xFFF2F4F8;
	private static final int MUTED = 0xFF98A1B3;

	private static final int HERO_H = 50;
	// Model textures hold 16 views of one model, turning from left to right, in a 4x4 grid
	private static final int MODEL_VIEW = 192;
	private static final int MODEL_REST = 12;
	private static final int NAV_TOP = 42;
	private static final int NAV_H = 22;
	private static final int CATEGORY_H = 16;
	private static final int PAD = 10;
	private static final int SWITCH_W = 26;
	private static final int SWITCH_H = 14;
	private static final int SWATCH_STEP = 17;

	private enum Kind {
		HEADER, TOGGLE, SLIDER, COLOR, BUTTON
	}

	private enum Icon {
		PLAYER("scout"), ENTITY("creature"), CHEST("vault"), RADAR("relay"), CAMERA("orbit"),
		BLOCKS("prism"), ITEM("loot"), SIGN("signpost"), SPAWNER("cage"), STRUCTURE("temple"), SETTINGS("console"),
		TRAIL;

		/** 3D model shown at the top of the page, or null. */
		final Identifier model;

		Icon() {
			this.model = null;
		}

		Icon(String model) {
			this.model = TerribleClient.id("textures/gui/" + model + ".png");
		}
	}

	/** Sidebar groups. Pages must be listed in this order in buildTabs(). */
	private enum Category {
		PLAYERS("Players"), WORLD("World"), BASE_HUNTING("Base hunting"), CLIENT("Client");

		final String label;

		Category(String label) {
			this.label = label;
		}
	}

	private static final class Row {
		final Kind kind;
		final String label;
		BooleanSupplier boolGet;
		Consumer<Boolean> boolSet;
		DoubleSupplier numGet;
		DoubleConsumer numSet;
		double min;
		double max;
		String suffix = "";
		IntSupplier colorGet;
		Consumer<Integer> colorSet;
		Runnable action;
		Supplier<String> value;
		// Animation state: displayed value (0..1) and hover highlight (0..1)
		float shown;
		float hover;

		private Row(Kind kind, String label) {
			this.kind = kind;
			this.label = label;
		}

		static Row header(String label) {
			return new Row(Kind.HEADER, label);
		}

		static Row toggle(String label, BooleanSupplier get, Consumer<Boolean> set) {
			Row r = new Row(Kind.TOGGLE, label);
			r.boolGet = get;
			r.boolSet = set;
			r.shown = r.target();
			return r;
		}

		static Row slider(String label, DoubleSupplier get, DoubleConsumer set,
						  double min, double max, String suffix) {
			Row r = new Row(Kind.SLIDER, label);
			r.numGet = get;
			r.numSet = set;
			r.min = min;
			r.max = max;
			r.suffix = suffix;
			r.shown = r.target();
			return r;
		}

		static Row color(String label, IntSupplier get, Consumer<Integer> set) {
			Row r = new Row(Kind.COLOR, label);
			r.colorGet = get;
			r.colorSet = set;
			return r;
		}

		static Row button(String label, Supplier<String> value, Runnable action) {
			Row r = new Row(Kind.BUTTON, label);
			r.value = value;
			r.action = action;
			return r;
		}

		float target() {
			return switch (kind) {
				case TOGGLE -> boolGet.getAsBoolean() ? 1f : 0f;
				case SLIDER -> (float) Math.max(0, Math.min(1, (numGet.getAsDouble() - min) / (max - min)));
				default -> 0f;
			};
		}

		int height() {
			return switch (kind) {
				case HEADER -> 20;
				case TOGGLE -> 23;
				case SLIDER -> 32;
				case COLOR -> 38;
				case BUTTON -> 26;
			};
		}
	}

	/** One sidebar page: a master switch plus its option rows. */
	private static final class Tab {
		final Category category;
		final String name;
		final String description;
		final int accent;
		final Icon icon;
		final Row master;
		final List<Row> rows;
		float hover;

		Tab(Category category, String name, String description, int accent, Icon icon, Row master, List<Row> rows) {
			this.category = category;
			this.name = name;
			this.description = description;
			this.accent = accent;
			this.icon = icon;
			this.master = master;
			this.rows = rows;
		}
	}

	/** A row and its top edge, relative to the unscrolled content area. */
	private record Placed(Row row, int y) {
	}

	private static int lastTab;

	private final List<Tab> tabs = buildTabs();
	private int active = Math.min(lastTab, tabs.size() - 1);

	private int panelX;
	private int panelY;
	private int panelW;
	private int panelH;
	private int sidebarW;
	private boolean placed;
	private boolean draggingPanel;
	private double grabX;
	private double grabY;
	private Row activeSlider;
	// True until the key press that opened the menu is released, so key repeat can't close it
	private boolean menuKeyHeld = TerribleClientClient.isMenuKeyDown();

	// Animation state
	private long lastFrame;
	private float open;
	private float page;
	private float navY = navOffset(active);
	private float navScroll;
	private int navScrollTarget;
	private float scroll;
	private float modelView = MODEL_REST;
	private int scrollTarget;
	private int accent = tabs.get(active).accent;
	/** Opacity applied to everything drawn through the helpers below. */
	private float alpha = 1f;

	public ClickGuiScreen() {
		super(Component.literal("TerribleClient Menu"));
	}

	private static List<Tab> buildTabs() {
		return List.of(
				new Tab(Category.PLAYERS, "Player ESP", "See players through walls", 0xFFFF6B6B, Icon.PLAYER,
						Row.toggle("Enabled", () -> Settings.playerEsp, v -> Settings.playerEsp = v),
						List.of(
								Row.header("Display"),
								Row.toggle("Boxes", () -> Settings.playerBox, v -> Settings.playerBox = v),
								Row.toggle("Filled box", () -> Settings.playerFill, v -> Settings.playerFill = v),
								Row.toggle("Tracers", () -> Settings.playerTracers,
										v -> Settings.playerTracers = v),
								Row.toggle("Name tags", () -> Settings.playerNames,
										v -> Settings.playerNames = v),
								Row.toggle("Health bars", () -> Settings.playerHealthBar,
										v -> Settings.playerHealthBar = v),
								Row.toggle("Held item", () -> Settings.playerItems,
										v -> Settings.playerItems = v),
								Row.toggle("Armor info", () -> Settings.playerArmor,
										v -> Settings.playerArmor = v),
								Row.toggle("Enchantments", () -> Settings.playerEnchants,
										v -> Settings.playerEnchants = v),
								Row.toggle("Facing arrows", () -> Settings.playerFacing,
										v -> Settings.playerFacing = v),
								Row.toggle("Range ring", () -> Settings.playerRangeRing,
										v -> Settings.playerRangeRing = v),
								Row.header("Visibility"),
								Row.toggle("Glow (through walls)", () -> Settings.playerGlow,
										v -> Settings.playerGlow = v),
								Row.toggle("Through walls (underground)", () -> Settings.playerThroughWalls,
										v -> Settings.playerThroughWalls = v),
								Row.slider("Range", () -> Settings.playerRange,
										v -> Settings.playerRange = v, 16, 512, "m"),
								Row.header("Colour"),
								Row.toggle("Health colours", () -> Settings.playerHealthColors,
										v -> Settings.playerHealthColors = v),
								Row.toggle("Distance colours", () -> Settings.playerDistanceColors,
										v -> Settings.playerDistanceColors = v),
								Row.color("When distance colours off", () -> Settings.playerColor,
										v -> Settings.playerColor = v))),
				new Tab(Category.PLAYERS, "Player Trails", "Remember where players were last seen", 0xFF3C78FF,
						Icon.TRAIL,
						Row.toggle("Enabled", () -> PlayerTrail.enabled, PlayerTrail::setEnabled),
						List.of(
								Row.header("Display"),
								Row.toggle("Through walls (underground)", () -> PlayerTrail.throughWalls,
										v -> PlayerTrail.throughWalls = v),
								Row.toggle("Last-seen labels", () -> PlayerTrail.labels,
										v -> PlayerTrail.labels = v),
								Row.header("Alerts"),
								Row.toggle("Seen / left alerts", () -> PlayerTrail.alerts,
										v -> PlayerTrail.alerts = v),
								Row.header("Tracking"),
								Row.slider("Record range", () -> PlayerTrail.range,
										v -> PlayerTrail.range = v, 32, 512, "m"),
								Row.slider("Trail length", () -> PlayerTrail.maxAgeSeconds,
										v -> PlayerTrail.maxAgeSeconds = v, 10, 300, "s"),
								Row.slider("Max points", () -> PlayerTrail.maxPoints,
										v -> PlayerTrail.maxPoints = (int) Math.round(v), 16, 400, ""),
								Row.header("Colour"),
								Row.color("Colour", () -> PlayerTrail.color, v -> PlayerTrail.color = v))),
				new Tab(Category.PLAYERS, "Nearby HUD", "On-screen list of nearby players", 0xFFFF6B6B, Icon.PLAYER,
						Row.toggle("Enabled", () -> PlayerHud.enabled, PlayerHud::setEnabled),
						List.of(
								Row.header("Display"),
								Row.toggle("Header", () -> PlayerHud.showHeader, v -> PlayerHud.showHeader = v),
								Row.toggle("Background", () -> PlayerHud.background, v -> PlayerHud.background = v),
								Row.toggle("Health", () -> PlayerHud.showHealth, v -> PlayerHud.showHealth = v),
								Row.toggle("Vertical offset", () -> PlayerHud.showVertical,
										v -> PlayerHud.showVertical = v),
								Row.toggle("Held item", () -> PlayerHud.showItems, v -> PlayerHud.showItems = v),
								Row.toggle("Include last seen", () -> PlayerHud.includeLastSeen,
										v -> PlayerHud.includeLastSeen = v),
								Row.color("Accent colour", () -> PlayerHud.color, v -> PlayerHud.color = v),
								Row.header("Range and size"),
								Row.slider("Range", () -> PlayerHud.range, v -> PlayerHud.range = v, 32, 512, "m"),
								Row.slider("Max rows", () -> PlayerHud.maxRows,
										v -> PlayerHud.maxRows = (int) Math.round(v), 2, 24, ""))),
				new Tab(Category.PLAYERS, "Freecam", "Fly the camera on its own", 0xFF4ADE9C, Icon.CAMERA,
						Row.toggle("Enabled", () -> Settings.freecam,
								v -> Freecam.setActive(Minecraft.getInstance(), v)),
						List.of(
								Row.header("Movement"),
								Row.slider("Speed", () -> Settings.freecamSpeed,
										v -> Settings.freecamSpeed = v, 5, 120, "m/s"))),
				new Tab(Category.PLAYERS, "Entity ESP", "Highlight mobs and creatures", 0xFFA3E635, Icon.ENTITY,
						Row.toggle("Enabled", () -> EntityEsp.enabled, EntityEsp::setEnabled),
						List.of(
								Row.header("Display"),
								Row.toggle("Boxes", () -> EntityEsp.boxes, v -> EntityEsp.boxes = v),
								Row.toggle("Tracers", () -> EntityEsp.tracers, v -> EntityEsp.tracers = v),
								Row.toggle("Name tags", () -> EntityEsp.names, v -> EntityEsp.names = v),
								Row.header("Visibility"),
								Row.toggle("Through walls (underground)", () -> EntityEsp.throughWalls,
										v -> EntityEsp.throughWalls = v),
								Row.slider("Range", () -> EntityEsp.range, v -> EntityEsp.range = v, 16, 256, "m"),
								Row.header("Colour"),
								Row.color("Colour", () -> EntityEsp.color, v -> EntityEsp.color = v))),
				new Tab(Category.WORLD, "Containers", "Highlight nearby storage", 0xFF38BDF8, Icon.CHEST,
						Row.toggle("Enabled", () -> Settings.containerEsp, v -> Settings.containerEsp = v),
						List.of(
								Row.header("Display"),
								Row.toggle("Boxes", () -> Settings.containerBox,
										v -> Settings.containerBox = v),
								Row.toggle("Tracers", () -> Settings.containerTracers,
										v -> Settings.containerTracers = v),
								Row.toggle("Through walls (underground)", () -> Settings.containerThroughWalls,
										v -> Settings.containerThroughWalls = v),
								Row.slider("Range", () -> Settings.containerRange,
										v -> Settings.containerRange = v, 8, 512, "m"),
								Row.color("Colour", () -> Settings.containerColor,
										v -> Settings.containerColor = v),
								Row.header("Container types"),
								Row.toggle("Chests (incl. trapped)", () -> Settings.showChests,
										v -> Settings.showChests = v),
								Row.toggle("Barrels", () -> Settings.showBarrels,
										v -> Settings.showBarrels = v),
								Row.toggle("Shulker boxes", () -> Settings.showShulkers,
										v -> Settings.showShulkers = v),
								Row.toggle("Ender chests", () -> Settings.showEnderChests,
										v -> Settings.showEnderChests = v),
								Row.toggle("Dispensers / droppers / crafters", () -> Settings.showDispensers,
										v -> Settings.showDispensers = v),
								Row.toggle("Hoppers", () -> Settings.showHoppers,
										v -> Settings.showHoppers = v),
								Row.toggle("Furnaces (incl. blast / smoker)", () -> Settings.showFurnaces,
										v -> Settings.showFurnaces = v),
								Row.toggle("Brewing stands", () -> Settings.showBrewingStands,
										v -> Settings.showBrewingStands = v))),
				new Tab(Category.WORLD, "Block ESP", "Highlight any block in the world", 0xFFF59E0B, Icon.BLOCKS,
						Row.toggle("Enabled", BlockEsp::isEnabled, BlockEsp::setEnabled),
						List.of(
								Row.header("Selection"),
								Row.button("Choose blocks", () -> BlockEsp.selectedCount() + " selected", () -> {
									Minecraft mc = Minecraft.getInstance();
									mc.setScreen(new BlockEspScreen(mc.screen));
								}),
								Row.header("Display"),
								Row.toggle("Through walls (underground)", BlockEsp::isThroughWalls,
										BlockEsp::setThroughWalls),
								Row.toggle("Tracers", BlockEsp::hasTracers, BlockEsp::setTracers),
								Row.slider("Range", BlockEsp::getRange, BlockEsp::setRange, 8, 256, "m"),
								Row.color("Colour", BlockEsp::getColor, BlockEsp::setColor))),
				new Tab(Category.WORLD, "Item ESP", "Highlight dropped items", 0xFFFFC857, Icon.ITEM,
						Row.toggle("Enabled", () -> Settings.itemEsp, v -> Settings.itemEsp = v),
						List.of(
								Row.header("Display"),
								Row.toggle("Boxes", () -> Settings.itemBox, v -> Settings.itemBox = v),
								Row.toggle("Tracers", () -> Settings.itemTracers, v -> Settings.itemTracers = v),
								Row.toggle("Name tags", () -> Settings.itemNames, v -> Settings.itemNames = v),
								Row.header("Visibility"),
								Row.toggle("Through walls (underground)", () -> Settings.itemThroughWalls,
										v -> Settings.itemThroughWalls = v),
								Row.slider("Range", () -> Settings.itemRange, v -> Settings.itemRange = v, 8, 256, "m"),
								Row.header("Colour"),
								Row.color("Colour", () -> Settings.itemColor, v -> Settings.itemColor = v))),
				new Tab(Category.WORLD, "Spawners", "Find mob and trial spawners", 0xFFFF8A3D, Icon.SPAWNER,
						Row.toggle("Enabled", () -> SpawnerEsp.enabled, SpawnerEsp::setEnabled),
						List.of(
								Row.header("Display"),
								Row.toggle("Boxes", () -> SpawnerEsp.boxes, v -> SpawnerEsp.boxes = v),
								Row.toggle("Tracers", () -> SpawnerEsp.tracers, v -> SpawnerEsp.tracers = v),
								Row.toggle("Name tags", () -> SpawnerEsp.names, v -> SpawnerEsp.names = v),
								Row.header("Visibility"),
								Row.toggle("Through walls (underground)", () -> SpawnerEsp.throughWalls,
										v -> SpawnerEsp.throughWalls = v),
								Row.slider("Range", () -> SpawnerEsp.range, v -> SpawnerEsp.range = v, 16, 256, "m"),
								Row.header("Colour"),
								Row.color("Colour", () -> SpawnerEsp.color, v -> SpawnerEsp.color = v))),
				new Tab(Category.WORLD, "Structures", "Find villages, cities and more", 0xFFFF6CE6, Icon.STRUCTURE,
						Row.toggle("Enabled", () -> StructureEsp.enabled, StructureEsp::setEnabled),
						List.of(
								Row.header("Display"),
								Row.toggle("Boxes", () -> StructureEsp.boxes, v -> StructureEsp.boxes = v),
								Row.toggle("Tracers", () -> StructureEsp.tracers, v -> StructureEsp.tracers = v),
								Row.toggle("Name tags", () -> StructureEsp.names, v -> StructureEsp.names = v),
								Row.header("Visibility"),
								Row.toggle("Through walls (underground)", () -> StructureEsp.throughWalls,
										v -> StructureEsp.throughWalls = v),
								Row.slider("Range", () -> StructureEsp.range, v -> StructureEsp.range = v, 2, 32, " chunks"),
								Row.header("Colour"),
								Row.color("Colour", () -> StructureEsp.color, v -> StructureEsp.color = v),
								Row.header("Structures to find"),
								Row.toggle("Ancient City", () -> StructureEsp.showAncientCity, v -> StructureEsp.showAncientCity = v),
								Row.toggle("Trial Chambers", () -> StructureEsp.showTrialChambers, v -> StructureEsp.showTrialChambers = v),
								Row.toggle("Bastion Remnant", () -> StructureEsp.showBastion, v -> StructureEsp.showBastion = v),
								Row.toggle("End City", () -> StructureEsp.showEndCity, v -> StructureEsp.showEndCity = v),
								Row.toggle("Nether Fortress", () -> StructureEsp.showNetherFortress, v -> StructureEsp.showNetherFortress = v),
								Row.toggle("Ocean Monument", () -> StructureEsp.showOceanMonument, v -> StructureEsp.showOceanMonument = v),
								Row.toggle("Desert Pyramid", () -> StructureEsp.showDesertPyramid, v -> StructureEsp.showDesertPyramid = v),
								Row.toggle("Stronghold", () -> StructureEsp.showStronghold, v -> StructureEsp.showStronghold = v),
								Row.toggle("Woodland Mansion", () -> StructureEsp.showWoodlandMansion, v -> StructureEsp.showWoodlandMansion = v),
								Row.toggle("Ruined Portal", () -> StructureEsp.showRuinedPortal, v -> StructureEsp.showRuinedPortal = v),
								Row.toggle("Village", () -> StructureEsp.showVillage, v -> StructureEsp.showVillage = v),
								Row.toggle("Trail & ocean ruins", () -> StructureEsp.showRuins, v -> StructureEsp.showRuins = v),
								Row.toggle("Trail Ruins", () -> StructureEsp.showTrailRuins, v -> StructureEsp.showTrailRuins = v),
								Row.toggle("Ocean Ruins", () -> StructureEsp.showOceanRuins, v -> StructureEsp.showOceanRuins = v),
								Row.toggle("Igloo", () -> StructureEsp.showIgloo, v -> StructureEsp.showIgloo = v),
								Row.toggle("Pillager Outpost", () -> StructureEsp.showPillagerOutpost, v -> StructureEsp.showPillagerOutpost = v),
								Row.toggle("Jungle Temple", () -> StructureEsp.showJungleTemple, v -> StructureEsp.showJungleTemple = v),
								Row.toggle("Desert Well", () -> StructureEsp.showDesertWell, v -> StructureEsp.showDesertWell = v))),
				new Tab(Category.BASE_HUNTING, "Base Finder", "Score signs of player bases", 0xFFB47CFF, Icon.RADAR,
						Row.toggle("Enabled", () -> Settings.baseFinder, v -> Settings.baseFinder = v),
						List.of(
								Row.header("Detection"),
								Row.slider("Range", () -> Settings.baseRange,
										v -> Settings.baseRange = v, 32, 512, "m"),
								Row.slider("Minimum score", () -> Settings.baseMinScore,
										v -> Settings.baseMinScore = v, 16, 60, ""),
								Row.toggle("Player-made blocks", () -> Settings.basePlayerMade,
										v -> Settings.basePlayerMade = v),
								Row.toggle("Dug tunnels", () -> Settings.baseTunnels,
										v -> Settings.baseTunnels = v),
								Row.toggle("Alerts (chat + sound)", () -> Settings.baseAlerts,
										v -> Settings.baseAlerts = v),
								Row.header("Display"),
								Row.toggle("Block boxes", () -> Settings.baseShowBlocks,
										v -> Settings.baseShowBlocks = v),
								Row.toggle("Labels", () -> Settings.baseLabels,
										v -> Settings.baseLabels = v),
								Row.toggle("Through walls (underground)", () -> Settings.baseThroughWalls,
										v -> Settings.baseThroughWalls = v),
								Row.color("Colour", () -> Settings.baseColor,
										v -> Settings.baseColor = v))),
				new Tab(Category.BASE_HUNTING, "Sign Reader", "Read signs from far away", 0xFFFB7185, Icon.SIGN,
						Row.toggle("Enabled", () -> Settings.signReader, v -> Settings.signReader = v),
						List.of(
								Row.header("Signs"),
								Row.slider("Range", () -> Settings.signRange, v -> Settings.signRange = v, 8, 256, "m"),
								Row.toggle("Alerts (chat + sound)", () -> Settings.signAlerts,
										v -> Settings.signAlerts = v))),
				new Tab(Category.CLIENT, "Settings", "Profiles, keybinds and menu options", 0xFF8B9DFF, Icon.SETTINGS,
						Row.toggle("Click sounds", () -> Settings.uiSounds, v -> Settings.uiSounds = v),
						List.of(
								Row.header("Configuration"),
								Row.button("Config profiles", () -> Profiles.list().size() + " saved", () -> {
									Minecraft mc = Minecraft.getInstance();
									mc.setScreen(new ProfilesScreen(mc.screen));
								}),
								Row.button("Keybind editor", () -> KeybindScreen.boundCount() + " bound", () -> {
									Minecraft mc = Minecraft.getInstance();
									mc.setScreen(new KeybindScreen(mc.screen));
								}),
								Row.header("Menu"),
								Row.toggle("Menu click sounds", () -> Settings.uiSounds, v -> Settings.uiSounds = v))));
	}

	@Override
	protected void init() {
		super.init();
		panelW = Math.min(440, this.width - 16);
		panelH = Math.min(300, this.height - 16);
		sidebarW = panelW < 380 ? 108 : 116;
		if (!placed) {
			panelX = (this.width - panelW) / 2;
			panelY = (this.height - panelH) / 2;
			placed = true;
		}
		movePanel(panelX, panelY);
		scrollTarget = clamp(scrollTarget, 0, maxScroll());
		showActiveTab();
		navScroll = navScrollTarget;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ---- Layout ----

	private Tab tab() {
		return tabs.get(active);
	}

	private void movePanel(int x, int y) {
		panelX = clamp(x, 4, Math.max(4, this.width - panelW - 4));
		panelY = clamp(y, 4, Math.max(4, this.height - panelH - 4));
	}

	private int contentX() {
		return panelX + sidebarW + PAD;
	}

	private int contentW() {
		return panelW - sidebarW - PAD * 2;
	}

	private int contentTop() {
		return panelY + heroH();
	}

	private int contentBottom() {
		return panelY + panelH - 1;
	}

	private int contentHeight() {
		int h = PAD;
		for (Row row : tab().rows) {
			h += row.height();
		}
		return h;
	}

	private int maxScroll() {
		return Math.max(0, contentHeight() - (contentBottom() - contentTop()));
	}

	private List<Placed> layout() {
		List<Placed> out = new ArrayList<>(tab().rows.size());
		int y = 0;
		for (Row row : tab().rows) {
			out.add(new Placed(row, y));
			y += row.height();
		}
		return out;
	}

	private int heroH() {
		if (tab().icon.model == null) {
			return HERO_H;
		}
		return panelH < 260 ? 64 : 88;
	}

	private int heroSwitchY() {
		return tab().icon.model == null ? panelY + 18 : panelY + (heroH() - SWITCH_H) / 2 + 2;
	}

	private int heroSwitchX() {
		return contentX() + contentW() - SWITCH_W - 4;
	}

	private boolean overHeroSwitch(double mx, double my) {
		return inside(mx, my, heroSwitchX() - 6, heroSwitchY() - 6, SWITCH_W + 12, 26);
	}

	/** Top of a sidebar entry within the unscrolled page list. */
	private int navOffset(int index) {
		return index * NAV_H + (tabs.get(index).category.ordinal() + 1) * CATEGORY_H;
	}

	private int navViewHeight() {
		return panelH - NAV_TOP - 8;
	}

	private int maxNavScroll() {
		return Math.max(0, navOffset(tabs.size() - 1) + NAV_H - navViewHeight());
	}

	/** Scrolls the sidebar so the open page and the category above it can be seen. */
	private void showActiveTab() {
		int top = navOffset(active);
		int min = top + NAV_H - navViewHeight();
		navScrollTarget = clamp(clamp(navScrollTarget, min, Math.max(min, top - CATEGORY_H)), 0, maxNavScroll());
	}

	private boolean overNav(double mx, double my) {
		return inside(mx, my, panelX + 6, panelY + NAV_TOP, sidebarW - 6, navViewHeight());
	}

	private int navAt(double mx, double my) {
		if (!overNav(mx, my)) {
			return -1;
		}
		double y = my - panelY - NAV_TOP + navScroll;
		for (int i = 0; i < tabs.size(); i++) {
			if (y >= navOffset(i) && y < navOffset(i) + NAV_H) {
				return i;
			}
		}
		return -1;
	}

	private Row rowAt(double mx, double my) {
		if (!inside(mx, my, contentX(), contentTop(), contentW(), contentBottom() - contentTop())) {
			return null;
		}
		double y = my - contentTop() + scroll;
		for (Placed p : layout()) {
			if (y >= p.y() && y < p.y() + p.row().height()) {
				return p.row().kind == Kind.HEADER ? null : p.row();
			}
		}
		return null;
	}

	/** Palette index under the given x position in a colour row, or -1. */
	private int swatchAt(double mx) {
		int i = (int) Math.floor((mx - contentX() - PAD + 2) / SWATCH_STEP);
		return i >= 0 && i < Settings.PALETTE.length ? i : -1;
	}

	private void applySlider(Row row, double mouseX) {
		double t = (mouseX - contentX() - PAD) / (contentW() - PAD * 2.0);
		t = Math.max(0.0, Math.min(1.0, t));
		// No save here: mouseReleased/removed() persist once per drag, not per event
		row.numSet.accept(Math.round(row.min + t * (row.max - row.min)));
	}

	// ---- Rendering ----

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		renderBlurredBackground(g);
		g.fillGradient(0, 0, this.width, this.height, 0x70080A10, 0xA0080A10);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		animate(mouseX, mouseY);

		float ease = easeOut(open);
		alpha = ease;
		float scale = 0.94f + 0.06f * ease;
		float cx = panelX + panelW / 2f;
		float cy = panelY + panelH / 2f;
		g.pose().pushMatrix();
		g.pose().translate(cx, cy + 6 * (1 - ease));
		g.pose().scale(scale, scale);
		g.pose().translate(-cx, -cy);

		Shapes.glow(g, panelX, panelY + 4, panelW, panelH, 12, 26, fade(0x80000000));
		Shapes.glow(g, panelX, panelY, panelW, panelH, 12, 12, fade(Shapes.fade(accent, 0.16f)));
		Shapes.gradient(g, panelX, panelY, panelW, panelH, 12, fade(PANEL_TOP), fade(PANEL_BOTTOM), false);
		renderSidebar(g);
		renderHero(g);
		renderRows(g);
		Shapes.outline(g, panelX, panelY, panelW, panelH, 12, 0.75f, fade(0x24FFFFFF));

		g.pose().popMatrix();
		alpha = 1f;

		if (navAt(mouseX, mouseY) >= 0 || overHeroSwitch(mouseX, mouseY)
				|| rowAt(mouseX, mouseY) != null) {
			g.requestCursor(CursorTypes.POINTING_HAND);
		}
		super.render(g, mouseX, mouseY, partialTick);
	}

	/** Advances every animation by the real time since the last frame. */
	private void animate(int mouseX, int mouseY) {
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;

		open = Math.min(1f, open + dt / 0.22f);
		page = Math.min(1f, page + dt / 0.35f);
		navY = approach(navY, navOffset(active), dt, 18f);
		navScroll = approach(navScroll, navScrollTarget, dt, 20f);
		scroll = approach(scroll, scrollTarget, dt, 20f);
		// The model turns towards the pointer, then eases back
		boolean overHero = !draggingPanel && inside(mouseX, mouseY, contentX(), panelY, contentW(), heroH());
		float view = overHero ? 15f * (mouseX - contentX()) / contentW() : MODEL_REST;
		modelView = approach(modelView, view, dt, 16f);
		accent = Shapes.mix(accent, tab().accent, 1f - (float) Math.exp(-12f * dt));
		if (page >= 1f && navY == navOffset(active)) {
			accent = tab().accent;
		}

		int hoveredTab = navAt(mouseX, mouseY);
		for (int i = 0; i < tabs.size(); i++) {
			Tab t = tabs.get(i);
			t.hover = approach(t.hover, i == hoveredTab ? 1f : 0f, dt, 16f);
			t.master.shown = approach(t.master.shown, t.master.target(), dt, 16f);
		}
		Row hovered = activeSlider != null ? activeSlider : rowAt(mouseX, mouseY);
		for (Row row : tab().rows) {
			row.hover = approach(row.hover, row == hovered ? 1f : 0f, dt, 16f);
			row.shown = approach(row.shown, row.target(), dt, row == activeSlider ? 40f : 16f);
		}
		Row master = tab().master;
		master.hover = approach(master.hover, overHeroSwitch(mouseX, mouseY) ? 1f : 0f, dt, 16f);
	}

	private void renderSidebar(GuiGraphics g) {
		Shapes.rect(g, panelX + 6, panelY + 6, sidebarW - 6, panelH - 12, 8, fade(SIDEBAR));

		// Logo mark and name
		float lx = panelX + 14;
		float ly = panelY + 16;
		Shapes.glow(g, lx, ly, 16, 16, 5, 6, fade(Shapes.fade(accent, 0.35f)));
		Shapes.gradient(g, lx, ly, 16, 16, 5, fade(Shapes.mix(accent, 0xFFFFFFFF, 0.25f)), fade(accent), false);
		Shapes.rect(g, lx + 4, ly + 4, 8, 2, 1, fade(0xFFFFFFFF));
		Shapes.rect(g, lx + 7, ly + 4, 2, 8.5f, 1, fade(0xFFFFFFFF));
		text(g, "Terrible", panelX + 36, panelY + 16, TEXT);
		text(g, "Client", panelX + 36, panelY + 26, MUTED);

		int listTop = panelY + NAV_TOP;
		int listBottom = listTop + navViewHeight();
		g.enableScissor(panelX, listTop, panelX + sidebarW, listBottom);
		// Highlight pill glides between entries
		float listY = listTop - navScroll;
		float pillY = listY + navY;
		Shapes.rect(g, panelX + 10, pillY + 1, sidebarW - 14, NAV_H - 2, 6, fade(Shapes.fade(accent, 0.18f)));
		Shapes.rect(g, panelX + 10, pillY + 6, 2, NAV_H - 12, 1, fade(accent));

		for (int i = 0; i < tabs.size(); i++) {
			Tab t = tabs.get(i);
			int y = Math.round(listY + navOffset(i));
			if (i == 0 || tabs.get(i - 1).category != t.category) {
				text(g, t.category.label, panelX + 14, y - 11, Shapes.fade(MUTED, 0.7f));
			}
			float selected = Math.max(0f, 1f - Math.abs(navY - navOffset(i)) / NAV_H);
			if (t.hover > 0 && i != active) {
				Shapes.rect(g, panelX + 10, y + 1, sidebarW - 14, NAV_H - 2, 6,
						fade(Shapes.fade(0x12FFFFFF, t.hover)));
			}
			float lit = Math.max(selected, t.hover * 0.6f);
			icon(g, t.icon, panelX + 23, y + NAV_H / 2f, Shapes.mix(MUTED, t.accent, lit));
			text(g, t.name, panelX + 33, y + NAV_H / 2 - 4, Shapes.mix(MUTED, TEXT, lit));
			// Dot marks features that are switched on
			if (t.master.shown > 0.01f) {
				float dx = panelX + sidebarW - 10;
				float dy = y + NAV_H / 2f;
				Shapes.glow(g, dx - 1, dy - 1, 2, 2, 1, 4, fade(Shapes.fade(t.accent, 0.5f * t.master.shown)));
				Shapes.circle(g, dx, dy, 1.75f * t.master.shown, fade(t.accent));
			}
		}
		g.disableScissor();

		if (maxNavScroll() > 0) {
			float track = navViewHeight();
			float thumb = track * track / (track + maxNavScroll());
			Shapes.rect(g, panelX + sidebarW - 3, listTop + (track - thumb) * navScroll / maxNavScroll(),
					1.5f, thumb, 0.75f, fade(0x40FFFFFF));
		}
	}

	private void renderHero(GuiGraphics g) {
		Tab t = tab();
		float in = easeOut(page);
		float outer = alpha;
		alpha = outer * in;
		int x = contentX() + 2;
		int y = panelY + 15;
		if (t.icon.model != null) {
			int size = heroH() - 6;
			int view = clamp(Math.round(modelView), 0, 15);
			g.blit(RenderPipelines.GUI_TEXTURED, t.icon.model, contentX() - 2, panelY + 5,
					view % 4 * MODEL_VIEW, view / 4 * MODEL_VIEW, size, size,
					MODEL_VIEW, MODEL_VIEW, MODEL_VIEW * 4, MODEL_VIEW * 4, fade(0xFFFFFFFF));
			x += size + 2;
			y = panelY + heroH() / 2 - 14;
		}
		int width = heroSwitchX() - 8 - x;
		text(g, t.name, x, y, TEXT);
		if (t.icon.model == null) {
			text(g, clip(t.description, width), x, y + 12, MUTED);
		} else {
			for (FormattedText line : this.font.getSplitter().splitLines(t.description, width, Style.EMPTY)) {
				y += this.font.lineHeight + 2;
				text(g, line.getString(), x, y, MUTED);
			}
		}
		alpha = outer;
		toggle(g, heroSwitchX(), heroSwitchY(), t.master);
	}

	private void renderRows(GuiGraphics g) {
		int top = contentTop();
		int bottom = contentBottom();
		int x = contentX();
		int w = contentW();
		// Snap to whole pixels so text stays crisp while scrolling
		float guiScale = this.minecraft.getWindow().getGuiScale();
		float offset = Math.round(scroll * guiScale) / guiScale;
		float outer = alpha;
		// Options fade back while their feature is off, but stay usable
		float strength = 0.62f + 0.38f * tab().master.shown;

		g.enableScissor(panelX + sidebarW, top, panelX + panelW, bottom);
		List<Placed> rows = layout();
		int group = -1;
		for (int i = 0; i < rows.size(); i++) {
			Placed p = rows.get(i);
			Row row = p.row();
			if (row.kind == Kind.HEADER) {
				group++;
			}
			// Groups rise into place one after another when a page opens
			float in = easeOut(Math.max(0f, Math.min(1f, page * 1.5f - group * 0.2f)));
			alpha = outer * in;
			float y = top + p.y() - offset + 8 * (1 - in);
			if (row.kind == Kind.HEADER) {
				int end = i + 1;
				int cardH = 0;
				while (end < rows.size() && rows.get(end).row().kind != Kind.HEADER) {
					cardH += rows.get(end++).row().height();
				}
				if (y + row.height() + cardH < top || y > bottom) {
					i = end - 1;
					continue;
				}
				Shapes.rect(g, x, y + row.height(), w, cardH, 7, fade(CARD));
				Shapes.outline(g, x, y + row.height(), w, cardH, 7, 0.5f, fade(LINE));
				g.pose().pushMatrix();
				g.pose().translate(0, y);
				text(g, row.label, x + 3, 7, Shapes.mix(MUTED, accent, 0.55f));
				g.pose().popMatrix();
				continue;
			}
			if (y + row.height() < top || y > bottom) {
				continue;
			}
			if (row.hover > 0) {
				Shapes.rect(g, x + 2, y + 1.5f, w - 4, row.height() - 3, 5,
						fade(Shapes.fade(0x10FFFFFF, row.hover)));
			}
			if (rows.get(i - 1).row().kind != Kind.HEADER) {
				Shapes.rect(g, x + PAD, y - 0.25f, w - PAD * 2, 0.5f, 0, fade(LINE));
			}
			// Swatches keep full strength so their colours read true
			alpha *= row.kind == Kind.COLOR ? 1f : strength;
			g.pose().pushMatrix();
			g.pose().translate(0, y);
			switch (row.kind) {
				case TOGGLE -> {
					text(g, clip(row.label, w - SWITCH_W - PAD * 3), x + PAD, 8, TEXT);
					toggle(g, x + w - PAD - SWITCH_W, (row.height() - SWITCH_H) / 2f, row);
				}
				case SLIDER -> slider(g, x + PAD, w - PAD * 2, row);
				case COLOR -> swatches(g, x + PAD, w - PAD * 2, row);
				case BUTTON -> {
					String value = row.value.get();
					int vw = this.font.width(value);
					text(g, clip(row.label, w - vw - PAD * 4), x + PAD, 9, TEXT);
					text(g, value, x + w - PAD - 14 - vw, 9, MUTED);
					text(g, ">", x + w - PAD - 6, 9, accent);
				}
				default -> {
				}
			}
			g.pose().popMatrix();
		}
		alpha = outer;
		g.disableScissor();

		if (maxScroll() > 0) {
			// Content dissolves into the panel edge instead of being cut off
			int edge = Shapes.mix(PANEL_TOP, PANEL_BOTTOM, 0.95f);
			float more = Math.min(1f, (maxScroll() - offset) / 12f);
			g.fillGradient(x, bottom - 14, x + w, bottom, edge & 0xFFFFFF, fade(Shapes.fade(edge, more)));

			float view = bottom - top - 12;
			float thumb = Math.max(18, view * (bottom - top) / contentHeight());
			float ty = top + 2 + Math.min(1f, offset / maxScroll()) * (view - thumb);
			Shapes.rect(g, panelX + panelW - 6, ty, 2.5f, thumb, 1.25f, fade(Shapes.fade(accent, 0.7f)));
		}
	}

	private void toggle(GuiGraphics g, float x, float y, Row row) {
		float t = row.shown;
		if (t > 0.01f) {
			Shapes.glow(g, x, y, SWITCH_W, SWITCH_H, SWITCH_H / 2f, 5, fade(Shapes.fade(accent, 0.28f * t)));
		}
		int off = Shapes.mix(TRACK, 0xFF4A5265, row.hover);
		Shapes.gradient(g, x, y, SWITCH_W, SWITCH_H, SWITCH_H / 2f,
				fade(Shapes.mix(off, Shapes.mix(accent, 0xFFFFFFFF, 0.18f), t)),
				fade(Shapes.mix(off, accent, t)), false);
		// The knob stretches mid-travel, then settles back into a circle
		float knob = SWITCH_H - 4;
		float stretch = 4f * t * (1 - t) * 4f;
		float kx = x + 2 + t * (SWITCH_W - 4 - knob) - stretch / 2f;
		kx = Math.max(x + 2, Math.min(x + SWITCH_W - 2 - knob - stretch, kx));
		Shapes.glow(g, kx, y + 2.5f, knob + stretch, knob, knob / 2f, 2, fade(0x38000000));
		Shapes.rect(g, kx, y + 2, knob + stretch, knob, knob / 2f, fade(0xFFFFFFFF));
	}

	private void slider(GuiGraphics g, int x, int w, Row row) {
		String value = (int) row.numGet.getAsDouble() + row.suffix;
		int vw = this.font.width(value);
		text(g, clip(row.label, w - vw - 8), x, 6, TEXT);
		text(g, value, x + w - vw, 6, Shapes.mix(accent, 0xFFFFFFFF, 0.35f));

		float ty = 21;
		float knobX = x + row.shown * w;
		Shapes.rect(g, x, ty, w, 4, 2, fade(TRACK));
		if (knobX - x > 0.5f) {
			Shapes.gradient(g, x, ty, Math.max(4, knobX - x), 4, 2, fade(Shapes.mix(accent, CARD, 0.45f)),
					fade(accent), true);
		}
		float radius = 4f + row.hover * (row == activeSlider ? 1.5f : 0.75f);
		Shapes.glow(g, knobX - radius, ty + 2 - radius, radius * 2, radius * 2, radius, 3 + 4 * row.hover,
				fade(Shapes.fade(accent, 0.2f + 0.3f * row.hover)));
		Shapes.circle(g, knobX, ty + 2, radius, fade(0xFFFFFFFF));
		Shapes.circle(g, knobX, ty + 2, radius - 2, fade(accent));
	}

	private void swatches(GuiGraphics g, int x, int w, Row row) {
		int current = row.colorGet.getAsInt();
		String name = Settings.paletteName(current);
		int nw = this.font.width(name);
		text(g, clip(row.label, w - nw - 8), x, 6, TEXT);
		text(g, name, x + w - nw, 6, Shapes.mix(0xFF000000 | current, 0xFFFFFFFF, 0.35f));
		for (int i = 0; i < Settings.PALETTE.length; i++) {
			int c = 0xFF000000 | Settings.PALETTE[i];
			float cx = x + 6 + i * SWATCH_STEP;
			boolean selected = Settings.PALETTE[i] == current;
			if (selected) {
				Shapes.glow(g, cx - 5, 21, 10, 10, 5, 5, fade(Shapes.fade(c, 0.4f)));
				Shapes.ring(g, cx, 26, 7, 1, fade(0xFFFFFFFF));
			}
			Shapes.circle(g, cx, 26, selected ? 4.75f : 5.25f, fade(c));
		}
	}

	private void icon(GuiGraphics g, Icon icon, float cx, float cy, int color) {
		int c = fade(color);
		switch (icon) {
			case PLAYER -> {
				Shapes.circle(g, cx, cy - 2.75f, 2.5f, c);
				Shapes.rect(g, cx - 4, cy + 0.75f, 8, 4.5f, 2.25f, c);
			}
			case CHEST -> {
				Shapes.outline(g, cx - 5, cy - 4, 10, 8.5f, 2, 1, c);
				Shapes.rect(g, cx - 4.5f, cy - 0.75f, 9, 1, 0, c);
				Shapes.rect(g, cx - 1, cy - 1.75f, 2, 3, 0.75f, c);
			}
			case RADAR -> {
				Shapes.ring(g, cx, cy, 5, 1, c);
				Shapes.ring(g, cx, cy, 2.75f, 0.75f, Shapes.fade(c, 0.7f));
				Shapes.circle(g, cx, cy, 1, c);
			}
			case CAMERA -> {
				Shapes.rect(g, cx - 2, cy - 4.5f, 4, 2, 0.75f, c);
				Shapes.outline(g, cx - 5, cy - 3.25f, 10, 7.5f, 2, 1, c);
				Shapes.ring(g, cx, cy + 0.5f, 2, 1, c);
			}
			case BLOCKS -> {
				Shapes.outline(g, cx - 4.5f, cy - 4.5f, 9, 9, 1.5f, 1, c);
				Shapes.rect(g, cx - 0.5f, cy - 4.5f, 1, 9, 0, c);
				Shapes.rect(g, cx - 4.5f, cy - 0.5f, 9, 1, 0, c);
			}
			case ITEM -> {
				Shapes.ring(g, cx, cy, 4.5f, 1, c);
				Shapes.circle(g, cx, cy, 1.5f, c);
			}
			case SIGN -> {
				Shapes.outline(g, cx - 5, cy - 4.5f, 10, 6.5f, 1.5f, 1, c);
				Shapes.rect(g, cx - 2.5f, cy - 1.75f, 5, 1, 0, c);
				Shapes.rect(g, cx - 0.5f, cy + 2, 1, 3, 0, c);
			}
			case SPAWNER -> {
				Shapes.outline(g, cx - 4.5f, cy - 4.5f, 9, 9, 1.5f, 1, c);
				Shapes.rect(g, cx - 2, cy - 2, 4, 4, 1, c);
			}
			case STRUCTURE -> {
				Shapes.rect(g, cx - 5, cy - 4.5f, 10, 1.5f, 0.5f, c);
				Shapes.rect(g, cx - 4, cy - 2, 1.5f, 5, 0, c);
				Shapes.rect(g, cx - 0.75f, cy - 2, 1.5f, 5, 0, c);
				Shapes.rect(g, cx + 2.5f, cy - 2, 1.5f, 5, 0, c);
				Shapes.rect(g, cx - 5, cy + 3.5f, 10, 1.5f, 0.5f, c);
			}
			case ENTITY -> {
				Shapes.outline(g, cx - 4.5f, cy - 4.5f, 9, 9, 2, 1, c);
				Shapes.circle(g, cx - 1.75f, cy - 1, 1, c);
				Shapes.circle(g, cx + 1.75f, cy - 1, 1, c);
				Shapes.rect(g, cx - 2, cy + 1.5f, 4, 1, 0, c);
			}
			case SETTINGS -> {
				Shapes.ring(g, cx, cy, 4.5f, 1.1f, c);
				Shapes.circle(g, cx, cy, 1.7f, c);
			}
			case TRAIL -> {
				Shapes.circle(g, cx - 4, cy + 2.5f, 1.2f, Shapes.fade(c, 0.55f));
				Shapes.circle(g, cx, cy, 1.4f, Shapes.fade(c, 0.8f));
				Shapes.circle(g, cx + 4, cy - 2.5f, 1.6f, c);
				Shapes.rect(g, cx - 3, cy + 1.5f, 3, 1, 0.5f, Shapes.fade(c, 0.65f));
				Shapes.rect(g, cx + 1, cy - 1.5f, 3, 1, 0.5f, Shapes.fade(c, 0.85f));
			}
		}
	}

	// ---- Input ----

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dblClick) {
		if (e.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			return false;
		}
		double mx = e.x();
		double my = e.y();
		int nav = navAt(mx, my);
		if (nav >= 0) {
			if (nav != active) {
				active = nav;
				lastTab = nav;
				page = 0f;
				scroll = 0f;
				scrollTarget = 0;
				showActiveTab();
				click(1.0f);
			}
			return true;
		}
		if (overHeroSwitch(mx, my)) {
			flip(tab().master);
			return true;
		}
		if (inside(mx, my, panelX, panelY, panelW, NAV_TOP)) {
			draggingPanel = true;
			grabX = mx - panelX;
			grabY = my - panelY;
			return true;
		}
		Row row = rowAt(mx, my);
		if (row == null) {
			return false;
		}
		switch (row.kind) {
			case TOGGLE -> flip(row);
			case SLIDER -> {
				activeSlider = row;
				applySlider(row, mx);
			}
			case COLOR -> {
				int i = swatchAt(mx);
				if (i >= 0 && Settings.PALETTE[i] != row.colorGet.getAsInt()) {
					row.colorSet.accept(Settings.PALETTE[i]);
					save();
					click(1.1f);
				}
			}
			case BUTTON -> {
				click(1.1f);
				row.action.run();
			}
			default -> {
			}
		}
		return true;
	}

	private static void save() {
		SpawnerEsp.save();
		StructureEsp.save();
		EntityEsp.save();
		PlayerTrail.save();
		PlayerHud.save();
		Settings.save();
		BlockEsp.save();
	}

	private void flip(Row row) {
		boolean on = !row.boolGet.getAsBoolean();
		row.boolSet.accept(on);
		save();
		click(on ? 1.25f : 0.9f);
	}

	private void click(float pitch) {
		if (Settings.uiSounds) {
			this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dragX, double dragY) {
		if (draggingPanel) {
			movePanel((int) Math.round(e.x() - grabX), (int) Math.round(e.y() - grabY));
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
			save();
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (overNav(mouseX, mouseY)) {
			navScrollTarget = clamp(navScrollTarget - (int) Math.round(scrollY * NAV_H), 0, maxNavScroll());
			return true;
		}
		scrollTarget = clamp(scrollTarget - (int) Math.round(scrollY * 28), 0, maxScroll());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == GLFW.GLFW_KEY_ESCAPE) {
			this.onClose();
			return true;
		}
		// Keybinds don't fire while a screen is open, so the menu key is handled here
		if (TerribleClientClient.isMenuKey(e)) {
			if (!menuKeyHeld) {
				TerribleClientClient.onMenuClosedByKey(e);
				this.onClose();
			}
			return true;
		}
		return super.keyPressed(e);
	}

	@Override
	public boolean keyReleased(KeyEvent e) {
		if (TerribleClientClient.isMenuKey(e)) {
			menuKeyHeld = false;
		}
		return super.keyReleased(e);
	}

	@Override
	public void onClose() {
		save();
		super.onClose();
	}

	@Override
	public void removed() {
		save();
		super.removed();
	}

	// ---- Helpers ----

	private int fade(int argb) {
		return Shapes.fade(argb, alpha);
	}

	private void text(GuiGraphics g, String s, int x, int y, int color) {
		int c = fade(color);
		// Nearly transparent text isn't worth submitting
		if ((c >>> 24) > 4) {
			g.drawString(this.font, s, x, y, c, false);
		}
	}

	/** Shortens text with an ellipsis when it would not fit. */
	private String clip(String s, int width) {
		if (this.font.width(s) <= width) {
			return s;
		}
		return this.font.plainSubstrByWidth(s, Math.max(0, width - this.font.width("..."))) + "...";
	}

	/** Moves towards a target at a frame-rate independent speed, snapping when close. */
	private static float approach(float value, float target, float dt, float speed) {
		float next = value + (target - value) * (1f - (float) Math.exp(-speed * dt));
		return Math.abs(target - next) < 0.002f ? target : next;
	}

	private static float easeOut(float t) {
		float inv = 1f - t;
		return 1f - inv * inv * inv;
	}

	private static boolean inside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static int clamp(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
