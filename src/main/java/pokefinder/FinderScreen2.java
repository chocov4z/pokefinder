package pokefinder;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.BooleanSupplier;

public class FinderScreen extends Screen {
    private static final int MIN = 16, MAX = 256, W = 260, ROW = 24;
    private static final int PINK = 0xFFFF72BE, DARK = 0xD0141414;

    private record Entry(int number, String name, ItemStack icon, String types) {}

    private static final int[] GEN_END = {0, 151, 251, 386, 493, 649, 721, 809, 905, 1025};
    private static final String[] TYPES = {"todos", "normal", "fire", "water", "grass", "electric", "ice",
            "fighting", "poison", "ground", "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark",
            "steel", "fairy"};
    private int gen, type;

    private final List<Entry> all = loadSpecies();
    private final List<Entry> shown = new ArrayList<>();
    private String filter = "";
    private int tab, scroll, count, left, top, listY;

    FinderScreen() {
        super(Text.literal("PokeFinder"));
    }

    private static List<Entry> loadSpecies() {
        List<Entry> found = new ArrayList<>();
        try {
            Class<?> type = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonSpecies");
            Object registry = type.getField("INSTANCE").get(null);
            for (Object s : (Iterable<?>) type.getMethod("getImplemented").invoke(registry)) {
                String name = (String) s.getClass().getMethod("getName").invoke(s);
                int number = (int) s.getClass().getMethod("getNationalPokedexNumber").invoke(s);
                found.add(new Entry(number, name, icon(s), typeName(s, "getPrimaryType") + typeName(s, "getSecondaryType")));
            }
        } catch (ReflectiveOperationException | ClassCastException e) {
            System.err.println("[PokeFinder] No se pudo cargar la lista: " + e);
        }
        found.sort(Comparator.comparingInt(Entry::number));
        return found;
    }

    private static String typeName(Object species, String getter) {
        try {
            Object t = species.getClass().getMethod(getter).invoke(species);
            return t == null ? "" : "," + String.valueOf(t.getClass().getMethod("getName").invoke(t))
                    .toLowerCase(Locale.ROOT) + ",";
        } catch (ReflectiveOperationException e) {
            return "";
        }
    }

    // Usa el ítem-modelo de Cobblemon para dibujar el cuerpo del Pokémon
    private static ItemStack icon(Object species) {
        try {
            Class<?> item = Class.forName("com.cobblemon.mod.common.item.PokemonItem");
            for (Method m : item.getMethods()) {
                Class<?>[] types = m.getParameterTypes();
                if (!m.getName().equals("from") || !Modifier.isStatic(m.getModifiers())
                        || types.length == 0 || !types[0].isInstance(species)) continue;
                Object[] args = new Object[types.length];
                args[0] = species;
                for (int i = 1; i < types.length; i++) {
                    if (types[i].isArray()) args[i] = Array.newInstance(types[i].getComponentType(), 0);
                    else if (types[i] == int.class) args[i] = 1;
                }
                return (ItemStack) m.invoke(null, args);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Sin icono: se muestra solo el nombre
        }
        return ItemStack.EMPTY;
    }

    @Override
    protected void init() {
        count = Math.max(3, Math.min(8, (height - 120) / ROW));
        left = width / 2 - W / 2;
        top = Math.max(2, (height - (count * ROW + 94)) / 2);
        listY = top + 46;

        String[] tabs = {"Todos", "White", "Black", "Historial", "Ajustes"};
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            addDrawableChild(ButtonWidget.builder(Text.literal(tabs[i]), b -> {
                tab = index;
                scroll = 0;
                clearAndInit();
            }).dimensions(left + i * 52, top, 51, 20).build());
        }

        if (tab == 4) {
            toggle(0, "Líneas a todos", () -> PokeFinder.allLines, () -> PokeFinder.allLines ^= true);
            toggle(1, "Aviso gigante shiny", () -> PokeFinder.shinyAlert, () -> PokeFinder.shinyAlert ^= true);
            toggle(2, "Alertar legendarios", () -> PokeFinder.legendAlert, () -> PokeFinder.legendAlert ^= true);
            toggle(3, "Cartel con flecha", () -> PokeFinder.hud, () -> PokeFinder.hud ^= true);
        }
        if (tab < 3) addFilters();
        addControls();
        refresh();
    }

