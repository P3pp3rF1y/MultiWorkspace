package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.p3pp3rf1y.devclientautomation.compat.create.CreateTrainRegressionCompat;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class AssembleCreateTrainAction extends TypedRegressionAction<AssembleCreateTrainAction.Arguments> {
	private static final int WAIT_TICKS = 160;

	public record Arguments(String ref, String saveAs) {
	}

	public AssembleCreateTrainAction() {
		super("create.assembleTrain", "1", Set.of(CLIENT_CAPABILITY, "create"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "saveAs"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				RegressionValueStore.requireName(requireString(args, "saveAs", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.TRAIN_RIG)
				.and(RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.CARRIAGE));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		CreateTrainRig rig = context.values().require(args.ref(), CreateTrainRig.class);
		return new TickRegressionActionExecution(context) {
			private final int deadline = context.coordinatorTicks() + WAIT_TICKS;
			@Nullable
			private CompletableFuture<Train> assembly;
			@Nullable
			private CompletableFuture<CreateCarriageHandle> observation;
			@Nullable
			private Train train;

			@Override
			public RegressionActionProgress tick() {
				if (train == null) {
					if (assembly == null) {
						assembly = context.onServerResult(player -> tryAssemble(context, player, rig));
					}
					if (!assembly.isDone()) {
						return RegressionActionProgress.WAITING;
					}
					train = assembly.join();
					if (train == null) {
						assembly = null;
						return pending("The fixture station did not resolve its native track graph");
					}
				}
				if (observation == null) {
					Train assembled = train;
					observation = context.onServerResult(player -> findCarriage(player.level(), rig, assembled));
				}
				if (!observation.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				CreateCarriageHandle handle = observation.join();
				if (handle == null) {
					observation = null;
					return pending("The station train did not create its live carriage entity");
				}
				context.values().put(args.saveAs(), CreateCarriageHandle.class, handle);
				return RegressionActionProgress.PASSED;
			}

			private RegressionActionProgress pending(String detail) {
				return context.coordinatorTicks() < deadline ? RegressionActionProgress.WAITING : failAssertion(detail);
			}
		};
	}

	@Nullable
	private static Train tryAssemble(RegressionExecutionContext context, ServerPlayer player, CreateTrainRig rig) {
		ServerLevel level = rig.requireLevel(player);
		StationBlockEntity station = CreateTrainRig.requireStation(level, rig.station());
		GlobalStation point = station.getStation();
		if (point == null || !station.edgePoint.hasValidTrack()) {
			return null;
		}
		TrackGraphLocation location = station.edgePoint.determineGraphLocation();
		if (location == null) {
			return null;
		}
		if (point.getNearestTrain() != null || Create.RAILWAYS.trains.values().stream().anyMatch(train -> train.graph == location.graph)) {
			throw RegressionActionFailure.infrastructure("Refusing to assemble on an occupied Create fixture graph");
		}
		UUID owner = player.getUUID();
		Set<UUID> existingTrains = Set.copyOf(Create.RAILWAYS.trains.keySet());
		Train candidate = null;
		Throwable primaryFailure = null;
		try {
			if (!station.enterAssemblyMode(player)) {
				throw RegressionActionFailure.assertion("Create fixture station could not enter assembly mode");
			}
			station.assemble(owner);
		} catch (RuntimeException | Error failure) {
			primaryFailure = failure;
			throw failure;
		} finally {
			try {
				candidate = point.getPresentTrain();
				if (candidate != null && owner.equals(candidate.owner) && !existingTrains.contains(candidate.id) && candidate.graph == location.graph) {
					CompoundTag state = new CompoundTag();
					state.store("owner", UUIDUtil.CODEC, owner);
					state.store("train", UUIDUtil.CODEC, candidate.id);
					context.journal().updateExternalResource(rig.resourceId(), state, unrecorded -> CreateTrainRegressionCompat.clean(player, unrecorded));
				} else {
					candidate = null;
				}
			} catch (RuntimeException | Error claimFailure) {
				if (primaryFailure == null) {
					primaryFailure = claimFailure;
					throw claimFailure;
				}
				if (claimFailure != primaryFailure) {
					primaryFailure.addSuppressed(claimFailure);
				}
			} finally {
				try {
					station.exitAssemblyMode();
				} catch (RuntimeException | Error exitFailure) {
					if (primaryFailure == null) {
						throw exitFailure;
					}
					if (exitFailure != primaryFailure) {
						primaryFailure.addSuppressed(exitFailure);
					}
				}
			}
		}
		if (candidate == null || Create.RAILWAYS.trains.get(candidate.id) != candidate || candidate.carriages.size() != 1) {
			throw RegressionActionFailure.assertion("Create fixture station did not assemble exactly one train carriage");
		}
		return candidate;
	}

	@Nullable
	private static CreateCarriageHandle findCarriage(ServerLevel level, CreateTrainRig rig, Train train) {
		if (Create.RAILWAYS.trains.get(train.id) != train) {
			throw RegressionActionFailure.assertion("Create fixture train disappeared before its carriage was observed");
		}
		CarriageContraptionEntity entity = train.carriages.getFirst().anyAvailableEntity();
		if (entity == null || !entity.isAlive() || entity.level() != level || !level.dimension().equals(rig.dimension())) {
			return null;
		}
		return new CreateCarriageHandle(entity.getUUID(), rig.dimension());
	}
}
