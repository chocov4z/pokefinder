package pokefinder;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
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

import java.util.*;

public class PokeFinder implements ClientModInitializer {
    // Estado de la búsqueda
    static String query = "";
    static int range = 128;
    static boolean shinyOnly = false;
    static boolean active = false;

    private static Entity target;
    private static final Set<UUID> notified = new HashSet<>();
    private int ticks;

    @Override
    public void onInitializeClient() {
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pokefinder.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.pokefinder"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.wasPressed()) client.setScreen(new FinderScreen());
            if (client.world == null || client.player == null) {
                stop();
                return;
            }
            if (active && ++ticks % 10 == 0) scan(client);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(PokeFinder::drawLine);
    }

    static void start() {
        stop();
        active = !query.isBlank() || shinyOnly;
    }

    static void stop() {
        active = false;
        target = null;
        notified.clear();
    }

    private static void scan(MinecraftClient client) {
        target = null;
        double best = (double) range * range;
        for (Entity e : client.world.getEntities()) {
            if (!e.isAlive() || !matches(e)) continue;
            double d = e.squaredDistanceTo(client.player);
            if (d > (double) range * range) continue;
            if (notified.add(e.getUuid())) {
                client.player.sendMessage(Text.literal(String.format(
                        "[PokeFinder] ¡Encontrado %s! A %.0f bloques (X %d, Y %d, Z %d)",
                        e.getName().getString(), Math.sqrt(d),
                        e.getBlockX(), e.getBlockY(), e.getBlockZ())).formatted(Formatting.GREEN), false);
                client.player.playSound(net.minecraft.sound.SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            }
            if (d <= best) {
                best = d;
                target = e;
            }
        }
    }

    private static boolean matches(Entity e) {
        if (!Registries.ENTITY_TYPE.getId(e.getType()).toString().equals("cobblemon:pokemon")) return false;
        // Solo salvajes
        if (e instanceof Tameable t && t.getOwnerUuid() != null) return false;

        // Reflexión: así no depende de una versión concreta de Cobblemon
        Object pokemon = call(e, "getPokemon");
        if (shinyOnly) {
            boolean shiny = Boolean.TRUE.equals(call(pokemon, "getShiny"))
                    || (call(pokemon, "getAspects") instanceof Collection<?> a && a.contains("shiny"));
            if (!shiny) return false;
        }
        String q = clean(query);
        if (q.isEmpty()) return true;
        Object species = call(pokemon, "getSpecies");
        return q.equals(clean(String.valueOf(call(species, "getName"))))
                || q.equals(clean(e.getName().getString()));
    }

    private static Object call(Object obj, String method) {
        if (obj == null) return null;
        try {
            return obj.getClass().getMethod(method).invoke(obj);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    private static String clean(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static void drawLine(WorldRenderContext ctx) {
        Entity t = target;
        if (!active || t == null || !t.isAlive() || ctx.matrixStack() == null) return;

        Camera camera = ctx.camera();
        Vec3d cam = camera.getPos();
        // Empieza un poco por debajo de la mira y termina en el centro del Pokémon
        Vec3d from = Vec3d.fromPolar(camera.getPitch(), camera.getYaw()).multiply(2).add(0, -0.5, 0);
        Vec3d to = t.getLerpedPos(ctx.tickCounter().getTickDelta(false))
                .add(0, t.getHeight() / 2, 0).subtract(cam);

        Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
        BufferBuilder buf = Tessellator.getInstance()
                .begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
        buf.vertex(m, (float) from.x, (float) from.y, (float) from.z).color(255, 220, 0, 255);
        buf.vertex(m, (float) to.x, (float) to.y, (float) to.z).color(255, 60, 60, 255);

        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        RenderSystem.disableDepthTest(); // visible a través de paredes
        BufferRenderer.drawWithGlobalProgram(buf.end());
        RenderSystem.enableDepthTest();
    }
}
