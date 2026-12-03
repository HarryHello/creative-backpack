package io.github.harryhello.creativebackpack.client;

import java.util.HashMap;
import java.util.Map;
import io.github.harryhello.creativebackpack.BackpackRecipes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.item.ItemStack;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** Compact, server-approved counts only; no modified item data is sent to the recipe book. */
public final class ClientRecipeMaterials {
    private ClientRecipeMaterials() {}
    private static Object screen;
    private static RecipeBookMenu<?, ?> menu;
    private static final Map<Integer, Integer> staged = new HashMap<>();
    private static Map<Integer, Integer> known = Map.of();
    private static String fingerprint = "";
    private static long nextRequest, revision;

    static void tick(Minecraft game) {
        RecipeBookMenu<?, ?> current = null;
        if (BackpackKey.connected() && game.player != null && !(game.screen instanceof BackpackScreen)
            && game.screen instanceof RecipeUpdateListener listener && listener.getRecipeBookComponent().isVisible()
            && game.player.containerMenu instanceof RecipeBookMenu<?, ?> candidate
            && BackpackRecipes.hasEmptyInputs(candidate)) {
            current = candidate;
        }
        if (current != menu || game.screen != screen) {
            screen = game.screen;
            menu = current;
            fingerprint = "";
            staged.clear();
            known = Map.of();
            revision++;
            nextRequest = 0;
        }
        if (menu != null && Util.getMillis() >= nextRequest) {
            nextRequest = Util.getMillis() + 1500;
            BackpackKey.send(new Action(RECIPE_MATERIALS, 0, menu.containerId, 0, false, ItemStack.EMPTY, fingerprint));
        }
    }

    public static long revision() { return revision; }

    public static void include(RecipeBookMenu<?, ?> bookMenu, StackedContents contents) {
        if (menu != bookMenu || !BackpackRecipes.hasEmptyInputs(bookMenu)) return;
        known.forEach((id, count) -> {
            int key = id;
            contents.contents.put(key, contents.contents.get(key) + count);
        });
    }

    static boolean accept(Stock packet) {
        if (packet.kind() != RECIPE_RESET && packet.kind() != RECIPE_BATCH && packet.kind() != RECIPE_END) return false;
        if (menu == null || menu.containerId != packet.session()) return true;
        switch (packet.kind()) {
            case RECIPE_RESET -> staged.clear();
            case RECIPE_BATCH -> {
                for (String part : packet.count().split(";")) {
                    int separator = part.indexOf(':');
                    if (separator < 1) continue;
                    try {
                        int id = Integer.parseInt(part.substring(0, separator));
                        int count = Integer.parseInt(part.substring(separator + 1));
                        if (id > 0 && id < BuiltInRegistries.ITEM.size() && count > 0 && count <= 576) staged.put(id, count);
                    } catch (NumberFormatException ignored) { /* malformed entry is not a recipe input */ }
                }
            }
            case RECIPE_END -> {
                fingerprint = packet.count();
                if (!known.equals(staged)) {
                    known = Map.copyOf(staged);
                    revision++;
                }
            }
            default -> {}
        }
        return true;
    }
}
