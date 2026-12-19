package net.mongomatto.cordlog.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.mongomatto.cordlog.CordLogClient;
import net.mongomatto.cordlog.CordText;

import java.util.ArrayList;
import java.util.List;

/**
 * Small coordinate overlay in the top-left corner of the screen.
 */
public final class CoordinateHud {
	private static final int MARGIN = 4;
	private static final int PADDING = 3;
	private static final int LINE_HEIGHT = 10;
	private static final int BACKGROUND = 0x90000000;
	private static final int TEXT_COLOR = 0xFFFFFF;

	private CoordinateHud() {
	}

	public static void render(DrawContext context, RenderTickCounter tickCounter) {
		MinecraftClient client = MinecraftClient.getInstance();
		ClientPlayerEntity player = client.player;
		if (player == null || !CordLogClient.config().hudEnabled
				|| client.options.hudHidden || client.getDebugHud().shouldShowDebugHud()) {
			return;
		}

		BlockPos pos = player.getBlockPos();
		String dimension = player.getWorld().getRegistryKey().getValue().toString();

		List<Text> lines = new ArrayList<>(3);
		lines.add(Text.translatable("cordlog.hud.position", pos.getX(), pos.getY(), pos.getZ()));
		lines.add(Text.translatable("cordlog.hud.facing", CordText.axis(player.getHorizontalFacing())));
		Text link = CordText.portalLink(dimension, pos.getX(), pos.getY(), pos.getZ());
		if (link != null) {
			lines.add(link);
		}

		TextRenderer font = client.textRenderer;
		int width = 0;
		for (Text line : lines) {
			width = Math.max(width, font.getWidth(line));
		}

		int left = MARGIN;
		int top = MARGIN;
		context.fill(left, top, left + width + PADDING * 2, top + lines.size() * LINE_HEIGHT + PADDING * 2 - 2, BACKGROUND);
		int y = top + PADDING;
		for (Text line : lines) {
			context.drawTextWithShadow(font, line, left + PADDING, y, TEXT_COLOR);
			y += LINE_HEIGHT;
		}
	}
}
