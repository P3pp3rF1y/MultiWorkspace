package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class SetFluidOrientationPackAction extends TypedRegressionAction<Boolean> {
	private static final Identifier RESOURCE = FluidOrientationFixtures.id("orientation_pack_selection");

	public SetFluidOrientationPackAction() {
		super("fixture.fluidOrientationPack", "1", Set.of(CLIENT_CAPABILITY));
		RegressionMutationJournal.registerExternalResourceCleaner(RESOURCE, (player, state, update) -> {
			ListTag list = state.getListOrEmpty("selected");
			List<String> original = new ArrayList<>();
			for (int i = 0; i < list.size(); i++) {
				original.add(list.getStringOr(i, ""));
			}
			MinecraftServer server = player.level().getServer();
			if (!selected(server).equals(original) || !tagsMatch(original.contains(FluidOrientationFixtures.PACK_ID))) {
				boolean tagged = original.contains(FluidOrientationFixtures.PACK_ID);
				CompletableFuture<Void> client = new CompletableFuture<>();
				Consumer<TagsUpdatedEvent.ClientPacketReceived> listener = clientReceipt(tagged, client);
				NeoForge.EVENT_BUS.addListener(listener);
				try {
					reload(server, original, tagged);
					client.orTimeout(10, TimeUnit.SECONDS).join();
				} finally {
					NeoForge.EVENT_BUS.unregister(listener);
				}
			}
		});
	}

	@Override
	protected Boolean parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("tagged"), description);
		if (!args.has("tagged"))
			throw new IllegalArgumentException("Expected tagged on " + description);
		return optionalBoolean(args, "tagged", false, description);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Boolean tagged) {
		return new TickRegressionActionExecution(context) {
			private final CompletableFuture<Void> client = new CompletableFuture<>();
			@Nullable
			private CompletableFuture<Void> completion;

			@Override
			public RegressionActionProgress tick() {
				if (completion == null) {
					Consumer<TagsUpdatedEvent.ClientPacketReceived> listener = clientReceipt(tagged, client);
					NeoForge.EVENT_BUS.addListener(listener);
					context.registerClientRestoration("orientation-pack-tag-listener-" + tagged, () -> NeoForge.EVENT_BUS.unregister(listener));
					completion = context.onServerMutation(player -> changePack(context, player, tagged)).thenCompose(ignored -> client);
				}
				return await(completion);
			}
		};
	}

	private static void changePack(RegressionExecutionContext context, ServerPlayer player, boolean tagged) {
		MinecraftServer server = player.level().getServer();
		String world = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
		if (!DisposableRuntime.isConfiguredWorldName(world)) {
			throw RegressionActionFailure.infrastructure("Fluid-orientation reload only operates on an owned automation world");
		}
		List<String> before = selected(server);
		if (!server.getPackRepository().getAvailableIds().contains(FluidOrientationFixtures.PACK_ID)
				|| before.contains(FluidOrientationFixtures.PACK_ID) == tagged || !tagsMatch(!tagged)) {
			throw RegressionActionFailure.assertion("Orientation fixture needs the discovered pack and the opposite initial selection: " + before);
		}
		if (tagged) {
			ListTag list = new ListTag();
			before.forEach(id -> list.add(StringTag.valueOf(id)));
			CompoundTag snapshot = new CompoundTag();
			snapshot.put("selected", list);
			context.journal().recordExternalResource(RESOURCE, snapshot);
		}
		List<String> after = new ArrayList<>(before);
		if (tagged) {
			after.add(FluidOrientationFixtures.PACK_ID);
		} else {
			after.remove(FluidOrientationFixtures.PACK_ID);
		}
		reload(server, after, tagged);
	}

	private static void reload(MinecraftServer server, List<String> packIds, boolean tagged) {
		// The exact server method pumps its own task queue when called on the server thread.
		server.reloadResources(packIds).join();
		if (!selected(server).equals(packIds) || !tagsMatch(tagged)) {
			throw RegressionActionFailure.assertion("Reload did not apply the requested selected packs and fluid tags");
		}
	}

	private static List<String> selected(MinecraftServer server) {
		return List.copyOf(server.getPackRepository().getSelectedIds());
	}

	private static Consumer<TagsUpdatedEvent.ClientPacketReceived> clientReceipt(boolean tagged, CompletableFuture<Void> client) {
		return event -> {
			// Singleplayer static holders are shared. Require the actual client tag packet as well as holder membership.
			if (!event.shouldUpdateStaticData() && tagsMatch(tagged)) {
				client.complete(null);
			}
		};
	}

	static boolean tagsMatch(boolean tagged) {
		return FluidOrientationFixtures.ORIENTATION.get().builtInRegistryHolder().is(Tags.Fluids.LIGHTER_THAN_AIR) == tagged
				&& !FluidOrientationFixtures.ORIENTATION.get().builtInRegistryHolder().is(Tags.Fluids.GASEOUS)
				&& !FluidOrientationFixtures.GASEOUS.get().builtInRegistryHolder().is(Tags.Fluids.LIGHTER_THAN_AIR)
				&& FluidOrientationFixtures.GASEOUS.get().builtInRegistryHolder().is(Tags.Fluids.GASEOUS);
	}
}
