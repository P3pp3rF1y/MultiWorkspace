package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;

public final class FluidOrientationFixtures {
	private static final Identifier PACK_LOCATION = id("regression_packs/fluid_orientation");
	static final String PACK_ID = "mod/" + PACK_LOCATION;
	static final Identifier SPRITE = Identifier.withDefaultNamespace("block/magenta_concrete");
	private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, DevClientAutomation.MOD_ID);
	static final DeferredHolder<Fluid, BaseFlowingFluid> ORIENTATION = FLUIDS.register("orientation_probe", FluidOrientationFixtures::newProbe);
	static final DeferredHolder<Fluid, BaseFlowingFluid> GASEOUS = FLUIDS.register("gaseous_probe", FluidOrientationFixtures::newProbe);

	private FluidOrientationFixtures() {
	}

	public static void register(IEventBus modBus) {
		FLUIDS.register(modBus);
		modBus.addListener(FluidOrientationFixtures::registerPack);
		modBus.addListener(FluidOrientationFixtures::registerModels);
	}

	private static BaseFlowingFluid newProbe() {
		return new BaseFlowingFluid(Fluid.Properties.of().lightEmission(10), null);
	}

	private static void registerPack(AddPackFindersEvent event) {
		event.addPackFinders(PACK_LOCATION, PackType.SERVER_DATA, Component.literal("Dev regression fluid orientation"), PackSource.FEATURE, false,
				Pack.Position.TOP);
	}

	private static void registerModels(RegisterFluidModelsEvent event) {
		Material sprite = new Material(SPRITE);
		FluidModel.Unbaked model = new FluidModel.Unbaked(sprite, sprite, null, null, null);
		event.register(ORIENTATION.get(), model);
		event.register(GASEOUS.get(), model);
	}

	static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(DevClientAutomation.MOD_ID, path);
	}
}
