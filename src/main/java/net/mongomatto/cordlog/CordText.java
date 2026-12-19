package net.mongomatto.cordlog;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Direction;
import net.mongomatto.cordlog.data.CordEntry;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Helpers for building the chat / HUD text Cord Log shows.
 */
public final class CordText {
	public static final String OVERWORLD = "minecraft:overworld";
	public static final String NETHER = "minecraft:the_nether";
	public static final String END = "minecraft:the_end";

	private static final DateTimeFormatter DATE_FORMAT =
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

	private CordText() {
	}

	/** Gold {@code [CordLog]} prefix followed by {@code message}. */
	public static MutableText prefixed(Text message) {
		return Text.empty()
				.append(Text.literal("[CordLog] ").formatted(Formatting.GOLD))
				.append(message);
	}

	public static void chat(Text message) {
		MinecraftClient client = MinecraftClient.getInstance();
		client.inGameHud.getChatHud().addMessage(prefixed(message));
	}

	public static Text dimensionName(String dimension) {
		if (dimension == null) {
			return Text.literal("?");
		}
		return switch (dimension) {
			case OVERWORLD -> Text.translatable("cordlog.dimension.overworld");
			case NETHER -> Text.translatable("cordlog.dimension.the_nether");
			case END -> Text.translatable("cordlog.dimension.the_end");
			default -> Text.literal(dimension);
		};
	}

	public static Formatting dimensionColor(String dimension) {
		if (NETHER.equals(dimension)) {
			return Formatting.RED;
		}
		if (END.equals(dimension)) {
			return Formatting.LIGHT_PURPLE;
		}
		return Formatting.GREEN;
	}

	public static String plainCoords(int x, int y, int z) {
		return x + " " + y + " " + z;
	}

	public static Text axis(Direction direction) {
		return Text.translatable("cordlog.direction." + direction.asString());
	}

	/**
	 * The matching position in the "other" dimension (Overworld <-> Nether), or {@code null}
	 * if the dimension has no portal link (e.g. the End).
	 */
	public static Text portalLink(String dimension, int x, int y, int z) {
		if (OVERWORLD.equals(dimension)) {
			return Text.translatable("cordlog.portal.nether", Math.floorDiv(x, 8), y, Math.floorDiv(z, 8));
		}
		if (NETHER.equals(dimension)) {
			return Text.translatable("cordlog.portal.overworld", x * 8, y, z * 8);
		}
		return null;
	}

	/**
	 * One clickable line describing an entry. Clicking copies the coordinates, hovering shows details.
	 */
	public static MutableText entryLine(CordEntry entry, PlayerEntity player) {
		String coords = plainCoords(entry.x, entry.y, entry.z);

		MutableText hover = Text.empty()
				.append(Text.literal(entry.name).formatted(entry.isDeath() ? Formatting.RED : Formatting.YELLOW))
				.append("\n")
				.append(dimensionName(entry.dimension).copy().formatted(dimensionColor(entry.dimension)))
				.append("\n")
				.append(Text.literal(DATE_FORMAT.format(Instant.ofEpochMilli(entry.timestamp))).formatted(Formatting.GRAY));
		Text link = portalLink(entry.dimension, entry.x, entry.y, entry.z);
		if (link != null) {
			hover.append("\n").append(link.copy().formatted(Formatting.GRAY));
		}
		hover.append("\n\n").append(Text.translatable("cordlog.click_to_copy").formatted(Formatting.DARK_GRAY, Formatting.ITALIC));

		MutableText line = Text.empty()
				.append(Text.literal("#" + entry.id + " ").formatted(Formatting.DARK_GRAY))
				.append(Text.literal(entry.name).formatted(entry.isDeath() ? Formatting.RED : Formatting.YELLOW))
				.append(Text.literal(" " + entry.x + ", " + entry.y + ", " + entry.z).formatted(Formatting.WHITE))
				.append(Text.literal(" (").formatted(Formatting.GRAY))
				.append(dimensionName(entry.dimension).copy().formatted(dimensionColor(entry.dimension)))
				.append(Text.literal(")").formatted(Formatting.GRAY));

		if (player != null && entry.dimension != null
				&& entry.dimension.equals(player.getWorld().getRegistryKey().getValue().toString())) {
			double dx = player.getX() - (entry.x + 0.5);
			double dy = player.getY() - entry.y;
			double dz = player.getZ() - (entry.z + 0.5);
			long distance = Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
			line.append(Text.literal(" " + distance + "m").formatted(Formatting.AQUA));
		}

		return line.styled(style -> style
				.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, coords))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)));
	}
}
