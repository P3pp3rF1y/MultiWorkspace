package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.ContraptionHandlerClient;
import net.createmod.catnip.data.Couple;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;

import java.util.Set;

public final class UseMountedTankAction extends TypedRegressionAction<UseMountedTankAction.Arguments> {
	public record Arguments(String ref, int segment) {
	}
	public UseMountedTankAction() {
		super("player.useMountedTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "segment"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), requireNonNegativeInt(args, "segment", description));
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private int deadline = -1;
			private int clickedAt = -1;
			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 100;
				if (clickedAt >= 0)
					return context.coordinatorTicks() > clickedAt ? RegressionActionProgress.PASSED : RegressionActionProgress.WAITING;
				if (context.minecraft().screen != null || context.minecraft().getOverlay() != null)
					return context.coordinatorTicks() >= deadline
							? fail("Client screen did not close before mounted interaction")
							: RegressionActionProgress.WAITING;
				MountedTankHandle handle = context.values().require(args.ref(), MountedTankHandle.class);
				for (Entity candidate : context.minecraft().level.entitiesForRendering()) {
					if (candidate.getUUID().equals(handle.id()) && candidate instanceof AbstractContraptionEntity entity) {
						if (args.segment() >= handle.rig().height())
							return fail("Segment outside original column");
						BlockPos local = handle.rig().source().above(args.segment()).subtract(entity.getContraption().anchor);
						LocalPlayer player = context.minecraft().player;
						Vec3 center = Vec3.atCenterOf(local);
						Vec3 towardPlayer = entity.toLocalVector(player.getEyePosition(), 1).subtract(center);
						Vec3 face = Math.abs(towardPlayer.x) >= Math.abs(towardPlayer.z)
								? center.add(Math.copySign(0.499, towardPlayer.x), 0, 0)
								: center.add(0, 0, Math.copySign(0.499, towardPlayer.z));
						player.lookAt(EntityAnchorArgument.Anchor.EYES, entity.toGlobalVector(face, 1));
						Couple<Vec3> ray = ContraptionHandlerClient.getRayInputs(player);
						BlockHitResult hit = ContraptionHandlerClient.rayTraceContraption(ray.getFirst(), ray.getSecond(), entity);
						if (hit != null && hit.getBlockPos().equals(local)) {
							VirtualInput.pressMouseButton(1);
							VirtualInput.releaseMouseButton();
							clickedAt = context.coordinatorTicks();
							return RegressionActionProgress.WAITING;
						}
					}
				}
				return context.coordinatorTicks() >= deadline
						? failAssertion("Client targeting did not reach the selected mounted tank segment")
						: RegressionActionProgress.WAITING;
			}
		};
	}
}
