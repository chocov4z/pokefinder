package pokefinder;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public class FinderScreen extends Screen {
    private static final int MIN = 16, MAX = 256;

    FinderScreen() {
        super(Text.literal("PokeFinder"));
    }

    @Override
    protected void init() {
        int x = width / 2 - 100, y = height / 2 - 60;

        TextFieldWidget name = new TextFieldWidget(textRenderer, x, y, 200, 20, Text.literal("Pokémon"));
        name.setPlaceholder(Text.literal("Nombre (ej: pikachu)"));
        name.setText(PokeFinder.query);
        name.setChangedListener(s -> PokeFinder.query = s);
        addDrawableChild(name);
        setInitialFocus(name);

        addDrawableChild(new SliderWidget(x, y + 26, 200, 20, Text.empty(),
                (PokeFinder.range - MIN) / (double) (MAX - MIN)) {
            { updateMessage(); }

            @Override
            protected void updateMessage() {
                setMessage(Text.literal("Rango: " + PokeFinder.range + " bloques"));
            }

            @Override
            protected void applyValue() {
                PokeFinder.range = (int) Math.round(MIN + value * (MAX - MIN));
            }
        });

        addDrawableChild(ButtonWidget.builder(shinyText(), b -> {
            PokeFinder.shinyOnly = !PokeFinder.shinyOnly;
            b.setMessage(shinyText());
        }).dimensions(x, y + 52, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Buscar"), b -> {
            PokeFinder.start();
            close();
        }).dimensions(x, y + 78, 98, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Detener"), b -> {
            PokeFinder.stop();
            close();
        }).dimensions(x + 102, y + 78, 98, 20).build());
    }

    private static Text shinyText() {
        return Text.literal("Solo shiny: " + (PokeFinder.shinyOnly ? "SÍ" : "NO"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, height / 2 - 78, 0xFFFFFF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
