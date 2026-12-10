package com.zianblk.zianutilities.neoforge.hub.client;

import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.hub.ZianHubNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Entry point for player-facing Zian Utilities features. */
public final class ZianHubScreen extends com.zianblk.zianutilities.neoforge.client.ResponsiveScreen {
    private static final int GOLD = 0xFFF0C75E;
    private static final int WHITE = 0xFFF4F7FA;
    private static final int MUTED = 0xFF9FAAB5;
    private final ZianHubNetwork.State state;
    private StyledButton questsButton, paseButton, editorButton, calendarButton, raidEditorButton, breedingEditorButton;

    public ZianHubScreen(ZianHubNetwork.State state) {
        super(Component.translatableWithFallback("ui.zianutilities.a70668d5b7db", "Zian Utilities"));
        this.state = state;
    }

    public static void receive(ZianHubNetwork.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> minecraft.setScreen(new ZianHubScreen(state)));
    }



    private static final int CARD_W = 150, GAP = 12, PAD = 8, BTN_H = 19;

    private int cardWidth() { return CARD_W; }

    /** From the content: accent bar 4, padding, icon 32, title 1.5x (14), description (2 lines at most), status line, button, padding. */
    private int cardHeight() { return 4 + PAD + 32 + 4 + 14 + 4 + 18 + 4 + 9 + 4 + BTN_H + PAD; }

    private int rowTwoY() { return firstY() + cardHeight() + GAP; }

    private int rowThreeY() { return rowTwoY() + cardHeight() + GAP; }

    /** The lone card of the incomplete last row is centered. */
    private int rowThreeX() { return (width - cardWidth()) / 2; }

    /** Player cards first (row two: pase and diario centered as a pair); the OP-only editors go last, in row three, centered. */
    private boolean rowThree() { return editorCount() > 0; }

    private int pairShift() { return (CARD_W + GAP) / 2; }

    private int paseX() { return firstX() + pairShift(); }

    private int calendarX() { return thirdX() - pairShift(); }

    private int editorCount() { return (state.canEditPase() ? 1 : 0) + (state.canEditRaids() ? 1 : 0) + (state.canEditBreeding() ? 1 : 0); }

    /** The editors present, in the order pase, raids, breeding: one is centered, two sit as a pair under the player cards, three fill the row. */
    private int editorX(int index) {
        int n = editorCount();
        return n == 1 ? rowThreeX() : n == 2 ? (index == 0 ? paseX() : calendarX()) : firstX() + index * (CARD_W + GAP);
    }

    private int paseEditorX() { return editorX(0); }

    private int raidsX() { return editorX(state.canEditPase() ? 1 : 0); }

    private int breedingEditorX() { return editorX((state.canEditPase() ? 1 : 0) + (state.canEditRaids() ? 1 : 0)); }

    private int raidsY() { return rowThreeY(); }


    private int firstX() { return (width - 3 * CARD_W - 2 * GAP) / 2; }

    private int firstY() { return 44; }

    private int secondX() { return firstX() + CARD_W + GAP; }

    private int secondY() { return firstY(); }

    private int thirdX() { return secondX() + CARD_W + GAP; }

    private int buttonY(int cardY) { return cardY + cardHeight() - PAD - BTN_H; }

    @Override
    protected void init() {fitViewport(600, 44 + 2 * (4 + PAD + 32 + 4 + 14 + 4 + 18 + 4 + 9 + 4 + BTN_H + PAD) + GAP + 40 + (rowThree() ? cardHeight() + GAP : 0));
        int w = cardWidth();
        questsButton = addRenderableWidget(new StyledButton(firstX() + PAD, buttonY(firstY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("ui.zianutilities.50e0b3199eee", "Abrir misiones"), ZianHubNetwork::requestQuests));
        questsButton.active = state.questsEnabled();
        StyledButton gachas = addRenderableWidget(new StyledButton(secondX() + PAD, buttonY(secondY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("ui.zianutilities.34def1267b50", "Abrir gachas"), ZianHubNetwork::requestGachas));
        gachas.active = state.gachasEnabled();
        StyledButton breeding = addRenderableWidget(new StyledButton(thirdX() + PAD, buttonY(firstY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("ui.zianutilities.0f1f8d42fc40", "Abrir crianza"), ZianHubNetwork::requestBreeding));
        breeding.active = state.breedingEnabled();
        paseButton = addRenderableWidget(new StyledButton(paseX() + PAD, buttonY(rowTwoY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("zianutilities.hub.pase.open", "Abrir pase"), ZianHubNetwork::requestPase));
        paseButton.active = state.paseEnabled();
        calendarButton = addRenderableWidget(new StyledButton(calendarX() + PAD, buttonY(rowTwoY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("zianutilities.hub.calendar.open", "Abrir diario"), ZianHubNetwork::requestCalendar));
        calendarButton.active = state.calendarEnabled();
        editorButton = null;
        if (state.canEditPase()) editorButton = addRenderableWidget(new StyledButton(paseEditorX() + PAD, buttonY(rowThreeY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("zianutilities.hub.pase_editor.open", "Abrir editor"), ZianHubNetwork::requestPaseEditor));
        raidEditorButton = null;
        if (state.canEditRaids()) raidEditorButton = addRenderableWidget(new StyledButton(raidsX() + PAD, buttonY(raidsY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("zianutilities.hub.raid_editor.open", "Abrir editor de raids"), ZianHubNetwork::requestRaidEditor));
        breedingEditorButton = null;
        if (state.canEditBreeding()) breedingEditorButton = addRenderableWidget(new StyledButton(breedingEditorX() + PAD, buttonY(rowThreeY()), w - 2 * PAD, BTN_H,
            Component.translatableWithFallback("zianutilities.hub.breeding_editor.open", "Abrir editor de crianza"), ZianHubNetwork::requestBreedingEditor));
        addRenderableWidget(new StyledButton(width-68,12,56,19,Component.translatableWithFallback("ui.zianutilities.4b0816bbd5e9", "Cerrar"),this::onClose));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The hub supplies its own full-screen backdrop.
    }

    @Override
    protected void renderCanvas(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xE00D1117);
        graphics.fill(0, 0, width, 4, GOLD);
        graphics.drawCenteredString(font, title, width / 2, 12, GOLD);
        graphics.drawCenteredString(font, Component.translatableWithFallback("ui.zianutilities.638506ea5f0a", "Elige una sección"), width / 2, 28, MUTED);

        drawCard(graphics, firstX(), firstY(), cardWidth(), cardHeight(), GOLD);
        drawCard(graphics, secondX(), secondY(), cardWidth(), cardHeight(), 0xFFB590E8);
        drawCard(graphics, thirdX(), firstY(), cardWidth(), cardHeight(), 0xFF7DCEAD);
        drawCard(graphics, paseX(), rowTwoY(), cardWidth(), cardHeight(), 0xFFE0A458);
        if (state.canEditPase()) drawCard(graphics, paseEditorX(), rowThreeY(), cardWidth(), cardHeight(), 0xFFE0A458);
        drawCard(graphics, calendarX(), rowTwoY(), cardWidth(), cardHeight(), 0xFFE0A458);
        drawPaseContent(graphics);
        if (state.canEditRaids()) {
            drawCard(graphics, raidsX(), raidsY(), cardWidth(), cardHeight(), 0xFFE07A5F);
            card(graphics, raidsX(), raidsY(), new ItemStack(Items.DIAMOND_SWORD), Component.translatableWithFallback("zianutilities.hub.raid_editor.title", "Editor de raids"),
                Component.translatableWithFallback("zianutilities.hub.raid_editor.desc", "Duelos, premios y semanal. Solo OP."), true);
        }
        if (state.canEditBreeding()) {
            drawCard(graphics, breedingEditorX(), rowThreeY(), cardWidth(), cardHeight(), 0xFF7DCEAD);
            card(graphics, breedingEditorX(), rowThreeY(), new ItemStack(Items.TURTLE_EGG), Component.translatableWithFallback("zianutilities.hub.breeding_editor.title", "Editor de crianza"),
                Component.translatableWithFallback("zianutilities.hub.breeding_editor.desc", "Tiempos, ranuras y monedas. Solo OP."), true);
        }
        card(graphics, calendarX(), rowTwoY(), new ItemStack(Items.CLOCK), Component.translatableWithFallback("zianutilities.hub.calendar.title", "Diario del entrenador"),
            Component.translatableWithFallback("zianutilities.hub.calendar.desc", "Entra cada día y reclama tu premio"), state.calendarEnabled());
        drawQuestContent(graphics);
        drawGachaContent(graphics);
        drawBreedingContent(graphics);
        graphics.drawCenteredString(font,Component.translatableWithFallback("ui.zianutilities.88d2b99764bf", "Tu aventura, tus recompensas, tu equipo"),width/2,Math.min(height-24,(rowThree()?rowThreeY():rowTwoY())+cardHeight()+8),MUTED);
        renderWidgets(graphics, mouseX, mouseY, partialTick);
        if (!state.paseEnabled() && paseButton != null && paseButton.isMouseOver(mouseX, mouseY))
            queueTooltip(java.util.List.of(Tr.c("zianutilities.hub.pase.off_tip", "El pase de batalla está apagado en este servidor")), paseButton.getX(), paseButton.getY(), paseButton.getWidth(), paseButton.getHeight());
        if (!state.calendarEnabled() && calendarButton != null && calendarButton.isMouseOver(mouseX, mouseY))
            queueTooltip(java.util.List.of(Tr.c("zianutilities.hub.calendar.off_tip", "El Diario del entrenador está apagado en este servidor")), calendarButton.getX(), calendarButton.getY(), calendarButton.getWidth(), calendarButton.getHeight());
    }

    private void drawPaseContent(GuiGraphics graphics) {
        card(graphics, paseX(), rowTwoY(), new ItemStack(Items.NETHER_STAR), Component.translatableWithFallback("zianutilities.hub.pase.title", "Pase de batalla"),
            Component.translatableWithFallback("zianutilities.hub.pase.desc", "Misiones, niveles y premios de la temporada."), state.paseEnabled());
        if (state.canEditPase()) card(graphics, paseEditorX(), rowThreeY(), new ItemStack(Items.WRITABLE_BOOK), Component.translatableWithFallback("zianutilities.hub.pase_editor.title", "Editor del pase"),
            Component.translatableWithFallback("zianutilities.hub.pase_editor.desc", "Premios, misiones y ajustes. Solo OP."), true);
    }

    private void drawQuestContent(GuiGraphics graphics) {
        card(graphics, firstX(), firstY(), new ItemStack(Items.BOOK), Component.translatableWithFallback("ui.zianutilities.996d6c04342f", "Misiones"),
            Component.translatableWithFallback("ui.zianutilities.04f11adb5f3b", "Captura Pokémon y supera desafíos.\n\nObjetivos globales con avance personal."), state.questsEnabled());
    }

    private void drawGachaContent(GuiGraphics graphics) {
        card(graphics, secondX(), secondY(), new ItemStack(Items.AMETHYST_SHARD), Component.translatableWithFallback("ui.zianutilities.ff654082965c", "Gachas"),
            Component.translatableWithFallback("ui.zianutilities.f25b1afefaf9", "Descubre recompensas con tickets.\n\nConsulta premios y probabilidades antes de girar."), state.gachasEnabled());
    }

    private void drawBreedingContent(GuiGraphics graphics) {
        card(graphics, thirdX(), firstY(), new ItemStack(Items.EGG), Component.translatableWithFallback("ui.zianutilities.ad62ee6e83cd", "Crianza"),
            Component.translatableWithFallback("ui.zianutilities.5d1776706890", "Elige padres de tu equipo.\n\nConsulta la posible cría y gestiona tus crianzas."), state.breedingEnabled());
    }

    /** The same inner layout in every card: icon 2x, title 1.5x (both centered), the first paragraph of the description (2 lines at most), the status and, at the bottom, the button. */
    private void card(GuiGraphics g, int x, int y, ItemStack icon, Component title, Component desc, boolean enabled) {
        int cx = x + CARD_W / 2, iy = y + 4 + PAD;
        g.pose().pushPose();
        g.pose().translate(cx - 16, iy, 0);
        g.pose().scale(2f, 2f, 1f);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();
        int ty = iy + 32 + 4, inner = CARD_W - 2 * PAD;
        float scale = Math.min(1.5f, inner / (float) Math.max(1, font.width(title)));
        g.pose().pushPose();
        g.pose().translate(cx, ty + (14 - 8 * scale) / 2, 0);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, title, -font.width(title) / 2, 0, WHITE, false);
        g.pose().popPose();
        String first = desc.getString().split("\n")[0];
        var lines = font.split(Component.literal(first), inner);
        int dy = ty + 14 + 4;
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), cx - font.width(lines.get(i)) / 2, dy + i * 9, MUTED, false);
        Component st = enabled ? Tr.c("zianutilities.hub.available", "Disponible") : Tr.c("zianutilities.hub.unavailable", "No disponible");
        g.drawString(font, st, cx - font.width(st) / 2, dy + 18 + 4, enabled ? 0xFF88D5AD : MUTED, false);
    }

    private static void drawCard(GuiGraphics graphics, int x, int y, int w, int h, int accent) {
        graphics.fill(x, y, x + w, y + h, 0xFF59616B);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF181D24);
        graphics.fill(x + 1, y + 1, x + w - 1, y + 4, accent);
    }

    @Override public boolean isPauseScreen() { return false; }

    private static final class StyledButton extends AbstractButton {
        private final Runnable action;

        private StyledButton(int x, int y, int width, int height, Component message, Runnable action) {
            super(x, y, width, height, message);
            this.action = action;
        }

        @Override public void onPress() { action.run(); }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        @Override protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean hover = isHovered && active;
            int border = hover ? GOLD : (active ? 0xFF526575 : 0xFF3B4148);
            int fill = active ? 0xFF20262D : 0xFF161A20;
            graphics.fill(getX(), getY(), getX() + width, getY() + height, fill);
            graphics.renderOutline(getX(), getY(), width, height, border);
            graphics.drawCenteredString(Minecraft.getInstance().font, getMessage(),
                getX() + width / 2, getY() + (height - 8) / 2,
                active ? 0xFFE2E8F0 : 0xFF7C838B);
        }
    }
}
