package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Inventory;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Inventory on 26.4 (the shared feature.AbstractContainerScreenMixin is 26.3's): the search box, highlights, lock and binding
 * marks and slot decorations, the lock, bind and search keys, the click guards and bound-slot swaps, and the open/close
 * animations. 26.4 made slots widgets: the slot under the pointer is asked for ({@code getHoveredSlot}), a click names the
 * slot's widget, and slots draw at screen positions, so the decorations (in container units, as 26.3 drew them) are drawn
 * moved to the container's corner.
 */
@Mixin(AbstractContainerScreen.class)
abstract class AbstractContainerScreenMixin extends Screen {
	@Shadow
	protected int leftPos;
	@Shadow
	protected int topPos;
	@Shadow
	protected int imageWidth;
	@Shadow
	protected int imageHeight;
	@Unique
	private @Nullable EditBox flint$search;

	private AbstractContainerScreenMixin(Component title) {
		super(title);
	}

	@Shadow
	protected abstract @Nullable SlotWidget getHoveredSlot();

	/** The slot under the pointer (26.3's hoveredSlot). */
	@Unique
	private @Nullable Slot flint$hovered() {
		SlotWidget widget = getHoveredSlot();
		return widget == null ? null : widget.slot();
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$init(CallbackInfo callback) {
		Mc263Inventory.opened((AbstractContainerScreen<?>) (Object) this);
		flint$search = Mc263Inventory.searchBox((AbstractContainerScreen<?>) (Object) this, leftPos, topPos, imageWidth, imageHeight);
		if (flint$search != null) {
			addRenderableWidget(flint$search);
		}
	}

	@Inject(method = "extractSlots", at = @At("TAIL"))
	private void flint$slots(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		graphics.pose().pushMatrix();
		graphics.pose().translate(leftPos, topPos);
		try {
			Mc263Inventory.decorateSlots(graphics, (AbstractContainerScreen<?>) (Object) this, flint$hovered(), imageWidth, imageHeight);
		} finally {
			graphics.pose().popMatrix();
		}
	}

	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void flint$key(KeyEvent event, CallbackInfoReturnable<Boolean> callback) {
		// Animating out: it closes now and the key goes to the game (unused), as after any closed screen.
		if (Mc263Inventory.finishClosing(this)) {
			callback.setReturnValue(false);
			return;
		}
		if (Mc263Inventory.keyPressed(this, flint$search, flint$hovered(), event)) {
			callback.setReturnValue(true);
		}
	}

	@ModifyVariable(method = {"mouseClicked", "mouseReleased", "mouseDragged"}, at = @At("HEAD"), argsOnly = true)
	private MouseButtonEvent flint$movedPointer(MouseButtonEvent event) {
		double x = Mc263Inventory.pointer(this, event.x(), false);
		double y = Mc263Inventory.pointer(this, event.y(), true);
		return x == event.x() && y == event.y() ? event : new MouseButtonEvent(x, y, event.buttonInfo());
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void flint$click(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> callback) {
		if (Mc263Inventory.closing(this)) {
			callback.setReturnValue(true);
			return;
		}
		EditBox search = flint$search;
		if (search != null && search.isFocused() && !search.isMouseOver(event.x(), event.y())) {
			search.setFocused(false);
			setFocused(null);
		}
	}

	@Inject(method = "slotClicked(Lnet/minecraft/client/gui/components/inventory/SlotWidget;IILnet/minecraft/world/inventory/ContainerInput;)V",
		at = @At("HEAD"), cancellable = true)
	private void flint$slotClicked(@Nullable SlotWidget widget, int slotId, int buttonNum, ContainerInput input, CallbackInfo callback) {
		AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) (Object) this;
		Slot slot = widget == null ? null : widget.slot();
		if (Mc263Inventory.blockClick(screen, slot, slotId, buttonNum, input) || Mc263Inventory.bindingClick(screen, slot, input)) {
			callback.cancel();
		}
	}

	@Inject(method = "onClose", at = @At("HEAD"), cancellable = true)
	private void flint$close(CallbackInfo callback) {
		if (Mc263Inventory.deferClose((AbstractContainerScreen<?>) (Object) this)) {
			callback.cancel();
		}
	}
}
