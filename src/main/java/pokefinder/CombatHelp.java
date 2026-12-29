package pokefinder;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.Tameable;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.Vec3d;

import java.util.*;

// Muestra las debilidades del Pokémon que estás mirando
final class CombatHelp {
    static boolean visible = false;

    private static final String[] TYPES = {"normal", "fire", "water", "grass", "electric", "ice", "fighting",
            "poison", "ground", "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy"};
    private static final String[] NAMES = {"Normal", "Fuego", "Agua", "Planta", "Eléctrico", "Hielo", "Lucha",
            "Veneno", "Tierra", "Volador", "Psíquico", "Bicho", "Roca", "Fantasma", "Dragón", "Siniestro",
            "Acero", "Hada"};
    // Por cada tipo atacante: súper eficaz | poco eficaz | sin efecto
    private static final String[] CHART = {
            "|rock steel|ghost",
            "grass ice bug steel|fire water rock dragon|",
            "fire ground rock|water grass dragon|",
            "water ground rock|fire grass poison flying bug dragon steel|",
            "water flying|electric grass dragon|ground",
            "grass ground flying dragon|fire water ice steel|",
            "normal ice rock dark steel|poison flying psychic bug fairy|ghost",
            "grass fairy|poison ground rock ghost|steel",
            "fire electric poison rock steel|grass bug|flying",
            "grass fighting bug|electric rock steel|",
            "fighting poison|psychic steel|dark",
            "grass psychic dark|fire fighting poison flying ghost steel fairy|",
            "fire ice flying bug|fighting ground steel|",
            "psychic ghost|dark|normal",
            "dragon|steel|fairy",
            "psychic ghost|fighting dark fairy|",
            "ice rock fairy|fire water electric steel|",
            "fighting dragon dark|fire poison steel|"};

    static void register() {
        HudRenderCallback.EVENT.register((context, counter) -> draw(context));
    }

    private static float effect(int attack, String defender) {
        String[] parts = CHART[attack].split("\\|", -1);
        if (Arrays.asList(parts[0].split(" ")).contains(defender)) return 2f;
        if (Arrays.asList(parts[1].split(" ")).contains(defender)) return 0.5f;
        return Arrays.asList(parts[2].split(" ")).contains(defender) ? 0f : 1f;
    }

    // El Pokémon (que no sea tuyo) más cercano al centro de la pantalla
    private static Entity lookedAt(MinecraftClient client) {
        Vec3d eye = client.player.getEyePos();
        Vec3d look = client.player.getRotationVec(1f);
        Entity best = null;
        double bestDot = 0.95;
        for (Entity e : client.world.getEntities()) {
            if (!Registries.ENTITY_TYPE.getId(e.getType()).toString().equals("cobblemon:pokemon")) continue;
            if (e instanceof Tameable t && client.player.getUuid().equals(t.getOwnerUuid())) continue;
            Vec3d to = e.getPos().add(0, e.getHeight() / 2, 0).subtract(eye);
            if (to.length() > 32) continue;
            double dot = to.normalize().dotProduct(look);
            if (dot > bestDot) {
                bestDot = dot;
                best = e;
            }
        }
        return best;
    }

    private static String type(Object pokemon, String getter) {
        Object t = PokeFinder.call(pokemon, getter);
        if (t == null) t = PokeFinder.call(PokeFinder.call(pokemon, "getSpecies"), getter);
        return t == null ? "" : String.valueOf(PokeFinder.call(t, "getName")).toLowerCase(Locale.ROOT);
    }

    private static void draw(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!visible || client.player == null || client.world == null || client.options.hudHidden) return;
        Entity e = lookedAt(client);
        if (e == null) return;
        Object pokemon = PokeFinder.call(e, "getPokemon");
        String first = type(pokemon, "getPrimaryType");
        String second = type(pokemon, "getSecondaryType");
        if (first.isEmpty()) return;

        List<String> own = new ArrayList<>(), x4 = new ArrayList<>(), x2 = new ArrayList<>(),
                half = new ArrayList<>(), none = new ArrayList<>();
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i].equals(first) || TYPES[i].equals(second)) own.add(NAMES[i]);
            float m = effect(i, first) * (second.isEmpty() ? 1f : effect(i, second));
            if (m == 4f) x4.add(NAMES[i]);
            else if (m == 2f) x2.add(NAMES[i]);
            else if (m == 0f) none.add(NAMES[i]);
            else if (m < 1f) half.add(NAMES[i]);
        }

        int y = context.getScaledWindowHeight() / 3 * 2 - 30;
        y = line(context, client, y, e.getName().getString() + " (" + String.join("/", own) + ")", null, 0xFFFF72BE);
        y = line(context, client, y, "Usa x4: ", x4, 0xFF55FF55);
        y = line(context, client, y, "Usa x2: ", x2, 0xFFAAFFAA);
        y = line(context, client, y, "Resiste: ", half, 0xFFFFAA55);
        line(context, client, y, "Inmune: ", none, 0xFFFF5555);
    }

    // Dibuja un renglón (parte en varios si hay muchos tipos) y devuelve la siguiente altura
    private static int line(DrawContext context, MinecraftClient client, int y, String label,
                            List<String> values, int color) {
        if (values != null && values.isEmpty()) return y;
        String text = values == null ? label : label + String.join(", ", values);
        for (var part : client.textRenderer.wrapLines(net.minecraft.text.Text.literal(text), 170)) {
            int x = context.getScaledWindowWidth() - 178;
            context.fill(x - 4, y - 1, x + 174, y + 10, 0xA0000000);
            context.drawTextWithShadow(client.textRenderer, part, x, y, color);
            y += 11;
        }
        return y;
    }
}
