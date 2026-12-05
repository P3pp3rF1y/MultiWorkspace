package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.sophisticatedbackpacks.SophisticatedBackpacks;
import net.p3pp3rf1y.sophisticatedbackpacks.client.KeybindHandler;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PressBackpackKeybindAction extends TypedRegressionAction<PressBackpackKeybindAction.Arguments> {
	public record Arguments(String operation) {
	}

	public PressBackpackKeybindAction() {
		super("input.backpackKeybind", "1", Set.of(CLIENT_CAPABILITY, SophisticatedBackpacks.MOD_ID));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("operation"), description);
		String operation = requireString(args, "operation", description);
		if (!Set.of("open", "blockInteraction").contains(operation)) {
			throw new IllegalArgumentException("Invalid backpack keybind operation on " + description);
		}
		return new Arguments(operation);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> aim;
			private int deadline;

			@Override
			public RegressionActionProgress tick() {
				Minecraft minecraft = context.minecraft();
				if (minecraft.gui.screen() != null) {
					return fail("Backpack world keybind requires a closed screen");
				}
				if (args.operation().equals("open")) {
					VirtualInput.pressKey(KeybindHandler.BACKPACK_OPEN_KEYBIND);
					return RegressionActionProgress.PASSED;
				}
				BlockPos target = context.target();
				if (aim == null) {
					deadline = context.coordinatorTicks() + 100;
					aim = context.onServer(player -> {
						for (BlockPos pos : BlockPos.betweenClosed(target.offset(-3, 0, -3), target.offset(3, 0, 3))) {
							context.journal().recordBlock(player.level(), pos);
						}
						player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(target).add(0, -0.01, 0));
					});
				}
				RegressionActionProgress progress = await(aim);
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				if (minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target.below())
						&& hit.getDirection() == Direction.UP) {
					VirtualInput.pressKey(KeybindHandler.INVENTORY_INTERACTION_KEYBIND);
					return RegressionActionProgress.PASSED;
				}
				return context.coordinatorTicks() >= deadline
						? fail("Crosshair did not reach the top of the sleeping bag support block")
						: RegressionActionProgress.WAITING;
			}
		};
	}
}
