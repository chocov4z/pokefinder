package pokefinder;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.*;

public class FinderScreen extends Screen {
    private static final int MIN = 16, MAX = 256, W = 220, ROW = 18;

    private final List<String> all = loadSpecies();
    private final List<String> filtered = new ArrayList<>();
    private final List<ButtonWidget> rows = new ArrayList<>();
    private String selected = PokeFinder.query;
    private String filter = "";
    private int scroll, top;

    FinderScreen() {
        super(Text.literal("PokeFinder"));
    }

    // Lee la lista de especies de Cobblemon, ordenada por número de Pokédex
    private static List<String> loadSpecies() {
        List<Object[]> found = new ArrayList<>();
        try {
            Class<?> type = Class.forName("com.cobblemon.mod.common.api.pokemon.PokemonSpecies");
            Object registry = type.getField("INSTANCE").get(null);
            Object list = type.getMethod("getImplemented").invoke(registry);
            for (Object s : (Iterable<?>) list) {
                String name = (String) s.getClass().getMethod("getName").invoke(s);
                int number = (int) s.getClass().getMethod("getNationalPokedexNumber").invoke(s);
                found.add(new Object[]{number, name});
            }
        } catch (ReflectiveOperationException | ClassCastException e) {
            System.err.println("[PokeFinder] No se pudo cargar la lista: " + e);
        }
        found.sort(Comparator.comparingInt(o -> (int) o[0]));
        return found.stream().map(o -> (String) o[1]).toList();
    }

    @Override
    protected void init() {
        rows.clear();
        int count = Math.max(3, Math.min(8, (height - 130) / ROW));
        int x = width / 2 - W / 2;
        int y = Math.max(16, (height - (count * ROW + 94)) / 2);

        TextFieldWidget search = new TextFieldWidget(textRenderer, x, y, W, 20, Text.literal("Buscar"));
        search.setPlaceholder(Text.literal("Escribe para filtrar..."));
        search.setText(filter);
        search.setChangedListener(s -> {
            filter = s;
            scroll = 0;
            refresh();
        });
        addDrawableChild(search);
        setInitialFocus(search);
        top = y;

        int listY = y + 24;
        for (int i = 0; i < count; i++) {
            final int index = i;
            rows.add(addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
                selected = filtered.get(scroll + index);
                refresh();
            }).dimensions(x, listY + i * ROW, W, ROW).build()));
        }

        int by = listY + count * ROW + 4;
        addDrawableChild(new SliderWidget(x, by, 108, 20, Text.empty(),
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
        }).dimensions(x + 112, by, 108, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Buscar"), b -> {
            // Si la lista no cargó, se usa lo escrito
            PokeFinder.query = all.isEmpty() ? filter : selected;
            PokeFinder.start();
            close();
        }).dimensions(x, by + 24, 108, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Detener"), b -> {
            PokeFinder.stop();
            close();
        }).dimensions(x + 112, by + 24, 108, 20).build());

        refresh();
    }

    private void refresh() {
        String f = filter.toLowerCase(Locale.ROOT).trim();
        filtered.clear();
        for (String name : all) {
            if (name.toLowerCase(Locale.ROOT).contains(f)) filtered.add(name);
        }
        scroll = Math.max(0, Math.min(scroll, filtered.size() - rows.size()));
        for (int i = 0; i < rows.size(); i++) {
            ButtonWidget row = rows.get(i);
            row.visible = scroll + i < filtered.size();
            if (row.visible) {
                String name = filtered.get(scroll + i);
                row.setMessage(Text.literal(name.equals(selected) ? "§a▶ " + name + " ◀" : name));
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll -= (int) Math.signum(vertical) * 3;
        refresh();
        return true;
    }

    private static Text shinyText() {
        return Text.literal("Solo shiny: " + (PokeFinder.shinyOnly ? "SÍ" : "NO"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        String info = selected.isBlank() ? "PokeFinder" : "PokeFinder - Elegido: " + selected;
        context.drawCenteredTextWithShadow(textRenderer, info, width / 2, top - 12, 0xFFFFFF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
