package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class TransferMountedTankFluidAction extends TypedRegressionAction<TransferMountedTankFluidAction.Arguments> {
	public record Arguments(String ref, String mode, String fluid, int amount, int expected, int portable) {
	}
	public TransferMountedTankFluidAction() {
		super("capability.mountedTankFluid", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "mode", "fluid", "amount", "expected", "portable"), description);
		String mode = requireString(args, "mode", description);
		if (!Set.of("fill", "drain", "simulateFill", "simulateDrain").contains(mode))
			throw new IllegalArgumentException("Invalid mounted fluid mode");
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), mode, requireString(args, "fluid", description),
				requirePositiveInt(args, "amount", description), requireNonNegativeInt(args, "expected", description),
				optionalNonNegativeInt(args, "portable", 0, description));
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						IFluidHandler handler = args.portable() == 0
								? context.values().require(args.ref(), MountedTankHandle.class).requireServer(player).getContraption().getStorage().getFluids()
								: player.serverLevel().getBlockEntity(context.target().south(2)).getCapability(ForgeCapabilities.FLUID_HANDLER, Direction.NORTH)
										.orElse(null);
						if (handler == null)
							throw RegressionActionFailure.assertion("Portable fluid interface exposes no fluid capability");
						FluidStack fluid = new FluidStack(BuiltInRegistries.FLUID.get(new ResourceLocation(args.fluid())), args.amount());
						fluid.getOrCreateChildTag("display").putString("Name", Component.Serializer.toJson(Component.literal("Regression fluid")));
						IFluidHandler.FluidAction action = args.mode().startsWith("simulate")
								? IFluidHandler.FluidAction.SIMULATE
								: IFluidHandler.FluidAction.EXECUTE;
						int transferred = args.mode().toLowerCase(Locale.ROOT).endsWith("drain")
								? handler.drain(fluid, action).getAmount()
								: handler.fill(fluid, action);
						if (transferred != args.expected())
							throw RegressionActionFailure.assertion("Mounted fluid transferred " + transferred + ", expected " + args.expected());
					});
				return await(future);
			}
		};
	}
}
