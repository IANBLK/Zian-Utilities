package com.zianblk.zianutilities.neoforge.tragaperras.client;

import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.tragaperras.SlotConfig;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.core.tragaperras.SlotSymbol;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotJson;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/**
 * The admin editor of the slot machines: pick, create, duplicate and delete profiles, edit price, wait and the prize table (with the resulting percentage of
 * every row, "no prize" included), assign a profile to the machine in front. It edits one profile at a time and sends it whole; the server checks everything again.
 */
public final class SlotEditorScreen extends ResponsiveScreen {
  private static final int W = 640, H = 390, ROWS = 8, ROW_H = 22;
  private static final String[] TYPE_ES = {"Sin premio", "Objeto", "AveCoins", "Pokémon", "Pokémon variocolor"};
  private static final String[] TYPE_KEY = {"none", "item", "coins", "pokemon", "shiny"};
  private static final String[] SYMBOL_ES = {"Siete", "Campana", "Cereza", "Diamante", "Barra", "Estrella"};

  /** Text fields stay text while they are being typed; the numbers are read when the profile is sent (a bad number is then refused by the server). */
  private static final class Row {
    int type;
    int symbol;
    String weight = "10", a = "", b = "1";
  }

  private static final class Draft {
    String id = "", name = "";
    boolean coins = true, always;
    String priceId = "", priceAmount = "1", cooldown = "100";
    final List<Row> rows = new ArrayList<>();
  }

  private SlotConfig config;
  private Draft draft;
  private BlockPos pos = BlockPos.ZERO;
  private boolean hasMachine;
  private String assigned = "", notice = "", closedProblem = "", discardArmed = "";
  private boolean ok = true, dirty, confirmDelete, selectNew, picking;
  private int offset;
  private Btn saveBtn, assignBtn;

  private SlotEditorScreen() { super(Component.translatableWithFallback("zianutilities.tragaperras.editor.title", "Tragaperras | Editor")); }