    private void toggle(int row, String label, BooleanSupplier get, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label + ": " + (get.getAsBoolean() ? "§aSÍ" : "§cNO")), b -> {
            flip.run();
            PokeFinder.save();
            clearAndInit();
        }).dimensions(left, top + 24 + row * 22, W, 20).build());
    }

    private void addFilters() {
        addDrawableChild(ButtonWidget.builder(Text.literal(gen == 0 ? "Gen: -" : "Gen: " + gen), b -> {
            gen = (gen + 1) % GEN_END.length;
            scroll = 0;
            clearAndInit();
        }).dimensions(left + 134, top + 22, 48, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(type == 0 ? "Tipo: -" : TYPES[type]), b -> {
            type = (type + 1) % TYPES.length;
            scroll = 0;
            clearAndInit();
        }).dimensions(left + 184, top + 22, 76, 20).build());

        TextFieldWidget search = new TextFieldWidget(textRenderer, left, top + 22, 132, 20, Text.literal("Buscar"));
        search.setPlaceholder(Text.literal("Buscar Pokémon..."));
        search.setText(filter);
        search.setChangedListener(s -> {
            filter = s;
            scroll = 0;
            refresh();
        });
        addDrawableChild(search);
        setInitialFocus(search);
    }

    private void addControls() {
        int y = listY + count * ROW + 4;
        addDrawableChild(new SliderWidget(left, y, 128, 20, Text.empty(),
                (PokeFinder.range - MIN) / (double) (MAX - MIN)) {
            { updateMessage(); }

            @Override
            protected void updateMessage() {
                setMessage(Text.literal("Rango: " + PokeFinder.range));
            }

            @Override
            protected void applyValue() {
                PokeFinder.range = (int) Math.round(MIN + value * (MAX - MIN));
            }
        });
        addDrawableChild(ButtonWidget.builder(shinyText(), b -> {
            PokeFinder.shinyOnly = !PokeFinder.shinyOnly;
            b.setMessage(shinyText());
        }).dimensions(left + 132, y, 128, 20).build());

        addDrawableChild(ButtonWidget.builder(modeText(), b -> {
            PokeFinder.allMode = !PokeFinder.allMode;
            b.setMessage(modeText());
            PokeFinder.stop();
        }).dimensions(left, y + 22, 128, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Activar"), b -> {
            PokeFinder.start();
            close();
        }).dimensions(left + 132, y + 22, 62, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Detener"), b -> {
            PokeFinder.stop();
            close();
        }).dimensions(left + 198, y + 22, 62, 20).build());
    }

    private static Text shinyText() {
        return Text.literal("Solo shiny: " + (PokeFinder.shinyOnly ? "SÍ" : "NO"));
    }

    private static Text modeText() {
        return Text.literal(PokeFinder.allMode ? "Modo: todos -blacklist" : "Modo: whitelist");
    }

    private void refresh() {
        String f = PokeFinder.clean(filter);
        shown.clear();
        for (Entry e : all) {
            String key = PokeFinder.clean(e.name());
            if (tab == 1 && !PokeFinder.whitelist.contains(key)) continue;
            if (tab == 2 && !PokeFinder.blacklist.contains(key)) continue;
            if (gen > 0 && (e.number() <= GEN_END[gen - 1] || e.number() > GEN_END[gen])) continue;
            if (type > 0 && !e.types().contains("," + TYPES[type] + ",")) continue;
            if (key.contains(f)) shown.add(e);
        }
        scroll = Math.max(0, Math.min(scroll, shown.size() - count));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.fill(left + tab * 52, top + 19, left + tab * 52 + 51, top + 21, PINK);
        if (tab == 4) return;
        context.fill(left, listY, left + W, listY + count * ROW, DARK);
        if (tab == 3) {
            for (int i = 0; i < Math.min(count * 2, PokeFinder.history.size()); i++) {
                context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(PokeFinder.history.get(i), W - 8),
                        left + 4, listY + 4 + i * 12, 0xFFFFFF);
            }
            return;
        }
        for (int i = 0; i < count && scroll + i < shown.size(); i++) {
            Entry e = shown.get(scroll + i);
            String key = PokeFinder.clean(e.name());
            int y = listY + i * ROW;
            context.getMatrices().push();
            context.getMatrices().translate(left + 4, y, 0);
            context.getMatrices().scale(1.5f, 1.5f, 1.5f);
            context.drawItem(e.icon(), 0, 0);
            context.getMatrices().pop();
            context.drawTextWithShadow(textRenderer, "#" + e.number() + " " + e.name(), left + 34, y + 8, 0xFFFFFF);
            box(context, left + W - 46, y + 4, PokeFinder.whitelist.contains(key), "§a✔");
            box(context, left + W - 22, y + 4, PokeFinder.blacklist.contains(key), "§c✘");
        }
        if (shown.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer, "No hay Pokémon aquí", width / 2, listY + 8, 0xAAAAAA);
        }
    }

    private void box(DrawContext context, int x, int y, boolean checked, String mark) {
        context.fill(x, y, x + 16, y + 16, PINK);
        context.fill(x + 1, y + 1, x + 15, y + 15, 0xFF202020);
        if (checked) context.drawTextWithShadow(textRenderer, mark, x + 4, y + 4, 0xFFFFFF);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int row = (int) Math.floor((mouseY - listY) / ROW);
        if (tab < 3 && button == 0 && row >= 0 && row < count && scroll + row < shown.size()
                && mouseX >= left + W - 46 && mouseX < left + W) {
            String key = PokeFinder.clean(shown.get(scroll + row).name());
            boolean white = mouseX < left + W - 26;
            Set<String> list = white ? PokeFinder.whitelist : PokeFinder.blacklist;
            Set<String> other = white ? PokeFinder.blacklist : PokeFinder.whitelist;
            if (!list.remove(key)) {
                list.add(key);
                other.remove(key);
            }
            PokeFinder.save();
            refresh();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll -= (int) Math.signum(vertical) * 3;
        refresh();
        return true;
    }

    @Override
    public void removed() {
        PokeFinder.save();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
