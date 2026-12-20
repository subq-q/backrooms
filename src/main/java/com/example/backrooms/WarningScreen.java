package com.example.backrooms;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** Предупреждение при входе в игру: Эффект Изоляции и совет про шейдеры Solas. */
public class WarningScreen extends Screen {
    private static final String SOLAS_URL = "https://modrinth.com/shader/solas-shader";
    private final boolean enabled;
    private final List<FormattedCharSequence> lines = new ArrayList<>();

    public WarningScreen(boolean enabled) {
        super(Component.literal("Backrooms"));
        this.enabled = enabled;
    }

    @Override
    protected void init() {
        lines.clear();
        int wrap = Math.min(320, this.width - 40);
        Component first = enabled
                ? Component.literal("This mod is based on the Backrooms Wikidot canon and includes the Isolation Effect of Level 0: "
                        + "you cannot meet other players anywhere except the Manila Room.").withStyle(ChatFormatting.YELLOW)
                : Component.literal("The Isolation Effect of Level 0 is currently disabled, so players can meet freely.")
                        .withStyle(ChatFormatting.YELLOW);
        Component second = Component.literal("For a better experience, we recommend playing with the Solas Shader (needs Iris or OptiFine).")
                .withStyle(ChatFormatting.AQUA);
        lines.addAll(this.font.split(first, wrap));
        lines.add(FormattedCharSequence.EMPTY);
        lines.addAll(this.font.split(second, wrap));

        int cx = this.width / 2;
        int textBottom = 48 + lines.size() * 11;
        int y = Math.min(this.height - 84, textBottom + 14);
        this.addRenderableWidget(Button.builder(
                Component.literal(enabled ? "Disable Isolation Effect" : "Enable Isolation Effect"), b -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) mc.player.connection.sendCommand(enabled ? "isolation off" : "isolation on");
                    this.onClose();
                }).bounds(cx - 100, y, 200, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Get Solas Shader (opens browser)"), b ->
                net.minecraft.Util.getPlatform().openUri(SOLAS_URL)).bounds(cx - 100, y + 24, 200, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Continue"), b -> this.onClose())
                .bounds(cx - 100, y + 48, 200, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, Component.literal("WARNING").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                this.width / 2, 24, 0xFFFFFFFF);
        int y = 48;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(this.font, line, this.width / 2 - this.font.width(line) / 2, y, 0xFFFFFFFF);
            y += 11;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
