package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Reads the completed main target without retaining a native image across ticks. */
final class RenderedFrame {
	private RenderedFrame() {
	}

	static <T> CompletableFuture<T> read(Minecraft minecraft, Function<NativeImage, T> sample) {
		CompletableFuture<T> result = new CompletableFuture<>();
		Screenshot.takeScreenshot(minecraft.gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				result.complete(sample.apply(image));
			} catch (RuntimeException e) {
				result.completeExceptionally(e);
			}
		});
		return result;
	}

	static int rgb(NativeImage frame, int guiWidth, int guiHeight, int x, int y) {
		return argb(frame, guiWidth, guiHeight, x, y) & 0xFFFFFF;
	}

	static int argb(NativeImage frame, int guiWidth, int guiHeight, int x, int y) {
		return frame.getPixel((int) ((x + 0.5) * frame.getWidth() / guiWidth), (int) ((y + 0.5) * frame.getHeight() / guiHeight));
	}
}