  public static void open(SlotNetwork.Editor e) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      SlotEditorScreen screen = mc.screen instanceof SlotEditorScreen old ? old : new SlotEditorScreen();
      screen.update(e);
      if (screen != mc.screen) mc.setScreen(screen);
    });
  }

  private void update(SlotNetwork.Editor e) {
    try {
      config = SlotJson.parse(e.json());
    } catch (RuntimeException bad) {
      notice = bad.toString();
      ok = false;
      return;
    }
    hasMachine = e.hasMachine();
    pos = e.pos();
    assigned = e.assigned();
    closedProblem = e.closedProblem();
    notice = e.notice().isEmpty() ? "" : Tr.decS(e.notice());
    ok = e.ok();
    confirmDelete = false;
    discardArmed = "";
    if (!closedProblem.isEmpty()) draft = null;
    else if (draft == null || ok) {
      String keep = selectNew ? config.profiles().get(config.profiles().size() - 1).id() : draft == null ? "" : draft.id;
      SlotProfile p = config.profile(keep);
      draft = fromProfile(p != null ? p : config.profiles().get(0));
      dirty = false;
      offset = 0;
    }
    selectNew = false;
    if (width > 0) rebuildWidgets();
  }

  private static Draft fromProfile(SlotProfile p) {
    Draft d = new Draft();
    d.id = p.id();
    d.name = p.name();
    d.coins = p.price().kind() == SlotPrice.Kind.AVECOINS;
    d.priceId = d.coins ? p.price().currency() : p.price().item();
    d.priceAmount = String.valueOf(p.price().amount());
    d.cooldown = String.valueOf(p.cooldownTicks());
    d.always = p.alwaysWins();
    for (SlotPrize z : p.prizes()) {
      Row r = new Row();
      r.weight = String.valueOf(z.weight());
      r.symbol = z.symbol() == null ? 0 : z.symbol().ordinal();
      switch (z.kind()) {
        case ITEM -> { r.type = 1; r.a = z.item(); r.b = String.valueOf(z.count()); }
        case AVECOINS -> { r.type = 2; r.a = z.currency(); r.b = String.valueOf(z.amount()); }
        case POKEMON -> { r.type = z.shiny() ? 4 : 3; r.a = z.species(); r.b = String.valueOf(z.level()); }
        default -> r.type = 0;
      }
      d.rows.add(r);
    }
    return d;
  }

  private static long num(String text) {
    try {
      return Long.parseLong(text.trim());
    } catch (NumberFormatException bad) {
      return 0;
    }
  }

  private SlotProfile toProfile() {
    List<SlotPrize> prizes = new ArrayList<>();
    for (Row r : draft.rows) {
      int w = (int) Math.max(0, Math.min(Integer.MAX_VALUE, num(r.weight)));
      SlotSymbol s = SlotSymbol.values()[r.symbol];
      prizes.add(switch (r.type) {
        case 1 -> SlotPrize.item(w, s, r.a.trim(), (int) Math.min(Integer.MAX_VALUE, num(r.b)));
        case 2 -> SlotPrize.coins(w, s, r.a.trim(), num(r.b));
        case 3, 4 -> SlotPrize.pokemon(w, s, r.a.trim(), (int) Math.min(Integer.MAX_VALUE, num(r.b)), r.type == 4);
        default -> SlotPrize.none(w);
      });
    }
    int amount = (int) Math.max(0, Math.min(Integer.MAX_VALUE, num(draft.priceAmount)));
    SlotPrice price = draft.coins ? SlotPrice.avecoins(draft.priceId.trim(), amount) : SlotPrice.item(draft.priceId.trim(), amount);
    return new SlotProfile(draft.id, draft.name.trim(), price, (int) Math.max(0, Math.min(Integer.MAX_VALUE, num(draft.cooldown))), prizes, draft.always);
  }

  // ---------------------------------------------------------------- widgets

  private Component tip(String key, String es) { return Tr.c(key, es); }

  private void send(int kind, String text) {
    SlotNetwork.request(kind, pos, text);
    notice = "";
  }

  private final class Btn extends AbstractButton {
    private final Runnable action;
    private final Component tip;
    private final int color;

    Btn(int x, int y, int w, int h, String label, Component tip, int color, Runnable action) {
      super(x, y, w, h, Component.literal(label));
      this.action = action;
      this.tip = tip;
      this.color = color;
    }

    @Override public void onPress() { action.run(); }

    @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
      g.fill(getX(), getY(), getX() + width, getY() + height, active ? (isHovered ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON) : 0xFF161A20);
      g.renderOutline(getX(), getY(), width, height, isHovered && active ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
      g.drawCenteredString(font, font.plainSubstrByWidth(getMessage().getString(), width - 4), getX() + width / 2, getY() + (height - 8) / 2, active ? color : ZianTheme.TEXT_DISABLED);
      if (isHovered && tip != null) queueTooltip(List.of(tip), getX(), getY(), width, height);
    }
  }

  private final class Box extends EditBox {
    private final Component tip;

    Box(int x, int y, int w, String value, int max, Component tip, Consumer<String> change) {
      super(Minecraft.getInstance().font, x, y, w, 18, Component.empty());
      this.tip = tip;
      setMaxLength(max);
      setValue(value);
      moveCursorToStart(false);
      setResponder(text -> { change.accept(text); markDirty(); });
    }

    @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
      super.renderWidget(g, mouseX, mouseY, partial);
      if (isHovered && tip != null) queueTooltip(List.of(tip), getX(), getY(), width, height);
    }
  }

  /** Typing does not rebuild the widgets, so the buttons that depend on unsaved changes are refreshed here. */
  private void markDirty() {
    dirty = true;
    confirmDelete = false;
    if (saveBtn != null) saveBtn.active = true;
    if (assignBtn != null) assignBtn.active = false;
  }

  private Btn btn(int x, int y, int w, String label, Component tip, Runnable action) { return addRenderableWidget(new Btn(x, y, w, 18, label, tip, ZianTheme.TEXT, action)); }

  @Override
  protected void init() {
    fitViewport(W, H);
    saveBtn = assignBtn = null;
    int ox = (width - W) / 2, oy = (height - H) / 2;
    if (config == null || draft == null) {
      btn(ox + W - 70, oy + 8, 60, Tr.s("zianutilities.tragaperras.editor.close", "Cerrar"), null, this::onClose);
      if (!closedProblem.isEmpty()) {
        btn(ox + 10, oy + 90, 70, Tr.s("zianutilities.tragaperras.editor.undo", "Deshacer"), tip("zianutilities.tragaperras.editor.undo_tip", "Vuelve a la versión anterior del archivo (la anterior al último guardado)."), () -> send(SlotNetwork.UNDO, ""));
        boolean armed = confirmDelete;
        addRenderableWidget(new Btn(ox + 90, oy + 90, 190, 18, armed ? Tr.s("zianutilities.tragaperras.editor.confirm_restore", "¿Seguro? Pulsa otra vez") : Tr.s("zianutilities.tragaperras.editor.restore", "Restaurar valores por defecto"),
            tip("zianutilities.tragaperras.editor.restore_tip", "Sustituye el archivo que no se puede leer por los valores por defecto. Antes se guarda una copia del archivo actual. Pide confirmación."), 0xFFFF7777, () -> {
              if (!confirmDelete) { confirmDelete = true; rebuildWidgets(); } else send(SlotNetwork.RESTORE, "confirm");
            }));
      }
      return;
    }
    btn(ox + W - 70, oy + 8, 60, Tr.s("zianutilities.tragaperras.editor.close", "Cerrar"), tip("zianutilities.tragaperras.editor.close_tip", "Cierra el editor. Lo que no hayas guardado se pierde."), this::onClose);
    /* profile list */
    for (int i = 0; i < config.profiles().size(); i++) {
      SlotProfile p = config.profiles().get(i);
      boolean selected = p.id().equals(draft.id);
      Btn b = addRenderableWidget(new Btn(ox + 10, oy + 36 + i * 20, 122, 18, (p.id().equals(assigned) ? "● " : "") + p.name(), tip("zianutilities.tragaperras.editor.profile_tip",
          "Elige el perfil que quieres editar. El punto marca el que usa la máquina que estás mirando."), selected ? ZianTheme.GOLD_TEXT : ZianTheme.TEXT, () -> pick(p)));
      b.active = !selected;
    }
    int x = ox + 142;
    addRenderableWidget(new Box(x + 44, oy + 36, 150, draft.name, 32, tip("zianutilities.tragaperras.editor.name_tip", "Nombre que ven los jugadores en la pantalla de la máquina (1 a 32 caracteres)."), t -> draft.name = t));
    addRenderableWidget(new Box(x + 330, oy + 36, 60, draft.cooldown, 6, tip("zianutilities.tragaperras.editor.cooldown_tip", "Espera entre dos tiradas del mismo jugador, en ticks (20 ticks = 1 segundo). Entre 20 y 72.000."), t -> draft.cooldown = t));
    /* price */
    btn(x + 44, oy + 60, 70, draft.coins ? "AveCoins" : Tr.s("zianutilities.tragaperras.editor.price_item", "Objeto"), tip("zianutilities.tragaperras.editor.price_kind_tip",
        "Con qué se paga la tirada: AveCoins (una moneda de la cartera) o un objeto del inventario. Nunca es gratis; creativo tampoco exime."), () -> { draft.coins = !draft.coins; draft.priceId = ""; dirty = true; rebuildWidgets(); });
    addRenderableWidget(new Box(x + 120, oy + 60, 170, draft.priceId, 128, tip("zianutilities.tragaperras.editor.price_id_tip", "Id de la moneda de AveCoins (por ejemplo avecoins:goldcoin) o del objeto (por ejemplo minecraft:emerald)."), t -> draft.priceId = t));
    if (!draft.coins) btn(x + 292, oy + 60, 16, "✋", tip("zianutilities.tragaperras.editor.hand_tip", "Usa el objeto que llevas en la mano."), () -> { String held = held(); if (!held.isEmpty()) { draft.priceId = held; dirty = true; rebuildWidgets(); } });
    addRenderableWidget(new Box(x + 340, oy + 60, 50, draft.priceAmount, 6, tip("zianutilities.tragaperras.editor.price_amount_tip", "Cuántas unidades cuesta cada tirada (de 1 a 100.000)."), t -> draft.priceAmount = t));
    /* table */
    btn(x + 110, oy + 84, 130, draft.always ? Tr.s("zianutilities.tragaperras.editor.mode_always", "Modo: Siempre premia") : Tr.s("zianutilities.tragaperras.editor.mode_can_lose", "Modo: Puede perder"),
        tip("zianutilities.tragaperras.editor.mode_tip", "Puede perder: la tabla lleva una fila «Sin premio» y la tirada puede no dar nada. Siempre premia: sin esa fila, cada tirada da uno de los premios según su peso. Al cambiar se quita o se añade la fila «Sin premio»."), this::toggleMode);
    int tableY = oy + 106;
    for (int n = 0; n < ROWS && !picking; n++) {
      int index = offset + n;
      if (index >= draft.rows.size()) break;
      Row r = draft.rows.get(index);
      int y = tableY + n * ROW_H;
      btn(x, y, 78, typeLabel(r.type), tip("zianutilities.tragaperras.editor.type_tip",
          "Tipo de premio de la fila: Sin premio (la tirada no da nada), Objeto, AveCoins o Pokémon (siempre por la entrega segura)."), () -> { r.type = (r.type + 1) % TYPE_ES.length; if (draft.always && r.type == 0) r.type = 1; r.a = ""; r.b = r.type == 3 || r.type == 4 ? "20" : "1"; dirty = true; rebuildWidgets(); });
      Btn symbol = btn(x + 82, y, 54, r.type == 0 ? "—" : symbolName(r.symbol), tip("zianutilities.tragaperras.editor.symbol_tip", "Símbolo que sale en los tres rodillos cuando esta fila gana. Al perder, los rodillos salen mezclados."), () -> { r.symbol = (r.symbol + 1) % SYMBOL_ES.length; dirty = true; rebuildWidgets(); });
      symbol.active = r.type != 0;
      if (r.type != 0) {
        addRenderableWidget(new Box(x + 140, y, 120, r.a, 128, tip("zianutilities.tragaperras.editor.row_id_tip", "Id del objeto, de la moneda de AveCoins o de la especie (por ejemplo cobblemon:pikachu)."), t -> r.a = t));
        if (r.type == 1) btn(x + 262, y, 16, "✋", tip("zianutilities.tragaperras.editor.hand_tip", "Usa el objeto que llevas en la mano."), () -> { String held = held(); if (!held.isEmpty()) { r.a = held; dirty = true; rebuildWidgets(); } });
        addRenderableWidget(new Box(x + 282, y, 50, r.b, 8, tip("zianutilities.tragaperras.editor.row_amount_tip", "Cantidad de objetos, cantidad de AveCoins o nivel del Pokémon (1 a 100)."), t -> r.b = t));
      }
      addRenderableWidget(new Box(x + 336, y, 40, r.weight, 7, tip("zianutilities.tragaperras.editor.weight_tip", "Peso de la fila: cuanto mayor, más probable. El % de al lado es la probabilidad real, contando «Sin premio»."), t -> r.weight = t));
      btn(x + 428, y, 16, "✕", tip("zianutilities.tragaperras.editor.row_remove_tip", "Quita esta fila de la tabla."), () -> { draft.rows.remove(r); dirty = true; rebuildWidgets(); });
    }
    int listY = tableY + ROWS * ROW_H + 2;
    Btn up = btn(x, listY, 20, "▲", tip("zianutilities.tragaperras.editor.up_tip", "Filas anteriores."), () -> { offset = Math.max(0, offset - 1); rebuildWidgets(); });
    up.active = offset > 0 && !picking;
    Btn down = btn(x + 24, listY, 20, "▼", tip("zianutilities.tragaperras.editor.down_tip", "Filas siguientes."), () -> { offset++; rebuildWidgets(); });
    down.active = offset + ROWS < draft.rows.size() && !picking;
    Btn add = btn(x + 50, listY, 90, Tr.s("zianutilities.tragaperras.editor.add_row", "+ Fila"), tip("zianutilities.tragaperras.editor.add_row_tip", "Añade una fila a la tabla de premios (hasta 24)."), () -> {
      Row r = new Row();
      r.type = 1;
      r.a = "minecraft:";
      draft.rows.add(r);
      offset = Math.max(0, draft.rows.size() - ROWS);
      dirty = true;
      rebuildWidgets();
    });
    add.active = draft.rows.size() < SlotConfig.MAX_PRIZES && !picking;
    btn(x + 146, listY, 130, picking ? Tr.s("zianutilities.tragaperras.editor.pick_done", "Ver la tabla") : Tr.s("zianutilities.tragaperras.editor.pick", "Desde el inventario"),
        tip("zianutilities.tragaperras.editor.pick_tip", "Muestra tu inventario: cada clic en un objeto lo añade como premio con la cantidad del montón (clic derecho: cantidad 1). Pulsa «Ver la tabla» para ajustar símbolos y pesos."),
        () -> { picking = !picking; offset = Math.max(0, draft.rows.size() - ROWS); rebuildWidgets(); });
    /* bottom bar */
    int by = oy + H - 28;
    Btn save = addRenderableWidget(new Btn(ox + 10, by, 80, 18, Tr.s("zianutilities.tragaperras.editor.save", "Guardar"), tip("zianutilities.tragaperras.editor.save_tip",
        "Guarda este perfil. Se hace una copia del archivo y queda anotado en el registro de cambios. Lo que los jugadores ya han ganado no cambia."), ZianTheme.GOLD_TEXT, () -> send(SlotNetwork.SAVE_PROFILE, SlotJson.toJson(toProfile()).toString())));
    save.active = dirty || !ok;
    saveBtn = save;
    btn(ox + 94, by, 70, Tr.s("zianutilities.tragaperras.editor.undo", "Deshacer"), tip("zianutilities.tragaperras.editor.undo_tip", "Vuelve a la versión anterior del archivo (la anterior al último guardado)."), () -> send(SlotNetwork.UNDO, ""));
    btn(ox + 168, by, 60, Tr.s("zianutilities.tragaperras.editor.new", "Nuevo"), tip("zianutilities.tragaperras.editor.new_tip", "Crea un perfil nuevo con la tabla básica."), () -> { selectNew = true; send(SlotNetwork.NEW, ""); });
    btn(ox + 232, by, 70, Tr.s("zianutilities.tragaperras.editor.duplicate", "Duplicar"), tip("zianutilities.tragaperras.editor.duplicate_tip", "Crea una copia del perfil guardado."), () -> { selectNew = true; send(SlotNetwork.DUPLICATE, draft.id); });
    boolean armed = confirmDelete;
    Btn delete = addRenderableWidget(new Btn(ox + 306, by, 100, 18, armed ? Tr.s("zianutilities.tragaperras.editor.confirm_delete", "¿Seguro? Pulsa otra vez") : Tr.s("zianutilities.tragaperras.editor.delete", "Borrar"),
        tip("zianutilities.tragaperras.editor.delete_tip", "Borra el perfil. Las máquinas que lo usan dejan de girar hasta que les asignes otro. Pide confirmación."), 0xFFFF7777, () -> {
          if (!confirmDelete) { confirmDelete = true; rebuildWidgets(); } else send(SlotNetwork.DELETE, draft.id);
        }));
    delete.active = config.profiles().size() > 1;
    Btn assign = btn(ox + 410, by, 130, hasMachine ? Tr.s("zianutilities.tragaperras.editor.assign", "Asignar a la máquina") : Tr.s("zianutilities.tragaperras.editor.assign_none", "Sin máquina a la vista"),
        tip("zianutilities.tragaperras.editor.assign_tip", "Asigna el perfil guardado a la máquina que estás mirando (a menos de 6 bloques). Abre el editor con Mayús + clic derecho sobre ella."), () -> send(SlotNetwork.ASSIGN, draft.id));
    assign.active = hasMachine && !dirty && config.profile(draft.id) != null;
    assignBtn = assign;
  }

  // ---------------------------------------------------------------- inventory picker

  private static final int SLOT = 20;

  /** Top-left of inventory slot {@code i} (0-8 hotbar, drawn last with a gap; 9-35 main inventory). */
  private int[] slotAt(int i) {
    int ox = (width - W) / 2, oy = (height - H) / 2, gx = ox + 142 + 10, gy = oy + 106 + 22;
    return i < 9 ? new int[] {gx + i * SLOT, gy + 3 * SLOT + 6} : new int[] {gx + (i - 9) % 9 * SLOT, gy + (i - 9) / 9 * SLOT};
  }

  private int slotUnder(double mx, double my) {
    for (int i = 0; i < 36; i++) {
      int[] at = slotAt(i);
      if (mx >= at[0] && mx < at[0] + SLOT - 2 && my >= at[1] && my < at[1] + SLOT - 2) return i;
    }
    return -1;
  }

  @Override
  protected boolean canvasMouseClicked(double mx, double my, int button) {
    var player = Minecraft.getInstance().player;
    int i = picking && draft != null && player != null ? slotUnder(mx, my) : -1;
    if (i < 0 || player.getInventory().items.get(i).isEmpty()) return super.canvasMouseClicked(mx, my, button);
    var stack = player.getInventory().items.get(i);
    if (draft.rows.size() >= SlotConfig.MAX_PRIZES) {
      notice = Tr.s("zianutilities.tragaperras.editor.pick_full", "La tabla ya tiene %s filas, el máximo.", SlotConfig.MAX_PRIZES);
      ok = false;
      return true;
    }
    Row r = new Row();
    r.type = 1;
    r.symbol = (int) draft.rows.stream().filter(x -> x.type != 0).count() % SYMBOL_ES.length;
    r.a = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    r.b = String.valueOf(button == 1 ? 1 : stack.getCount());
    draft.rows.add(r);
    notice = Tr.s("zianutilities.tragaperras.editor.pick_added", "Añadido: %s ×%s", stack.getHoverName().getString(), r.b)
        + (stack.getComponentsPatch().isEmpty() ? "" : " " + Tr.s("zianutilities.tragaperras.editor.pick_plain", "(solo se guarda el tipo de objeto: sin encantamientos ni nombre propio)"));
    ok = true;
    markDirty();
    return true;
  }

  private void renderPicker(GuiGraphics g, int mouseX, int mouseY) {
    var player = Minecraft.getInstance().player;
    int ox = (width - W) / 2, oy = (height - H) / 2;
    int tx = ox + 152 + 9 * SLOT + 12, ty = oy + 128;
    g.drawString(font, Tr.s("zianutilities.tragaperras.editor.pick_rows", "Filas en la tabla: %s de %s", draft.rows.size(), SlotConfig.MAX_PRIZES), tx, ty, ZianTheme.GOLD_TEXT, false);
    for (var line : font.split(Component.literal(Tr.s("zianutilities.tragaperras.editor.pick_help", "Clic en un objeto: se añade como premio con su cantidad. Clic derecho: cantidad 1.")), ox + W - 10 - tx))
      g.drawString(font, line, tx, ty += 12, ZianTheme.TEXT_MUTED, false);
    if (player == null) return;
    int hover = slotUnder(mouseX, mouseY);
    for (int i = 0; i < 36; i++) {
      int[] at = slotAt(i);
      var stack = player.getInventory().items.get(i);
      g.fill(at[0], at[1], at[0] + SLOT - 2, at[1] + SLOT - 2, i == hover && !stack.isEmpty() ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON);
      g.renderOutline(at[0], at[1], SLOT - 2, SLOT - 2, i == hover && !stack.isEmpty() ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
      if (stack.isEmpty()) continue;
      g.renderItem(stack, at[0] + 1, at[1] + 1);
      g.renderItemDecorations(font, stack, at[0] + 1, at[1] + 1);
    }
    if (hover >= 0 && !player.getInventory().items.get(hover).isEmpty()) queueItemTooltip(player.getInventory().items.get(hover));
  }

  /** Switching the mode keeps the table valid: "always wins" drops the "no prize" rows, "can lose" adds one at the top if there is none. Unsaved until Save. */
  private void toggleMode() {
    draft.always = !draft.always;
    if (draft.always) draft.rows.removeIf(r -> r.type == 0);
    else if (draft.rows.stream().noneMatch(r -> r.type == 0)) {
      Row none = new Row();
      none.weight = "50";
      draft.rows.add(0, none);
    }
    offset = 0;
    dirty = true;
    rebuildWidgets();
  }

  private static String held() {
    var player = Minecraft.getInstance().player;
    if (player == null || player.getMainHandItem().isEmpty()) return "";
    return BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString();
  }

  private static String typeLabel(int type) { return Tr.s("zianutilities.tragaperras.type." + TYPE_KEY[type], TYPE_ES[type]); }

  private static String symbolName(int symbol) { return Tr.s("zianutilities.tragaperras.symbol." + SlotSymbol.values()[symbol].id(), SYMBOL_ES[symbol]); }

  private void pick(SlotProfile p) {
    if (dirty && !discardArmed.equals(p.id())) {
      discardArmed = p.id();
      notice = Tr.s("zianutilities.tragaperras.editor.unsaved", "Tienes cambios sin guardar: pulsa otra vez para descartarlos.");
      ok = false;
      return;
    }
    draft = fromProfile(p);
    dirty = false;
    picking = false;
    ok = true;
    notice = "";
    discardArmed = "";
    confirmDelete = false;
    offset = 0;
    rebuildWidgets();
  }

  // ---------------------------------------------------------------- drawing

  /** Draws its own background: no NeoForge menu blur behind the panel (same as the other Zian screens). */
  @Override
  public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {}

  @Override
  protected void renderCanvas(GuiGraphics g, int mouseX, int mouseY, float partial) {
    int ox = (width - W) / 2, oy = (height - H) / 2;
    g.fill(0, 0, width, height, ZianTheme.OVERLAY);
    g.fill(ox, oy, ox + W, oy + H, ZianTheme.PANEL);
    g.renderOutline(ox, oy, W, H, ZianTheme.GOLD_DARK);
    g.fill(ox, oy, ox + W, oy + 3, ZianTheme.GOLD);
    g.drawString(font, title, ox + 10, oy + 12, ZianTheme.GOLD, false);
    if (config == null || draft == null) {
      if (!closedProblem.isEmpty()) {
        g.drawString(font, Tr.s("zianutilities.tragaperras.editor.closed", "Módulo cerrado: %s", ""), ox + 10, oy + 40, ZianTheme.WARNING, false);
        g.drawString(font, font.plainSubstrByWidth(closedProblem, W - 20), ox + 10, oy + 54, ZianTheme.WARNING, false);
        int helpY = oy + 70;
        for (var line : font.split(Component.literal(Tr.s("zianutilities.tragaperras.editor.closed_help", "El archivo config/zianutilities-tragaperras.json no se puede leer. Arréglalo a mano, deshaz el último cambio o restaura los valores por defecto.")), W - 20)) { g.drawString(font, line, ox + 10, helpY, ZianTheme.TEXT_MUTED, false); helpY += 10; }
        if (!notice.isEmpty()) g.drawString(font, font.plainSubstrByWidth(notice, W - 20), ox + 10, oy + 120, ok ? 0xFF78D498 : 0xFFFF6B6B, false);
      } else g.drawString(font, notice.isEmpty() ? Tr.s("zianutilities.tragaperras.editor.loading", "Cargando…") : notice, ox + 10, oy + 40, ZianTheme.WARNING, false);
      renderWidgets(g, mouseX, mouseY, partial);
      return;
    }
    int x = ox + 142;
    g.drawString(font, Tr.s("zianutilities.tragaperras.editor.f_name", "Nombre"), x, oy + 41, ZianTheme.TEXT_MUTED, false);
    g.drawString(font, Tr.s("zianutilities.tragaperras.editor.f_cooldown", "Espera (ticks)"), x + 240, oy + 41, ZianTheme.TEXT_MUTED, false);
    g.drawString(font, Tr.s("zianutilities.tragaperras.editor.f_price", "Precio"), x, oy + 65, ZianTheme.TEXT_MUTED, false);
    g.drawString(font, "×", x + 328, oy + 65, ZianTheme.TEXT_MUTED, false);
    g.drawString(font, Tr.s("zianutilities.tragaperras.editor.table", "Tabla de premios"), x, oy + 90, ZianTheme.GOLD_TEXT, false);
    if (!picking) {
      g.drawString(font, Tr.s("zianutilities.tragaperras.editor.h_weight", "Peso"), x + 336, oy + 90, ZianTheme.TEXT_MUTED, false);
      g.drawString(font, "%", x + 384, oy + 90, ZianTheme.TEXT_MUTED, false);
    }
    long total = 0;
    for (Row r : draft.rows) total += Math.max(0, num(r.weight));
    if (picking) renderPicker(g, mouseX, mouseY);
    for (int n = 0; n < ROWS && !picking && offset + n < draft.rows.size(); n++) {
      Row r = draft.rows.get(offset + n);
      double pct = total <= 0 ? 0 : 100.0 * Math.max(0, num(r.weight)) / total;
      g.drawString(font, String.format(java.util.Locale.getDefault(), "%.1f%%", pct), x + 380, oy + 106 + n * ROW_H + 5, r.type == 0 ? ZianTheme.TEXT_MUTED : ZianTheme.GOLD_TEXT, false);
    }
    String dirtyText = dirty ? Tr.s("zianutilities.tragaperras.editor.dirty", "Cambios sin guardar") : Tr.s("zianutilities.tragaperras.editor.clean", "Guardado");
    g.drawString(font, dirtyText, ox + 10, oy + H - 56, dirty ? ZianTheme.WARNING : ZianTheme.TEXT_MUTED, false);
    if (!notice.isEmpty()) g.drawString(font, font.plainSubstrByWidth(notice, W - 20), ox + 10, oy + H - 44, ok ? 0xFF78D498 : 0xFFFF6B6B, false);
    if (!closedProblem.isEmpty()) g.drawString(font, font.plainSubstrByWidth(Tr.s("zianutilities.tragaperras.editor.closed", "Módulo cerrado: %s", closedProblem), W - 20), ox + 10, oy + H - 68, ZianTheme.WARNING, false);
    renderWidgets(g, mouseX, mouseY, partial);
  }

  @Override
  public boolean isPauseScreen() { return false; }
}
