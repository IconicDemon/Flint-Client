package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.HeldItems;
import com.flintclient.client.control.feature.LegacyHands;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ToolMods.Animations;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;

/**
 * Animations' 1.7 / 1.8 PvP on the modern lines: your held item in first person at 1.7's or 1.8's place, and the old sword
 * blocking pose while you hold use with a sword ({@link LegacyHands} has the numbers). Only how your hands look: input, packets
 * and what the server sees are untouched. Fault-isolated; nothing allocated per frame.
 */
public final class Mc263LegacyHands {
	private static final HookGuard GUARD = new HookGuard("1.7 / 1.8 animations",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	private static final int ANIMATIONS = Mods.index(Animations.ID);
	private static final int TOOLS = HeldItems.Category.SWORDS.bit() | HeldItems.Category.AXES.bit() | HeldItems.Category.PICKAXES.bit()
		| HeldItems.Category.SHOVELS.bit() | HeldItems.Category.HOES.bit();
	private static final int NOT_FLAT = HeldItems.Category.BOWS.bit() | HeldItems.Category.SHIELDS.bit() | HeldItems.Category.BLOCKS.bit();
	/** Held like a fishing rod (vanilla's handheld_rod model). */
	private static final Set<String> RODS = Set.of("minecraft:fishing_rod", "minecraft:carrot_on_a_stick", "minecraft:warped_fungus_on_a_stick");
	/** Vanilla items whose first-person model isn't the handheld or generated one. */
	private static final Set<String> OWN_MODEL = Set.of("minecraft:trident", "minecraft:spyglass", "minecraft:mace", "minecraft:brush",
		"minecraft:goat_horn", "minecraft:filled_map", "minecraft:crossbow", "minecraft:shield", "minecraft:debug_stick");
	/** Per item: its kind ({@link LegacyHands#ITEM}, {@link LegacyHands#ROD}) or -1 (left as it is). */
	private static final Map<Item, Integer> KINDS = new IdentityHashMap<>();
	private static final Steps POSE = new Steps();
	/** This frame's steps for a bow being drawn (written each frame, never allocated). */
	private static final float[] BOW_STEPS = new float[128];
	private static final int BOW = 2;

	private Mc263LegacyHands() {
	}

	private static boolean on() {
		return GUARD.on() && Mods.on(ANIMATIONS);
	}

	/** Each client tick: a chosen preset is applied (whether or not Animations is on, so the rows show it at once). */
	public static void tick() {
		if (!GUARD.on()) {
			return;
		}
		try {
			ModuleState s = Mods.state(ANIMATIONS);
			int preset = s.option(Animations.LEGACY_PRESET);
			if (LegacyHands.applyPreset(s)) {
				ControlState.settings().recordChange(s.id());
				ControlState.saveAll();
				if (Minecraft.getInstance().player != null) {
					com.flintclient.client.compat.McCompat.hud().setOverlayMessage(
						Component.literal("Animations: " + LegacyHands.presetName(preset) + " preset applied"), false);
				}
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}

	/** Whether {@link #apply} has anything to do for {@code stack} in {@code hand} this frame. */
	public static boolean wants(InteractionHand hand, ItemStack stack) {
		if (!on() || stack.isEmpty()) {
			return false;
		}
		try {
			return drawnBow(hand, stack) || steps(hand, stack) != null;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return false;
		}
	}

	/** Just before the held item is drawn in first person: the old place (and blocking pose), in place of the modern one. */
	public static void apply(PoseStack pose, InteractionHand hand, ItemStack stack) {
		if (!on() || stack.isEmpty()) {
			return;
		}
		try {
			POSE.pose = pose;
			if (drawnBow(hand, stack)) {
				LocalPlayer player = Minecraft.getInstance().player;
				float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
				float pull = stack.getUseDuration(player) - (player.getUseItemRemainingTicks() - partial + 1);
				int length = LegacyHands.bowSteps(Mods.state(ANIMATIONS).option(Animations.HELD_POSITION), pull, BOW_STEPS);
				LegacyHands.apply(BOW_STEPS, length, side(hand) < 0, POSE);
				return;
			}
			float[] steps = steps(hand, stack);
			if (steps != null) {
				LegacyHands.apply(steps, side(hand) < 0, POSE);
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		} finally {
			POSE.pose = null;
		}
	}

	/** The swing drawn for {@code hand}: none while the sword is held in 1.8's blocking pose (1.8 couldn't swing while blocking). */
	public static float attack(InteractionHand hand, float attack) {
		if (attack == 0 || !on()) {
			return attack;
		}
		try {
			LocalPlayer player = Minecraft.getInstance().player;
			if (player != null && hand == InteractionHand.MAIN_HAND && Mods.state(ANIMATIONS).option(Animations.SWORD_BLOCKING) == LegacyHands.V1_8
				&& blocking(player, hand, player.getMainHandItem())) {
				return 0;
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
		return attack;
	}

	private static float[] steps(InteractionHand hand, ItemStack stack) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return null;
		}
		int kind = kind(stack.getItem());
		if (kind < 0) {
			return null;
		}
		if (kind == BOW) {
			// Held still, a bow is placed as any flat item (its model's transforms are the generated ones, in 1.8 too).
			kind = LegacyHands.ITEM;
		}
		// The hand's own use (eating, a bow, a riptide spin) keeps its modern pose.
		if (player.isUsingItem() && player.getUsedItemHand() == hand || player.isAutoSpinAttack()) {
			return null;
		}
		ModuleState s = Mods.state(ANIMATIONS);
		boolean blocking = s.option(Animations.SWORD_BLOCKING) != 0 && blocking(player, hand, stack);
		return LegacyHands.steps(s.option(Animations.HELD_POSITION), kind, blocking);
	}

	/** Whether {@code stack} is a bow being drawn in {@code hand} with an old held item position. */
	private static boolean drawnBow(InteractionHand hand, ItemStack stack) {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && player.isUsingItem() && player.getUsedItemHand() == hand && kind(stack.getItem()) == BOW
			&& Mods.state(ANIMATIONS).option(Animations.HELD_POSITION) != LegacyHands.MODERN;
	}

	/** Whether {@code stack} is a sword held up to block: use held, nothing else in use, no shield in the other hand. */
	private static boolean blocking(LocalPlayer player, InteractionHand hand, ItemStack stack) {
		if (hand != InteractionHand.MAIN_HAND || (Mc263ViewModel.categories(stack.getItem()) & HeldItems.Category.SWORDS.bit()) == 0) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		return mc.options.keyUse.isDown() && !player.isUsingItem() && !(player.getOffhandItem().getItem() instanceof ShieldItem);
	}

	/** {@code item}'s kind, worked out once. */
	private static int kind(Item item) {
		Integer known = KINDS.get(item);
		if (known != null) {
			return known;
		}
		String id = Mc263Items.id(item);
		int categories = Mc263ViewModel.categories(item);
		int kind;
		if (RODS.contains(id)) {
			kind = LegacyHands.ROD;
		} else if (id.equals("minecraft:bow")) {
			kind = BOW;
		} else if ((categories & TOOLS) != 0) {
			kind = LegacyHands.ITEM;
		} else if (id.startsWith("minecraft:") && !id.endsWith("_spear") && !OWN_MODEL.contains(id) && (categories & NOT_FLAT) == 0
			&& !(item instanceof BlockItem)) {
			kind = LegacyHands.ITEM;
		} else {
			kind = -1;
		}
		KINDS.put(item, kind);
		return kind;
	}

	/**
	 * The eye height the camera eases to ({@code eye}: the entity's own): yours while sneaking at 1.7's and 1.8's 1.54 blocks
	 * (for a 1.62 standing eye) with the old sneak camera on, else unchanged.
	 */
	public static float eyeHeight(net.minecraft.world.entity.Entity entity, float eye) {
		if (!on()) {
			return eye;
		}
		try {
			float old = sneakEye(entity);
			return old > 0 ? old : eye;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return eye;
		}
	}

	/** After the camera's tick: the eye height it jumps to at once (1.7's sneak), or -1 to let it ease. */
	public static float snapEye(net.minecraft.world.entity.Entity entity) {
		if (!on() || Mods.state(ANIMATIONS).option(Animations.SNEAK) != LegacyHands.V1_7) {
			return -1;
		}
		try {
			LocalPlayer player = Minecraft.getInstance().player;
			if (entity != player || player == null) {
				return -1;
			}
			net.minecraft.world.entity.Pose pose = player.getPose();
			if (pose == net.minecraft.world.entity.Pose.CROUCHING) {
				return sneakEye(entity);
			}
			return pose == net.minecraft.world.entity.Pose.STANDING ? player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING) : -1;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return -1;
		}
	}

	/** Your old sneaking eye height, or -1 (not you, not sneaking, or the modern camera). */
	private static float sneakEye(net.minecraft.world.entity.Entity entity) {
		if (Mods.state(ANIMATIONS).option(Animations.SNEAK) == LegacyHands.MODERN) {
			return -1;
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (entity != player || player == null || player.getPose() != net.minecraft.world.entity.Pose.CROUCHING) {
			return -1;
		}
		return player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING) * LegacyHands.SNEAK_EYE;
	}

	/** Whether thrown items show from their first frame, even near your view (1.7 / 1.8; mixin.feature.ThrownNearCameraMixin). */
	public static boolean showThrownAtOnce() {
		if (on() && Mods.state(ANIMATIONS).bool(Animations.THROWN_AT_ONCE)) {
			qaShownEarly++;
			return true;
		}
		return false;
	}

	private static int qaShownEarly;

	/** QA: how many times a thrown item in its first 2 ticks near your view was drawn because of the option. */
	public static String qaThrownEarly() {
		return "shownEarly=" + qaShownEarly;
	}
	/** Whether your held items keep their height after a hit or a durability change (1.7 / 1.8's item swap). */
	public static boolean oldReequip() {
		return on() && Mods.state(ANIMATIONS).bool(Animations.OLD_REEQUIP);
	}

	/** QA: the use or sneak key held down (or let go), as a held mouse button or key would hold it. */
	public static String qaHold(String key, Boolean down) {
		var options = Minecraft.getInstance().options;
		(key.equals("sneak") ? options.keyShift : options.keyUse).setDown(down);
		return key + (down ? " held" : " let go");
	}

	/** 1 for the hand on the right of the screen, -1 for the left. */
	private static float side(InteractionHand hand) {
		HumanoidArm main = Minecraft.getInstance().options.mainHand().get();
		HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? main : main.getOpposite();
		return arm == HumanoidArm.RIGHT ? 1 : -1;
	}

	/** {@link LegacyHands}' steps on a pose stack. */
	private static final class Steps implements LegacyHands.Pose {
		private PoseStack pose;

		@Override
		public void move(float x, float y, float z) {
			pose.translate(x, y, z);
		}

		@Override
		public void turn(int axis, float degrees) {
			com.flintclient.client.compat.McCompat.rotateDegrees(pose,
				axis == LegacyHands.TURN_X ? Axis.XP : axis == LegacyHands.TURN_Y ? Axis.YP : Axis.ZP, degrees);
		}

		@Override
		public void scale(float s) {
			pose.scale(s, s, s);
		}

		@Override
		public void scale(float x, float y, float z) {
			pose.scale(x, y, z);
		}
	}
}
