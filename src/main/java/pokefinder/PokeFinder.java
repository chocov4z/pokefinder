package pokefinder;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.*;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.Tameable;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class PokeFinder implements ClientModInitializer {
    // Estado de la búsqueda
    static final Set<String> whitelist = new TreeSet<>();
    static final Set<String> blacklist = new TreeSet<>();
    static boolean allMode = false; // true: todos menos la blacklist
    static int range = 128;
    static boolean shinyOnly = false;
    static boolean active = false;

    static boolean allLines = true, shinyAlert = true, legendAlert = false, hud = true;
    static final LinkedList<String> history = new LinkedList<>();

    private record Found(Entity entity, boolean shiny, boolean legend) {
        int color() {
            return shiny ? 0xFFFFD700 : legend ? 0xFFC060FF : 0xFFFF5050;
        }
    }

    private static final List<Found> targets = new ArrayList<>(); // del más cercano al más lejano
    private static final Set<UUID> notified = new HashSet<>();
    private int ticks;

    @Override
    public void onInitializeClient() {
        load();
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokefinder.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.pokefinder"));

        KeyBinding toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "PokeFinder: activar/detener", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.pokefinder"));
        KeyBinding helpKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "PokeFinder: ayuda de combate", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "category.pokefinder"));
        CombatHelp.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                if (active) stop(); else start();
                if (client.player != null) client.player.sendMessage(
                        Text.literal("PokeFinder: " + (active ? "ACTIVADO" : "detenido (o lista vacía)")), true);
            }
            while (helpKey.wasPressed()) {
                CombatHelp.visible = !CombatHelp.visible;
                if (client.player != null) client.player.sendMessage(
                        Text.literal("Ayuda de combate: " + (CombatHelp.visible ? "SÍ" : "NO")), true);
            }
            while (key.wasPressed()) client.setScreen(new FinderScreen());
            if (client.world == null || client.player == null) {
                stop();
                return;
            }
            if (active && ++ticks % 10 == 0) scan(client);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(PokeFinder::drawLines);
        HudRenderCallback.EVENT.register((context, counter) -> drawHud(context));
    }

    static void start() {
        stop();
        active = allMode || legendAlert || !whitelist.isEmpty();
    }

    static void stop() {
        active = false;
        targets.clear();
        notified.clear();
    }

    private static void scan(MinecraftClient client) {
        targets.clear();
        for (Entity e : client.world.getEntities()) {
            if (!e.isAlive() || e.squaredDistanceTo(client.player) > (double) range * range) continue;
            Found found = check(e);
            if (found == null) continue;
            targets.add(found);
            if (notified.add(e.getUuid())) announce(client, found);
        }
        targets.sort(Comparator.comparingDouble(f -> f.entity().squaredDistanceTo(client.player)));
    }

    private static void announce(MinecraftClient client, Found f) {
        Entity e = f.entity();
        String tag = (f.shiny() ? " SHINY" : "") + (f.legend() ? " LEGENDARIO" : "");
        String where = String.format("X %d, Y %d, Z %d", e.getBlockX(), e.getBlockY(), e.getBlockZ());
        client.player.sendMessage(Text.literal(String.format("[PokeFinder] ¡Encontrado %s%s! A %.0f bloques (%s)",
                e.getName().getString(), tag, Math.sqrt(e.squaredDistanceTo(client.player)), where))
                .formatted(f.shiny() ? Formatting.GOLD : f.legend() ? Formatting.LIGHT_PURPLE : Formatting.GREEN), false);
        history.addFirst(e.getName().getString() + tag + " - " + where);
        if (history.size() > 20) history.removeLast();

        if (f.shiny() && shinyAlert) {
            client.inGameHud.setTitleTicks(10, 60, 20);
            client.inGameHud.setSubtitle(Text.literal(e.getName().getString() + " - " + where));
            client.inGameHud.setTitle(Text.literal("★ ¡SHINY! ★").formatted(Formatting.GOLD));
            client.player.playSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        } else {
            client.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        }
    }

    private static Found check(Entity e) {
        if (!Registries.ENTITY_TYPE.getId(e.getType()).toString().equals("cobblemon:pokemon")) return null;
        if (e instanceof Tameable t && t.getOwnerUuid() != null) return null; // solo salvajes

        Object pokemon = call(e, "getPokemon");
        boolean shiny = Boolean.TRUE.equals(call(pokemon, "getShiny"))
                || (call(pokemon, "getAspects") instanceof Collection<?> a && a.contains("shiny"));
        if (shinyOnly && !shiny) return null;

        Object species = call(pokemon, "getSpecies");
        String name = clean(String.valueOf(call(species, "getName")));
        if (blacklist.contains(name)) return null;
        boolean legend = call(species, "getLabels") instanceof Collection<?> l
                && (l.contains("legendary") || l.contains("mythical"));
        boolean wanted = allMode || whitelist.contains(name)
                || (legendAlert && legend) || (shinyOnly && shinyAlert && whitelist.isEmpty());
        return wanted ? new Found(e, shiny, legend) : null;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("pokefinder.properties");
    }

    static void save() {
        Properties data = new Properties();
        data.setProperty("whitelist", String.join(",", whitelist));
        data.setProperty("blacklist", String.join(",", blacklist));
        data.setProperty("allMode", String.valueOf(allMode));
        data.setProperty("shiny", String.valueOf(shinyOnly));
        data.setProperty("range", String.valueOf(range));
        data.setProperty("allLines", String.valueOf(allLines));
        data.setProperty("shinyAlert", String.valueOf(shinyAlert));
        data.setProperty("legendAlert", String.valueOf(legendAlert));
        data.setProperty("hud", String.valueOf(hud));
        try (Writer out = Files.newBufferedWriter(file())) {
            data.store(out, "PokeFinder");
        } catch (IOException e) {
            System.err.println("[PokeFinder] No se pudo guardar: " + e);
        }
    }

    private static void load() {
        if (!Files.exists(file())) return;
        Properties data = new Properties();
        try (Reader in = Files.newBufferedReader(file())) {
            data.load(in);
            for (String s : data.getProperty("whitelist", "").split(",")) if (!s.isEmpty()) whitelist.add(s);
            for (String s : data.getProperty("blacklist", "").split(",")) if (!s.isEmpty()) blacklist.add(s);
            allMode = Boolean.parseBoolean(data.getProperty("allMode"));
            shinyOnly = Boolean.parseBoolean(data.getProperty("shiny"));
            allLines = Boolean.parseBoolean(data.getProperty("allLines", String.valueOf(allLines)));
            shinyAlert = Boolean.parseBoolean(data.getProperty("shinyAlert", String.valueOf(shinyAlert)));
            legendAlert = Boolean.parseBoolean(data.getProperty("legendAlert", String.valueOf(legendAlert)));
            hud = Boolean.parseBoolean(data.getProperty("hud", String.valueOf(hud)));
            range = Integer.parseInt(data.getProperty("range", "128"));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[PokeFinder] No se pudo cargar: " + e);
        }
    }

    static Object call(Object obj, String method) {
        if (obj == null) return null;
        try {
            return obj.getClass().getMethod(method).invoke(obj);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    static String clean(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static void drawLines(WorldRenderContext ctx) {
        if (!active || targets.isEmpty() || ctx.matrixStack() == null) return;

        Camera camera = ctx.camera();
        Vec3d cam = camera.getPos();
        Vec3d from = Vec3d.fromPolar(camera.getPitch(), camera.getYaw()).multiply(2).add(0, -0.5, 0);
        Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
        BufferBuilder buf = Tessellator.getInstance()
                .begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
        int drawn = 0;
        for (Found f : allLines ? targets : targets.subList(0, 1)) {
            Entity t = f.entity();
            if (!t.isAlive()) continue;
            Vec3d to = t.getLerpedPos(ctx.tickCounter().getTickDelta(false))
                    .add(0, t.getHeight() / 2, 0).subtract(cam);
            buf.vertex(m, (float) from.x, (float) from.y, (float) from.z).color(f.color());
            buf.vertex(m, (float) to.x, (float) to.y, (float) to.z).color(f.color());
            drawn++;
        }
        BuiltBuffer built = buf.endNullable();
        if (drawn == 0 || built == null) return;

        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        RenderSystem.disableDepthTest();
        BufferRenderer.drawWithGlobalProgram(built);
        RenderSystem.enableDepthTest();
    }

    // Cartel con flecha, nombre y distancia de los 3 más cercanos
    private static void drawHud(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!hud || !active || client.player == null || client.options.hudHidden) return;
        String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
        int y = 6;
        for (Found f : targets.subList(0, Math.min(3, targets.size()))) {
            Entity e = f.entity();
            if (!e.isAlive()) continue;
            double dx = e.getX() - client.player.getX(), dz = e.getZ() - client.player.getZ();
            float angle = MathHelper.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - client.player.getYaw());
            String text = arrows[Math.floorMod(Math.round(angle / 45f), 8)] + " " + e.getName().getString()
                    + " " + Math.round(e.distanceTo(client.player)) + "m";
            int w = client.textRenderer.getWidth(text);
            context.fill(4, y - 3, w + 12, y + 11, 0xA0000000);
            context.drawTextWithShadow(client.textRenderer, text, 8, y, f.color());
            y += 15;
        }
    }
}
