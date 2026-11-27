package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.p3pp3rf1y.sophisticatedstorage.SophisticatedStorage;

import javax.annotation.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class TankFluidTransferAction extends TypedRegressionAction<TankFluidTransferAction.Arguments> {
	private static final String SIMULATE_ARGUMENT = "simulate";
	private static final String TRANSFERRED_RESULT = "transferred";
	public record Arguments(int x, int y, int z, String face, String fluid, int amount, int expected, boolean drain, boolean simulate, String moving,
			boolean named) {
	}
	public TankFluidTransferAction() {
		super("capability.tankFluid", "2", Set.of(CLIENT_CAPABILITY, SophisticatedStorage.MOD_ID));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("offset", "face", "fluid", "amount", "expected", "drain", SIMULATE_ARGUMENT, "moving", "named"), description);
		JsonObject position = new JsonObject();
		if (args.has("offset"))
			position.add("offset", args.get("offset"));
		PlaceHeldBlockAction.Arguments offset = new PlaceHeldBlockAction().parseArguments(position, description);
		String face = optionalString(args, "face", "up", description);
		if (!Set.of("up", "down", "north", "south", "east", "west").contains(face))
			throw new IllegalArgumentException("Invalid face on " + description);
		int amount = requirePositiveInt(args, "amount", description);
		String fluid = optionalString(args, "fluid", "minecraft:water", description);
		if (ResourceLocation.tryParse(fluid) == null)
			throw new IllegalArgumentException("Invalid fluid on " + description);
		String moving = optionalString(args, "moving", "", description);
		if (!moving.isEmpty())
			RegressionValueStore.requireName(moving);
		if (!moving.isEmpty() && args.has("offset"))
			throw new IllegalArgumentException("moving and offset are exclusive on " + description);
		return new Arguments(offset.x(), offset.y(), offset.z(), face, fluid, amount, optionalNonNegativeInt(args, "expected", amount, description),
				optionalBoolean(args, "drain", false, description), optionalBoolean(args, SIMULATE_ARGUMENT, false, description), moving,
				optionalBoolean(args, "named", false, description));
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return args.moving().isEmpty() ? RegressionValueContract.EMPTY : RegressionValueContract.consuming(args.moving(), RegressionValueTypes.MOVING_STORAGE);
	}
	@Override
	protected Set<String> dependencies(Arguments args) {
		return args.moving().isEmpty() ? metadata().dependencies() : Set.of(CLIENT_CAPABILITY, SophisticatedStorage.MOD_ID, "sophisticatedstorageinmotion");
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						BlockPos position = context.target().offset(args.x(), args.y(), args.z());
						if (args.moving().isEmpty())
							context.journal().recordBlock(player.serverLevel(), position);
						IFluidHandler handler = args.moving().isEmpty()
								? player.serverLevel().getBlockEntity(position) == null
										? null
										: player.serverLevel().getBlockEntity(position)
												.getCapability(ForgeCapabilities.FLUID_HANDLER, Direction.valueOf(args.face().toUpperCase(Locale.ROOT)))
												.orElse(null)
								: context.values().require(args.moving(), MovingStorageEntityHandle.class).requireServer(player)
										.getCapability(ForgeCapabilities.FLUID_HANDLER, null).orElse(null);
						if (handler == null)
							throw RegressionActionFailure.infrastructure("No native fluid capability at " + position);
						Fluid fluid = BuiltInRegistries.FLUID.getOptional(ResourceLocation.tryParse(args.fluid())).orElseThrow();
						IFluidHandler.FluidAction action = args.simulate() ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE;
						FluidStack transfer = new FluidStack(fluid, args.amount());
						if (args.named())
							transfer.getOrCreateChildTag("display").putString("Name", Component.Serializer.toJson(Component.literal("Regression fluid")));
						int transferred = args.drain() ? handler.drain(transfer, action).getAmount() : handler.fill(transfer, action);
						observe(Map.of(TRANSFERRED_RESULT, args.expected()), Map.of(TRANSFERRED_RESULT, transferred));
						if (transferred != args.expected())
							throw RegressionActionFailure.assertion("Fluid transfer: " + expectedActual());
					});
				return await(future);
			}
		};
	}
}
