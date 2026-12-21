package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler;
import net.p3pp3rf1y.devclientautomation.platform.neoforge.NeoForgeLoadedModLookup;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class AssertReliquaryCuriosAction extends TypedRegressionAction<Boolean> {
	private static final Identifier RESOURCE = Identifier.parse("devclientautomation:reliquary_curios_body");
	private static final Identifier CLOAK = Identifier.parse("reliquary:twilight_cloak");
	private static final Identifier ENABLED = Identifier.parse("reliquary:enabled");
	private static final String API = "top.theillusivec4.curios.api.CuriosApi";
	private static final String WRAPPER = "reliquary.compat.curios.CuriosBaubleItemWrapper";
	private static final String VERSION = "18.0.0-beta.2+26.4";

	public AssertReliquaryCuriosAction() {
		super("assert.reliquaryCurios", "1", Set.of(CLIENT_CAPABILITY));
		RegressionMutationJournal.registerExternalResourceCleaner(RESOURCE, (player, snapshot, update) -> restoreBody(player, snapshot));
	}

	@Override
	protected Boolean parseArguments(JsonObject args, String description) {
		requireNoArguments(args, description);
		return true;
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Boolean ignored) {
		return new Execution(context);
	}

	private enum Phase {
		SETUP, DARK, SHIFT, ENABLED, UNWORN, WORN, CLEARED
	}

	private static final class Execution extends TickRegressionActionExecution {
		private final BlockPos feet;
		private final LocalPlayer client;
		private final ClientLevel clientLevel;
		private final MinecraftServer server;
		private final String fixtureName = "automation-cloak-" + UUID.randomUUID();
		private final int deadline;
		private final Minecraft minecraft;
		private Phase phase = Phase.SETUP;
		@Nullable
		private CompletableFuture<Void> mutation;
		@Nullable
		private CompletableFuture<Sample> read;
		@Nullable
		private ServerPlayer boundPlayer;
		@Nullable
		private ServerLevel boundLevel;
		private ItemStack fixture = ItemStack.EMPTY;
		private ItemStack expected = ItemStack.EMPTY;
		private CompoundTag snapshot = new CompoundTag();
		private int activationDeadline;

		private Execution(RegressionExecutionContext context) {
			super(context);
			minecraft = context.minecraft();
			if (minecraft.player == null || minecraft.level == null || minecraft.getSingleplayerServer() == null) {
				throw RegressionActionFailure.infrastructure("Curios proof requires a loaded integrated world");
			}
			client = minecraft.player;
			clientLevel = minecraft.level;
			server = minecraft.getSingleplayerServer();
			feet = context.standingPosition();
			deadline = context.coordinatorTicks() + 260;
		}

		@Override
		public RegressionActionProgress tick() {
			if (minecraft.player != client || minecraft.level != clientLevel || minecraft.getSingleplayerServer() != server
					|| !client.blockPosition().equals(feet)) {
				return fail("Curios client player, level, server, or position changed");
			}
			if (context.coordinatorTicks() >= deadline
					|| ((phase == Phase.SHIFT || phase == Phase.ENABLED) && context.coordinatorTicks() >= activationDeadline)) {
				return failAssertion("Curios proof timed out in " + phase + "; see last paired observation");
			}
			if (mutation != null) {
				RegressionActionProgress result = await(mutation);
				if (result != RegressionActionProgress.PASSED) {
					return result;
				}
				mutation = null;
			}
			if (phase == Phase.SETUP) {
				boolean shiftWasDown = minecraft.options.keyShift.isDown();
				if (shiftWasDown || client.containerMenu != client.inventoryMenu) {
					return fail("Curios proof requires an idle client with Shift released");
				}
				context.registerClientRestoration("reliquary-curios-shift", () -> minecraft.options.keyShift.setDown(shiftWasDown));
				mutate(Phase.DARK, this::prepare);
				return RegressionActionProgress.WAITING;
			}
			if (read == null) {
				read = context.onServerResult(player -> {
					requireBound(player);
					return sample(player);
				});
			}
			RegressionActionProgress status = await(read);
			if (status != RegressionActionProgress.PASSED) {
				return status;
			}
			Sample authoritative = read.join();
			read = null;
			Sample local = sample(client);
			observe(phase.name(), "server=" + authoritative + "; client=" + local);
			if (!serverDark(authoritative)) {
				return phase == Phase.DARK ? RegressionActionProgress.WAITING : failAssertion("Curios server fixture is no longer dark");
			}
			switch (phase) {
				case DARK -> {
					if (ready(fixtureName, authoritative, local)) {
						minecraft.options.keyShift.setDown(true);
						activationDeadline = context.coordinatorTicks() + 100;
						phase = Phase.SHIFT;
					}
				}
				case SHIFT -> {
					if (authoritative.shift() && ready(fixtureName, authoritative, local) && minecraft.gameMode != null
							&& client.containerMenu == client.inventoryMenu && minecraft.gui.screen() == null
							&& !client.getCooldowns().isOnCooldown(client.getMainHandItem())) {
						phase = Phase.ENABLED;
						minecraft.gameMode.useItem(client, InteractionHand.MAIN_HAND);
					}
				}
				case ENABLED -> {
					if (activated(fixtureName, authoritative, local)) {
						mutate(Phase.UNWORN, player -> {
							if (player.getMainHandItem() != fixture || !enabled(fixture) || !player.isShiftKeyDown()) {
								throw RegressionActionFailure.assertion("Enabled fixture or server Shift changed before removal");
							}
							player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
							player.inventoryMenu.broadcastChanges();
						});
					}
				}
				case UNWORN -> {
					minecraft.options.keyShift.setDown(false);
					if (!authoritative.shift() && clear(authoritative, local)) {
						mutate(Phase.WORN, player -> {
							if (!clear(sample(player)) || player.isShiftKeyDown()) {
								throw RegressionActionFailure.assertion("Unworn server state changed before insertion");
							}
							Slot body = slot(player, "body");
							requireValid(body, fixture);
							expected = fixture.copy();
							snapshot = snapshot(player, expected);
							context.journal().recordExternalResource(RESOURCE, snapshot);
							body.set(fixture);
						});
					}
				}
				case WORN -> {
					if (worn(expected, authoritative, local)) {
						mutate(Phase.CLEARED, player -> restoreBody(player, snapshot));
					}
				}
				case CLEARED -> {
					if (clear(authoritative, local)) {
						return RegressionActionProgress.PASSED;
					}
				}
				default -> throw new IllegalStateException("Unexpected Curios proof phase " + phase);
			}
			return RegressionActionProgress.WAITING;
		}

		private void mutate(Phase next, Consumer<ServerPlayer> task) {
			phase = next;
			mutation = context.onServerMutation(player -> {
				if (next != Phase.DARK) {
					requireBound(player);
				}
				task.accept(player);
			});
		}

		private void requireBound(ServerPlayer player) {
			if (player != boundPlayer || player.level() != boundLevel || player.level().getServer() != server || !player.blockPosition().equals(feet)) {
				throw RegressionActionFailure.infrastructure("Curios server player, level, server, or position changed");
			}
		}

		private void prepare(ServerPlayer player) {
			requireOwned(player);
			if (player.level().getServer() != server || !player.getUUID().equals(client.getUUID()) || !player.blockPosition().equals(feet)
					|| player.isCreative() || player.isSpectator() || player.hasEffect(MobEffects.INVISIBILITY) || ordinaryCloak(player)
					|| !player.getMainHandItem().isEmpty()) {
				throw RegressionActionFailure.assertion("Curios fixture needs the bound, empty-handed Survival player without a cloak or invisibility");
			}
			boundPlayer = player;
			boundLevel = player.level();
			verifyCapability(player, Identifier.parse("reliquary:fortune_coin"), "necklace");
			verifyCapability(player, Identifier.parse("reliquary:mob_charm_belt"), "belt");
			fixture = verifyCapability(player, CLOAK, "body");
			fixture.set(DataComponents.CUSTOM_NAME, Component.literal(fixtureName));
			if (enabled(fixture)) {
				throw RegressionActionFailure.assertion("Fresh Twilight Cloak is already enabled");
			}
			for (int x = -1; x <= 1; x++) {
				for (int z = -1; z <= 1; z++) {
					for (int y = 0; y <= 2; y++) {
						if (x != 0 || z != 0 || y == 2) {
							BlockPos block = feet.offset(x, y, z);
							context.journal().recordBlock(player.level(), block);
							player.level().setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
						}
					}
				}
			}
			player.setItemInHand(InteractionHand.MAIN_HAND, fixture);
			player.inventoryMenu.broadcastChanges();
		}

	}

	record Sample(int light, boolean shift, boolean enabledHand, String handName, boolean ordinaryCloak, ItemStack body, boolean invisible) {
	}

	static boolean serverDark(Sample server) {
		return server.light() == 0;
	}

	static boolean ready(String fixtureName, Sample server, Sample client) {
		return fixtureName.equals(server.handName()) && fixtureName.equals(client.handName()) && !server.enabledHand() && !client.enabledHand()
				&& !server.invisible() && !client.invisible() && server.body().isEmpty() && client.body().isEmpty();
	}

	static boolean activated(String fixtureName, Sample server, Sample client) {
		return server.shift() && server.enabledHand() && server.invisible() && fixtureName.equals(server.handName()) && client.enabledHand()
				&& client.invisible() && fixtureName.equals(client.handName());
	}

	static boolean worn(ItemStack expected, Sample server, Sample client) {
		return !server.ordinaryCloak() && !client.ordinaryCloak() && server.invisible() && client.invisible() && ItemStack.matches(expected, server.body())
				&& ItemStack.matches(expected, client.body());
	}

	private static Sample sample(Player player) {
		ItemStack hand = player.getMainHandItem();
		boolean cloak = hand.is(BuiltInRegistries.ITEM.getValue(CLOAK));
		return new Sample(player.level().getMaxLocalRawBrightness(player.blockPosition()), player.isShiftKeyDown(), cloak && enabled(hand),
				cloak ? hand.getHoverName().getString() : "", ordinaryCloak(player), slot(player, "body").current().copy(),
				player.hasEffect(MobEffects.INVISIBILITY));
	}

	static boolean clear(Sample server, Sample client) {
		return clear(server) && clear(client);
	}

	private static boolean clear(Sample sample) {
		return !sample.ordinaryCloak() && sample.body().isEmpty() && !sample.invisible();
	}

	private static boolean enabled(ItemStack stack) {
		DataComponentType<?> component = BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(ENABLED);
		if (component == null) {
			throw RegressionActionFailure.infrastructure("Missing Reliquary enabled component");
		}
		return Boolean.TRUE.equals(stack.get(component));
	}

	private static boolean ordinaryCloak(Player player) {
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			if (player.getInventory().getItem(i).is(BuiltInRegistries.ITEM.getValue(CLOAK))) {
				return true;
			}
		}
		return false;
	}

	private static ItemStack verifyCapability(ServerPlayer player, Identifier item, String id) {
		ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(item));
		Object capability = optional(invokeStatic("getCurio", ItemStack.class, stack), "Missing Reliquary Curios capability for " + item);
		if (!capability.getClass().getName().equals(WRAPPER)) {
			throw RegressionActionFailure.assertion("Wrong Curios capability for " + item + ": " + capability.getClass().getName());
		}
		requireValid(slot(player, id), stack);
		return stack;
	}

	private static void requireValid(Slot slot, ItemStack stack) {
		if (!slot.current().isEmpty() || !slot.handler().isValid(0, ItemResource.of(stack))) {
			throw RegressionActionFailure.assertion("Curios functional " + slot.id() + "/0 is occupied or rejects " + stack);
		}
	}

	private static Slot slot(Player player, String id) {
		Object inventory = optional(invokeStatic("getCuriosInventory", LivingEntity.class, player), "Missing Curios inventory");
		Object stacks = optional(invoke(inventory, "getStacksHandler", new Class<?>[]{String.class}, id), "Missing Curios slot " + id);
		if (!(invoke(stacks, "getStacks", new Class<?>[0]) instanceof ItemStacksResourceHandler handler) || handler.size() < 1) {
			throw RegressionActionFailure.assertion("Missing functional Curios slot " + id + "/0");
		}
		return new Slot(inventory, id, handler);
	}

	private record Slot(Object inventory, String id, ItemStacksResourceHandler handler) {
		ItemStack current() {
			if (invoke(handler, "getStackInSlot", new Class<?>[]{int.class}, 0) instanceof ItemStack stack) {
				return stack;
			}
			throw RegressionActionFailure.infrastructure("Curios slot did not return an ItemStack");
		}

		void set(ItemStack stack) {
			invoke(inventory, "setEquippedCurio", new Class<?>[]{String.class, int.class, ItemStack.class}, id, 0, stack);
		}
	}

	private static Object optional(@Nullable Object result, String failure) {
		if (result instanceof Optional<?> optional && optional.isPresent()) {
			return optional.get();
		}
		throw RegressionActionFailure.assertion(failure);
	}

	private static Object invokeStatic(String name, Class<?> parameter, Object value) {
		try {
			return Class.forName(API).getMethod(name, parameter).invoke(null, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Unable to read Curios " + name, e);
		}
	}

	@Nullable
	private static Object invoke(Object target, String name, Class<?>[] parameters, Object... args) {
		try {
			return target.getClass().getMethod(name, parameters).invoke(target, args);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Unable to access Curios " + name, e);
		}
	}

	private static CompoundTag snapshot(ServerPlayer player, ItemStack expected) {
		CompoundTag snapshot = new CompoundTag();
		snapshot.putString("player", player.getUUID().toString());
		snapshot.putString("world", requireOwned(player));
		snapshot.putString("dimension", player.level().dimension().identifier().toString());
		snapshot.putString("stack",
				ItemStack.CODEC.encodeStart(player.level().registryAccess().createSerializationContext(JsonOps.INSTANCE), expected).getOrThrow().toString());
		return snapshot;
	}

	private static void restoreBody(ServerPlayer player, CompoundTag snapshot) {
		if (!player.getUUID().toString().equals(snapshot.getStringOr("player", "")) || !requireOwned(player).equals(snapshot.getStringOr("world", ""))
				|| !player.level().dimension().identifier().toString().equals(snapshot.getStringOr("dimension", ""))) {
			throw RegressionActionFailure.infrastructure("Refusing Curios cleanup in a different player, world, or dimension");
		}
		Slot body = slot(player, "body");
		ItemStack current = body.current();
		if (current.isEmpty()) {
			return;
		}
		ItemStack expected = ItemStack.CODEC
				.parse(player.level().registryAccess().createSerializationContext(JsonOps.INSTANCE), JsonParser.parseString(snapshot.getStringOr("stack", "")))
				.getOrThrow();
		clearFixture(current, expected, body::set);
	}

	static void clearFixture(ItemStack current, ItemStack expected, Consumer<ItemStack> set) {
		if (!current.isEmpty()) {
			if (!ItemStack.matches(current, expected)) {
				throw RegressionActionFailure.assertion("Refusing to overwrite a replacement Curios body/0 stack");
			}
			set.accept(ItemStack.EMPTY);
		}
	}

	private static String requireOwned(ServerPlayer player) {
		String world = player.level().getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
		if (!DisposableRuntime.isConfiguredWorldName(world) || NeoForgeLoadedModLookup.version("curios").filter(VERSION::equals).isEmpty()) {
			throw RegressionActionFailure.infrastructure("Curios proof requires the owned disposable world and loaded Curios " + VERSION);
		}
		return world;
	}
}
