package com.zianblk.zianutilities.neoforge.raids.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.RewardChecks;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.pase.RewardStacks;
import com.zianblk.zianutilities.neoforge.raids.RaidEditorChecks;
import com.zianblk.zianutilities.neoforge.raids.RaidEditorNetwork;
import com.zianblk.zianutilities.neoforge.raids.RaidUnits;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The raids editor for OPs. The screen edits a draft of each file (a JSON document) and sends the whole document of one file when the OP presses Save; every rule
 * is checked again on the server (the red marks here come from the same pure checks, RaidEditorChecks). Tabs: General, Tiers (their numbers and phases), Extra prizes
 * of a tier, Weekly (rotation, entrance, limits, queue) and Weekly raids (the list and a form per raid, with its own extra prizes).
 * Layout: 520x352 canvas, 6 px side margin, every button 18 px high, same height of every row, the lists scroll.
 */
public final class RaidEditorScreen extends ResponsiveScreen {
  private static final int VIEW_W = 520, VIEW_H = 352, MARGIN = 6, BTN_H = 18, GAP = 4, ROW_H = 22, ROW_STEP = 24, BAR_GAP = 6, NOTICE_H = 26, LABEL_W = 206, NUM_W = 56;
  private static final int RED = 0xFFFF6B6B, GREEN = 0xFF88D5AD;
  private static final boolean DEBUG_LAYOUT = Boolean.getBoolean("zian.gui.debugLayout");
  private static final String[] TABS = {"general", "tiers", "extra", "weekly"};
  private static final List<String> DAYS = List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY");

  private enum Picker { NONE, ITEM, COIN, COMMAND, POKEMON }

  private RaidEditorNetwork.State state;
  private JsonObject raids, weekly;
  private int tab, tier = 5, scroll, formIdx = -1, lastFile = -1;
  private boolean inRewards, advanced, closeArmed, dragging;
  private Picker picker = Picker.NONE;
  private boolean noticeLive = true;
  private boolean noticeCut;
  private String localNotice, badPath = "", query = "", command = "", noticeFull = "";
  private List<RaidEditorChecks.Issue> issuesR = List.of(), issuesW = List.of();
  private final List<AbstractButton> suggestions = new ArrayList<>();
  private EditBox speciesBox, queryBox;
  private List<String> speciesIds;
  private Set<String> denied = Set.of();
  private final List<ResourceLocation> matches = new ArrayList<>();
  /** The Pokémon form of an extra prize. */
  private boolean pkRandom = true, pkShiny, pkAlpha;
  private int pkLegend;
  private String pkSpecies = "", pkLevel = "30", pkIvMin = "0", pkIvMax = "31", pkPerfect = "0";

  /** {@code labelW}: width of the label zone when the row needs more than the usual one (0 = the usual). */
  private record Row(String label, String help, String path, IntConsumer build, int labelW, String[] heads, String[] tips) {
    Row(String label, String help, String path, IntConsumer build) { this(label, help, path, build, 0, null, null); }

    Row(String label, String help, String path, IntConsumer build, int labelW) { this(label, help, path, build, labelW, null, null); }
  }

  /** The four columns of a phase row: left edge relative to the row, width and step. */
  private static final int PH_X = 70, PH_W = 96, PH_STEP = 100;
  private static final String[] PH_KEYS = {"hpBelow", "damageMult", "intervalMult", "radius"};
  private static final String[] PH_ES = {"Vida ≤ %%", "Daño ×", "Espera ×", "Radio (bloques)"};

  private String[] phaseHeads() {
    String[] out = new String[4];
    for (int k = 0; k < 4; k++) out[k] = Tr.s("zianutilities.raids.editor.f." + PH_KEYS[k], PH_ES[k]);
    return out;
  }

  private String[] phaseTips() {
    String[] out = new String[4];
    String[] es = {"Porcentaje de vida del jefe a partir del cual empieza esta fase (100 = vida completa). La primera fase es 100 y cada una baja respecto a la anterior. Ej.: 66",
        "Multiplica el daño del jefe en esta fase. Ej.: 1,15 = un 15 % más de daño",
        "Multiplica el tiempo entre ataques: más de 1 = más lento, menos de 1 = más rápido. Ej.: 0,8 = ataca un 20 % más rápido",
        "Radio de la zona marcada, en bloques (1 a 16). Ej.: 4"};
    for (int k = 0; k < 4; k++) out[k] = h(PH_KEYS[k], es[k]);
    return out;
  }

  private RaidEditorScreen(RaidEditorNetwork.State state) {
    super(Component.translatableWithFallback("zianutilities.raids.editor.title", "Editor de raids"));
    this.state = state;
    denied = new HashSet<>(state.denied());
    resetDraft(2);
    if (state.raids().isEmpty() && !state.weekly().isEmpty()) tab = 3;
  }

  public static void receive(RaidEditorNetwork.State state) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      if (mc.screen instanceof RaidEditorScreen old && old.state.session().equals(state.session())) {
        old.state = state;
        old.denied = new HashSet<>(state.denied());
        old.localNotice = null;
        old.closeArmed = false;
        old.noticeLive = true;
        old.badPath = state.ok() ? "" : state.noticePath();
        if (state.ok() || state.notice().contains("file_changed")) old.resetDraft(old.lastFile);
        old.lastFile = -1;
        old.rebuildWidgets();
      } else mc.setScreen(new RaidEditorScreen(state));
    });
  }

  /** Replaces the draft of one file (0 duels, 1 weekly, 2 both) with what the server has now. */
  private void resetDraft(int file) {
    if (file == 0 || file == 2) raids = parse(state.raids());
    if (file == 1 || file == 2) {
      weekly = parse(state.weekly());
      formIdx = -1;
    }
    inRewards = false;
    picker = Picker.NONE;
    refreshIssues();
  }

  private static JsonObject parse(String text) {
    try {
      return text.isEmpty() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
    } catch (RuntimeException broken) {
      return new JsonObject();
    }
  }

  private void refreshIssues() {
    issuesR = state.raids().isEmpty() ? List.of() : RaidEditorChecks.raids(raids);
    issuesW = state.weekly().isEmpty() ? List.of() : RaidEditorChecks.weekly(weekly);
  }

  private boolean weeklyGroup() { return tab == 3; }

  /** The weekly tab as it opens: the settings first and the list of raids under them. */
  private boolean weeklyList() { return tab == 3 && formIdx < 0 && !inRewards; }

  private boolean rewardsView() { return tab == 2 || (tab == 3 && inRewards); }

  private boolean dirty(boolean weeklyFile) { return !(weeklyFile ? weekly : raids).toString().equals(parse(weeklyFile ? state.weekly() : state.raids()).toString()); }

  private List<RaidEditorChecks.Issue> issues(boolean weeklyFile) { return weeklyFile ? issuesW : issuesR; }

  private boolean problemOpen(boolean weeklyFile) { return !(weeklyFile ? state.weeklyProblem() : state.raidsProblem()).isEmpty(); }

  // ---------------------------------------------------------------- geometry

  private int cw() { return VIEW_W - 2 * MARGIN; }

  private int left() { return (width - cw()) / 2; }

  private int oy() { return Math.max(0, (height - VIEW_H) / 2); }

  private int headY() { return oy() + MARGIN; }

  private int noticeY() { return headY() + BTN_H + GAP; }

  private int tabY() { return noticeY() + NOTICE_H + GAP; }

  private int mainY() { return tabY() + BTN_H + GAP; }

  private int footY() { return oy() + VIEW_H - MARGIN - BTN_H; }

  private int bar1Y() { return footY() - BTN_H - BAR_GAP; }

  private boolean selector() { return tab == 1 || tab == 2; }

  private int listTop() { return selector() ? mainY() + BTN_H + GAP : mainY(); }

  private boolean twoBars() { return picker == Picker.NONE && (rewardsView() || (tab == 3 && formIdx >= 0)); }

  private int listBottom() { return (twoBars() ? bar1Y() : footY()) - GAP - 2; }

  private int visibleRows() { return Math.max(1, (listBottom() - listTop() + GAP) / ROW_STEP); }

  // ---------------------------------------------------------------- the rows of each tab

  private JsonObject tierObj() { return raids.getAsJsonObject("tiers").getAsJsonObject(String.valueOf(tier)); }

  private JsonObject section(String name) {
    if (!weekly.has(name) || !weekly.get(name).isJsonObject()) weekly.add(name, new JsonObject());
    return weekly.getAsJsonObject(name);
  }

  private JsonArray raidList() {
    if (!weekly.has("raids") || !weekly.get("raids").isJsonArray()) weekly.add("raids", new JsonArray());
    return weekly.getAsJsonArray("raids");
  }

  private JsonObject raidObj() { return raidList().get(formIdx).getAsJsonObject(); }

  private JsonObject sub(JsonObject o, String key) {
    if (!o.has(key) || !o.get(key).isJsonObject()) o.add(key, new JsonObject());
    return o.getAsJsonObject(key);
  }

  private String h(String key, String es) { return Tr.s("zianutilities.raids.editor.help." + key, es); }

  private List<Row> rows() {
    List<Row> out = new ArrayList<>();
    if (state.raids().isEmpty() && tab < 3) return out;
    switch (tab) {
      case 0 -> {
        out.add(boolRow(Tr.s("zianutilities.raids.editor.f.enabled", "Duelos activados"), h("enabled", "Interruptor de los duelos de raid. Apagado, Raid Dens funciona como siempre"), raids, "enabled", "enabled"));
        out.add(numRow(Tr.s("zianutilities.raids.editor.f.duelFromTier", "Duelo desde el tier"), h("duelFromTier", "Desde qué tier (1 a 7) la raid es un duelo; los inferiores usan la batalla normal. Ej.: 5"), raids, "duelFromTier", "duelFromTier", true));
        out.add(boolRow(Tr.s("zianutilities.raids.editor.f.respectGenerationFilter", "Respetar filtro de generación"), h("respectGenerationFilter", "Los jefes y premios de una generación cerrada no salen ni se entregan. Si todas las generaciones están cerradas, las raids no se filtran"), raids, "respectGenerationFilter", "respectGenerationFilter"));
        if (advanced) out.add(choiceRow(Tr.s("zianutilities.raids.editor.f.rewardDelivery", "Entrega de premios"), h("rewardDelivery", "Segura: el Pokémon de premio pasa por un diario y se comprueba en el PC. Raid Dens: la entrega original, sin diario"),
            raids, "rewardDelivery", "rewardDelivery", List.of("safe", "raiddens"), v -> v.equals("safe") ? Tr.s("zianutilities.raids.editor.v.safe", "Segura (con diario)") : Tr.s("zianutilities.raids.editor.v.raiddens", "Raid Dens"), "safe"));
      }
      case 1 -> tierRows(out);
      case 3 -> weeklyRows(out);
      default -> { }
    }
    return out;
  }

  private void tierRows(List<Row> out) {
    JsonObject t = tierObj();
    String p = "tier." + tier + ".";
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.timeLimitSeconds", "Tiempo límite (s)"), h("timeLimitSeconds", "Segundos que dura el duelo (10 a 3.600). Ej.: 240"), t, "timeLimitSeconds", p + "timeLimitSeconds", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.bossHealth", "Vida del jefe"), h("bossHealth", "Vida del jefe en el duelo. Ej.: 400"), t, "bossHealth", p + "bossHealth", false));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.bossArmor", "Armadura del jefe"), h("bossArmor", "Como la armadura de un jugador: 0 = sin armadura, 20 = como diamante completo (quita hasta el 80 % de cada golpe). Los golpes fuertes atraviesan más la armadura."), t, "bossArmor", p + "bossArmor", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.bossDamage", "Daño del jefe"), h("bossDamage", "Daño de cada golpe del jefe, en puntos de vida (0,5 a 1.000). Ej.: 6"), t, "bossDamage", p + "bossDamage", false));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.attackIntervalTicks", "Entre ataques (s)"), h("attackIntervalTicks", "Segundos entre un ataque del jefe y el siguiente, con un decimal (0,5 a 60). Ej.: 2,5"), t, "attackIntervalTicks", p + "attackIntervalTicks", true, RaidUnits.SECONDS));
    if (advanced) {
      out.add(numRow(Tr.s("zianutilities.raids.editor.f.telegraphTicks", "Aviso del ataque (s)"), h("telegraphTicks", "Segundos que se ve la zona marcada antes de golpear (0,25 a 10). Ej.: 1"), t, "telegraphTicks", p + "telegraphTicks", true, RaidUnits.SECONDS));
      out.add(boolRow(Tr.s("zianutilities.raids.editor.f.attackAnimations", "Animaciones de ataque"), h("attackAnimations", "Con Sí, el jefe anima sus ataques (golpe, grito, embestida y partículas de su tipo). Con No, solo se ve la zona marcada"), t, "attackAnimations", p + "attackAnimations", true));
      out.add(numRow(Tr.s("zianutilities.raids.editor.f.maxDamagePerHitFraction", "Tope de golpe del jugador (%)"), h("maxDamagePerHitFraction", "Porcentaje máximo de la vida del jefe que quita un solo golpe (0,1 a 100). Ej.: 15"), t, "maxDamagePerHitFraction", p + "maxDamagePerHitFraction", false, RaidUnits.PERCENT));
    }
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.cooldownMinutes", "Espera entre intentos (min)"), h("cooldownMinutesCrystal", "Minutos que debe esperar un jugador para repetir el mismo cristal; los demás cristales quedan libres. 0 = sin espera. Ej.: 60"), t, "cooldownMinutes", p + "cooldownMinutes", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.minPlayerLevel", "Nivel de XP mínimo"), h("minPlayerLevel", "Nivel de experiencia vanilla que pide el duelo; 0 = sin requisito. Se comprueba al empezar y no gasta el intento. Ej.: 30"), t, "minPlayerLevel", p + "minPlayerLevel", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.minArmor", "Armadura mínima"), h("minArmor", "Puntos de armadura que pide el duelo (una armadura de diamante completa son 20); 0 = sin requisito. Ej.: 12"), t, "minArmor", p + "minArmor", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardChance", "Premio: probabilidad (%)"), h("rewardChance", "Probabilidad de que el jugador se lleve el Pokémon al ganar. Si no le toca, recibe el botín de la raid. 100 = siempre. Ej.: 45"), t, "rewardChance", p + "rewardChance", false, RaidUnits.PERCENT));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardIvMin", "Premio: IVs mínimo"), h("rewardIvMin", "IVs mínimo: cada estadística del Pokémon de premio sale al azar entre este valor y el máximo (0 a 31). Sustituye la cifra «IVs perfectos» de Raid Dens de este tier. Ej.: 25"), t, "rewardIvMin", p + "rewardIvMin", true, RaidUnits.PLAIN));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardIvMax", "Premio: IVs máximo"), h("rewardIvMax", "IVs máximo: cada estadística del Pokémon de premio sale al azar entre el mínimo y este valor (0 a 31). Ej.: 31"), t, "rewardIvMax", p + "rewardIvMax", true, RaidUnits.PLAIN));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardPerfectIvs", "Premio: IVs a 31 garantizados"), h("rewardPerfectIvs", "IVs a 31 garantizados: cuántas estadísticas salen siempre a 31 (0 a 6; 0 = ninguna garantizada, solo el azar). Ej.: 0"), t, "rewardPerfectIvs", p + "rewardPerfectIvs", true, RaidUnits.PLAIN));
    if (!t.has("phases") || !t.get("phases").isJsonArray()) t.add("phases", new JsonArray());
    JsonArray phases = t.getAsJsonArray("phases");
    out.add(new Row(Tr.s("zianutilities.raids.editor.phases", "Fases del jefe"), h("phases", "El jefe cambia de fase al bajar de su vida: hpBelow es la fracción de vida (1 = vida completa, 0,5 = mitad), en orden descendente; la primera es 1"), p + "phases", y ->
      add(new Btn(left() + cw() - 100, y + (ROW_H - BTN_H) / 2, 100, Tr.s("zianutilities.raids.editor.add_phase", "+ Fase"), true, () -> phases.size() < 8, () -> {
        double below = 1.0;
        if (!phases.isEmpty()) {
          JsonElement last = phases.get(phases.size() - 1).getAsJsonObject().get("hpBelow");
          try {
            below = Math.max(0.05, Math.round((last.getAsDouble() - 0.2) * 100) / 100.0);
          } catch (RuntimeException notANumber) {
            below = 0.5;
          }
        }
        JsonObject n = new JsonObject();
        n.addProperty("hpBelow", below);
        n.addProperty("damageMult", 1.0);
        n.addProperty("intervalMult", 1.0);
        n.addProperty("radius", 3.5);
        phases.add(n);
        changed();
      }, List.of(Component.literal(h("add_phase", "Añade una fase al final; su hpBelow baja respecto a la anterior")))))));
    if (!phases.isEmpty()) out.add(new Row("", h("phase", "Cada fase cambia el combate cuando el jefe baja de cierta vida. Pasa el ratón por cada casilla para ver qué hace"), p + "phases", y -> { }, PH_X - 4, phaseHeads(), phaseTips()));
    for (int i = 0; i < phases.size(); i++) {
      int idx = i;
      JsonObject ph = phases.get(i).getAsJsonObject();
      String pp = p + "phases." + i;
      out.add(new Row(Tr.s("zianutilities.raids.editor.phase_n", "Fase %s", i + 1), h("phase", "Cada fase cambia el combate cuando el jefe baja de cierta vida. Pasa el ratón por cada casilla para ver qué hace"), pp, y -> {
        int x = left() + PH_X, by = y + (ROW_H - BTN_H) / 2;
        for (int k = 0; k < 4; k++) {
          String key = PH_KEYS[k];
          RaidUnits unit = k == 0 ? RaidUnits.PERCENT : RaidUnits.PLAIN;
          box(x + k * PH_STEP, by, PH_W, 8, shown(ph.get(key), unit), v -> put(ph, key, v, false, unit));
        }
        int rx = left() + cw() - MARGIN;
        add(new Btn(rx - 18, by, 18, "✕", false, () -> phases.size() > 1, () -> {
          phases.remove(idx);
          changed();
        }, List.of(Component.literal(h("remove", "Quitar de la lista")))));
      }, PH_X - 4, null, phaseTips()));
    }
  }

  private void weeklyRows(List<Row> out) {
    if (state.weekly().isEmpty()) return;
    JsonObject rot = section("rotation"), ent = section("entrance"), lim = section("limits"), q = section("queue");
    out.add(boolRow(Tr.s("zianutilities.raids.editor.f.weekly_enabled", "Raid semanal activada"), h("weekly_enabled", "Interruptor de la raid semanal. Necesita al menos una raid en la lista"), weekly, "enabled", "enabled"));
    out.add(choiceRow(Tr.s("zianutilities.raids.editor.f.dayOfWeek", "Día de rotación"), h("dayOfWeek", "Día de la semana en que cambia la raid. Clic para pasar al siguiente día"), rot, "dayOfWeek", "rotation.dayOfWeek", DAYS,
        v -> Tr.s("zianutilities.raids.editor.day." + v.toLowerCase(Locale.ROOT), v), "MONDAY"));
    out.add(textRow(Tr.s("zianutilities.raids.editor.f.time", "Hora de rotación"), h("time", "Hora a la que cambia, en 24 h. Ej.: 04:00"), rot, "time", "rotation.time", 8));
    if (advanced) out.add(textRow(Tr.s("zianutilities.raids.editor.f.zone", "Zona horaria"), h("zone", "Zona de la hora, ej.: Europe/Madrid. Vacío = la del servidor"), rot, "zone", "rotation.zone", 40,
        Tr.s("zianutilities.raids.editor.zone_hint", "Ej.: America/Mexico_City (vacío = la del servidor)")));
    if (advanced) out.add(choiceRow(Tr.s("zianutilities.raids.editor.f.pickOrder", "Orden de las raids"), h("pickOrder", "Secuencial: sigue el orden de la lista. Aleatorio: una al azar cada semana"), rot, "pickOrder", "rotation.pickOrder", List.of("SEQUENTIAL", "RANDOM"),
        v -> v.equals("SEQUENTIAL") ? Tr.s("zianutilities.raids.editor.v.sequential", "Secuencial") : Tr.s("zianutilities.raids.editor.v.random", "Aleatorio"), "SEQUENTIAL"));
    out.add(boolRow(Tr.s("zianutilities.raids.editor.f.announce", "Anunciar la nueva raid"), h("announce", "Avisa a todos los jugadores cuando cambia la raid"), rot, "announce", "rotation.announce"));
    out.add(entranceRow(ent));
    if (advanced) {
      out.add(dimensionRow(ent));
      out.add(numRow(Tr.s("zianutilities.raids.editor.f.x", "Entrada: X"), h("x", "Coordenada X de la entrada"), ent, "x", "entrance.x", false));
      out.add(numRow(Tr.s("zianutilities.raids.editor.f.y", "Entrada: Y"), h("y", "Altura de la entrada (-2.048 a 2.048)"), ent, "y", "entrance.y", false));
      out.add(numRow(Tr.s("zianutilities.raids.editor.f.z", "Entrada: Z"), h("z", "Coordenada Z de la entrada"), ent, "z", "entrance.z", false));
      out.add(numRow(Tr.s("zianutilities.raids.editor.f.yaw", "Entrada: giro"), h("yaw", "Hacia dónde mira el jugador al entrar, en grados (-360 a 360)"), ent, "yaw", "entrance.yaw", false));
    }
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.attemptsPerWeek", "Intentos por semana"), h("attemptsPerWeek", "Intentos que tiene cada jugador por semana; 0 = sin límite. Ej.: 3"), lim, "attemptsPerWeek", "limits.attemptsPerWeek", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardsPerWeek", "Premios por semana"), h("rewardsPerWeek", "Veces por semana que cada jugador puede ganar el premio; 0 = sin límite. Ej.: 1"), lim, "rewardsPerWeek", "limits.rewardsPerWeek", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.turnSeconds", "Cola: segundos para entrar"), h("turnSeconds", "Segundos que tiene el jugador llamado para acercarse al jefe (30 a 600). Ej.: 30"), q, "turnSeconds", "queue.turnSeconds", true));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.maxTurnMinutes", "Cola: minutos por turno"), h("maxTurnMinutes", "Minutos máximos que puede ocupar el jefe un jugador (1 a 120). Ej.: 15"), q, "maxTurnMinutes", "queue.maxTurnMinutes", true));
  }

  private int controlX() { return left() + LABEL_W; }

  private static String coord(JsonElement e) {
    return e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() ? "?" : num((long) e.getAsDouble());
  }

  /** The entrance in one row: «Entrada: Mundo normal · 123, -60, -45» and the button that takes the OP's own place; the exact numbers are in the tooltip. */
  private Row entranceRow(JsonObject ent) {
    String dim = show(ent.get("dimension"));
    boolean set = ent.has("x") && ent.has("y") && ent.has("z");
    String label = set ? Tr.s("zianutilities.raids.editor.entrance_row", "Entrada: %s · %s, %s, %s", dimName(dim.isEmpty() ? "minecraft:overworld" : dim), coord(ent.get("x")), coord(ent.get("y")), coord(ent.get("z")))
        : Tr.s("zianutilities.raids.editor.entrance_none", "Entrada: sin definir");
    String help = h("here", "Pulsa «Usar mi ubicación» para poner la entrada donde estás ahora, mirando hacia donde miras") + "\n"
        + Tr.s("zianutilities.raids.editor.entrance_exact", "Dimensión: %s", dim.isEmpty() ? "minecraft:overworld" : dim) + "\n"
        + Tr.s("zianutilities.raids.editor.entrance_xyz", "X: %s · Y: %s · Z: %s", show(ent.get("x")), show(ent.get("y")), show(ent.get("z"))) + "\n"
        + Tr.s("zianutilities.raids.editor.entrance_yaw", "Giro: %s grados", show(ent.get("yaw")));
    int bw = 150;
    return new Row(label, help, "entrance", y -> add(new Btn(left() + cw() - bw - 4, y + (ROW_H - BTN_H) / 2, bw, Tr.s("zianutilities.raids.editor.use_here", "Usar mi ubicación"), true, () -> true, this::useHere,
        List.of(Component.literal(h("here", "Pulsa «Usar mi ubicación» para poner la entrada donde estás ahora, mirando hacia donde miras"))))), cw() - bw - 8);
  }

  private void useHere() {
    var pl = Minecraft.getInstance().player;
    if (pl == null) return;
    JsonObject ent = section("entrance");
    ent.addProperty("dimension", pl.level().dimension().location().toString());
    ent.addProperty("x", Math.round(pl.getX() * 100) / 100.0);
    ent.addProperty("y", Math.round(pl.getY() * 100) / 100.0);
    ent.addProperty("z", Math.round(pl.getZ() * 100) / 100.0);
    ent.addProperty("yaw", Math.round(net.minecraft.util.Mth.wrapDegrees(pl.getYRot()) * 10) / 10.0);
    changed();
  }

  private void changed() {
    closeArmed = false;
    localNotice = null;
    noticeLive = false;
    badPath = "";
    refreshIssues();
    rebuildWidgets();
  }

  // ---------------------------------------------------------------- field rows

  private static String show(JsonElement e) {
    if (e == null || e.isJsonNull()) return "";
    if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
      double d = e.getAsDouble();
      return d == Math.rint(d) && Math.abs(d) < 1e15 ? Long.toString((long) d) : Double.toString(d);
    }
    return e.isJsonPrimitive() ? e.getAsString() : e.toString();
  }

  /** Writes what was typed: a number when it is one (so the checks can range it), the raw text otherwise (so the checks name the mistake). Empty removes the key. */
  private static void put(JsonObject o, String key, String text, boolean integer) {
    String t = text.trim().replace(',', '.');
    if (t.isEmpty()) {
      o.remove(key);
      return;
    }
    try {
      double d = Double.parseDouble(t);
      if (Double.isNaN(d) || Double.isInfinite(d)) throw new NumberFormatException();
      if (d == Math.rint(d) && Math.abs(d) < 1e15 && (integer || !t.contains("."))) o.addProperty(key, (long) d);
      else o.addProperty(key, d);
    } catch (NumberFormatException notANumber) {
      o.addProperty(key, text);
    }
  }

  private EditBox box(int x, int y, int w, int max, String value, Consumer<String> responder) {
    EditBox b = new EditBox(font, x, y, w, BTN_H, Component.literal(""));
    b.setMaxLength(max);
    b.setValue(value);
    b.setResponder(v -> {
      responder.accept(v);
      closeArmed = false;
      localNotice = null;
      noticeLive = false;
      badPath = "";
      refreshIssues();
    });
    addRenderableWidget(b);
    return b;
  }

  private Row numRow(String label, String help, JsonObject o, String key, String path, boolean integer) { return numRow(label, help, o, key, path, integer, RaidUnits.PLAIN); }

  /** A number field in the unit the OP reads (seconds, percent); the JSON keeps ticks and fractions. */
  private Row numRow(String label, String help, JsonObject o, String key, String path, boolean integer, RaidUnits unit) { return numRow(label, help, o, key, path, integer, unit, null); }

  /** fallback is what a raid without the key shows (the value the mod uses then), so the box is never empty. */
  private Row numRow(String label, String help, JsonObject o, String key, String path, boolean integer, RaidUnits unit, JsonElement fallback) {
    return new Row(label, help, path, y -> box(controlX(), y + (ROW_H - BTN_H) / 2, 110, 14, shown(o.has(key) || fallback == null ? o.get(key) : fallback, unit), v -> put(o, key, v, integer, unit)));
  }

  private static String shown(JsonElement e, RaidUnits unit) {
    if (unit == RaidUnits.PLAIN || e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return show(e);
    return unit.show(e.getAsDouble());
  }

  /** Like {@link #put(JsonObject, String, String, boolean)} for a value typed in seconds or percent: it is stored as ticks or as a fraction. */
  private static void put(JsonObject o, String key, String text, boolean integer, RaidUnits unit) {
    if (unit == RaidUnits.PLAIN) {
      put(o, key, text, integer);
      return;
    }
    String t = text.trim().replace(',', '.');
    try {
      double d = Double.parseDouble(t);
      if (Double.isNaN(d) || Double.isInfinite(d)) throw new NumberFormatException();
      double stored = unit.store(d);
      if (stored == Math.rint(stored) && Math.abs(stored) < 1e15) o.addProperty(key, (long) stored);
      else o.addProperty(key, stored);
    } catch (NumberFormatException notANumber) {
      put(o, key, text, integer);
    }
  }

  private Row textRow(String label, String help, JsonObject o, String key, String path, int max) { return textRow(label, help, o, key, path, max, null); }

  private Row textRow(String label, String help, JsonObject o, String key, String path, int max, String hint) {
    return new Row(label, help, path, y -> {
      EditBox b = box(controlX(), y + (ROW_H - BTN_H) / 2, cw() - LABEL_W, max, show(o.get(key)), v -> o.addProperty(key, v));
      if (hint != null) b.setHint(Component.literal(hint));
    });
  }

  private static String dimName(String id) {
    return switch (id) {
      case "minecraft:overworld" -> Tr.s("zianutilities.raids.editor.dim.overworld", "Mundo normal");
      case "minecraft:the_nether" -> Tr.s("zianutilities.raids.editor.dim.nether", "Nether");
      case "minecraft:the_end" -> Tr.s("zianutilities.raids.editor.dim.end", "End");
      default -> id;
    };
  }

  /** The dimensions of the server (the client knows them) one after another with a click; the id is in the tooltip. */
  private Row dimensionRow(JsonObject ent) {
    String cur = show(ent.get("dimension"));
    List<String> dims = new ArrayList<>();
    var pl = Minecraft.getInstance().player;
    if (pl != null) for (var k : pl.connection.levels()) dims.add(k.location().toString());
    java.util.Collections.sort(dims);
    if (dims.remove("minecraft:overworld")) dims.add(0, "minecraft:overworld");
    if (!dims.contains(cur) && !cur.isEmpty()) dims.add(cur);
    if (dims.isEmpty()) dims.add("minecraft:overworld");
    String help = h("dimension", "Dimensión del pedestal. Clic para pasar a la siguiente; el servidor solo admite las que existen");
    return new Row(Tr.s("zianutilities.raids.editor.f.dimension", "Entrada: dimensión"), help, "entrance.dimension", y ->
      add(new Btn(controlX(), y + (ROW_H - BTN_H) / 2, 200, dimName(cur), false, () -> true, () -> {
        ent.addProperty("dimension", dims.get((Math.max(0, dims.indexOf(cur)) + 1) % dims.size()));
        changed();
      }, List.of(Component.literal(help), Component.literal(cur).withStyle(net.minecraft.ChatFormatting.GRAY)))));
  }

  private Row boolRow(String label, String help, JsonObject o, String key, String path) { return boolRow(label, help, o, key, path, false); }

  /** {@code dflt}: what a missing key reads as (the option is on when the file never mentioned it). */
  private Row boolRow(String label, String help, JsonObject o, String key, String path, boolean dflt) {
    boolean on = o.has(key) ? o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isBoolean() && o.get(key).getAsBoolean() : dflt;
    return new Row(label, help, path, y -> add(new Btn(controlX(), y + (ROW_H - BTN_H) / 2, 110, on ? Tr.s("zianutilities.raids.editor.yes", "Sí") : Tr.s("zianutilities.raids.editor.no", "No"), on, () -> true, () -> {
      o.addProperty(key, !on);
      changed();
    }, List.of(Component.literal(help)))));
  }

  private Row choiceRow(String label, String help, JsonObject o, String key, String path, List<String> values, java.util.function.Function<String, String> names, String fallback) {
    String cur = o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    return new Row(label, help, path, y -> add(new Btn(controlX(), y + (ROW_H - BTN_H) / 2, 200, names.apply(cur), false, () -> true, () -> {
      int i = values.indexOf(cur);
      o.addProperty(key, values.get((i + 1) % values.size()));
      changed();
    }, List.of(Component.literal(help)))));
  }

  // ---------------------------------------------------------------- widgets

  private void add(AbstractButton b) { addRenderableWidget(b); }

  @Override
  protected void init() {
    fitViewport(VIEW_W, VIEW_H);
    suggestions.clear();
    speciesBox = null;
    queryBox = null;
    int x = left(), w = cw(), hy = headY();
    int rx = x + w - 64;
    add(new Btn(rx, hy, 64, Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, () -> true, this::onClose,
        List.of(Component.literal(Tr.s("zianutilities.raids.editor.close_tip", "Cierra el editor. Si hay cambios sin guardar, pide pulsar Cerrar otra vez para descartarlos")))));
    rx -= GAP + 80;
    boolean wk = weeklyGroup();
    add(new Btn(rx, hy, 80, Tr.s("zianutilities.raids.editor.save", "Guardar"), true, () -> !problemOpen(wk) && dirty(wk) && issues(wk).isEmpty(), this::save,
        List.of(Component.literal(!issues(wk).isEmpty() ? Tr.s("zianutilities.raids.editor.save_blocked", "Corrige lo marcado en rojo para poder guardar") : Tr.s("zianutilities.raids.editor.save_tip", "Comprueba todo en el servidor y guarda con copia de seguridad")))));
    rx -= GAP + 76;
    add(new Btn(rx, hy, 76, Tr.s("zianutilities.raids.editor.undo", "Deshacer"), false, () -> !problemOpen(wk), () -> send(wk ? RaidEditorNetwork.UNDO_WEEKLY : RaidEditorNetwork.UNDO_RAIDS, "", wk ? 1 : 0),
        List.of(Component.literal(Tr.s("zianutilities.raids.editor.undo_tip", "Vuelve al archivo anterior al último guardado de este archivo")))));
    int tx = x;
    for (int i = 0; i < TABS.length; i++) {
      int t = i;
      String label = Tr.s("zianutilities.raids.editor.tab_" + TABS[i], new String[] {"General", "Tiers", "Premios extra", "Raid semanal"}[i]);
      int tw = font.width(label) + 2 * MARGIN + 4;
      add(new Btn(tx, tabY(), tw, label, tab == i, () -> true, () -> {
        tab = t;
        scroll = 0;
        formIdx = -1;
        inRewards = false;
        picker = Picker.NONE;
        localNotice = null;
        rebuildWidgets();
      }, null));
      tx += tw + GAP;
    }
    add(new Btn(x + w - 120, tabY(), 120, Tr.s("zianutilities.raids.editor.advanced", "Avanzado: %s", advanced ? Tr.s("zianutilities.raids.editor.yes", "Sí") : Tr.s("zianutilities.raids.editor.no", "No")), advanced, () -> true, () -> {
      advanced = !advanced;
      scroll = 0;
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.raids.editor.advanced_tip", "Muestra los ajustes técnicos (aviso del ataque, tope de golpe, zona horaria, orden de las raids, coordenadas de la entrada, entrega de premios y animaciones). No se guarda: al abrir el editor vuelve a No")))));
    if (problemOpen(weeklyGroup())) return;
    if (selector() && picker == Picker.NONE) tierSelector();
    if (picker != Picker.NONE) pickerWidgets();
    else if (rewardsView()) rewardsWidgets();
    else if (tab == 3) raidsWidgets();
    else rowWidgets(rows());
  }

  private void tierSelector() {
    int x = left(), bw = (cw() - 6 * GAP) / 7;
    for (int t = 1; t <= 7; t++) {
      int n = t;
      add(new Btn(x + (t - 1) * (bw + GAP), mainY(), bw, Tr.s("zianutilities.raids.editor.tier_n", "Tier %s", t), tier == t, () -> true, () -> {
        tier = n;
        scroll = 0;
        picker = Picker.NONE;
        rebuildWidgets();
      }, null));
    }
  }

  /** How many rows the current view lists (the weekly list adds its raids under the settings, one placeholder when there are none). */
  private int itemCount() {
    if (weeklyList()) return rows().size() + Math.max(1, raidList().size());
    return rewardsView() ? extraList().size() : tab == 3 ? formRows().size() : rows().size();
  }

  private void scroll(int dir) {
    if (picker != Picker.NONE) return;
    scroll = Math.max(0, Math.min(Math.max(0, itemCount() - visibleRows()), scroll + dir * 2));
    rebuildWidgets();
  }

  private void rowWidgets(List<Row> rows) {
    scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), scroll));
    for (int i = scroll; i < rows.size() && i < scroll + visibleRows(); i++) rows.get(i).build().accept(listTop() + (i - scroll) * ROW_STEP);
  }

  private void send(byte op, String text, int file) {
    if (text.getBytes(StandardCharsets.UTF_8).length > RaidEditorNetwork.MAX_SEND_BYTES) {
      localNotice = Tr.s("zianutilities.raids.editor.too_big", "El documento es demasiado grande para enviarlo (máximo 30.000 bytes): quita premios o raids");
      return;
    }
    lastFile = file;
    RaidEditorNetwork.send(state.session(), op, text);
  }

  private void save() {
    boolean wk = weeklyGroup();
    send(wk ? RaidEditorNetwork.SAVE_WEEKLY : RaidEditorNetwork.SAVE_RAIDS, (wk ? weekly : raids).toString(), wk ? 1 : 0);
  }

  // ---------------------------------------------------------------- weekly raids: the list and the form

  private List<String> species() {
    if (speciesIds == null) {
      try {
        speciesIds = com.zianblk.zianutilities.neoforge.pase.PaseMons.speciesIds();
      } catch (RuntimeException | LinkageError unavailable) {
        speciesIds = List.of();
      }
    }
    return speciesIds;
  }

  private static String bare(String id) { return id.startsWith("cobblemon:") ? id.substring(10) : id; }

  private static String nice(String id) {
    String s = id.substring(id.indexOf(':') + 1).replace('_', ' ');
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private String raidSummary(JsonObject r) {
    JsonObject boss = r.has("boss") && r.get("boss").isJsonObject() ? r.getAsJsonObject("boss") : new JsonObject();
    JsonObject mon = boss.has("pokemon") && boss.get("pokemon").isJsonObject() ? boss.getAsJsonObject("pokemon") : new JsonObject();
    int tn = RaidEditorChecks.TIERS.indexOf(show(boss.get("raid_tier"))) + 1;
    return show(r.get("id")) + " · " + (show(mon.get("species")).isEmpty() ? "?" : nice(show(mon.get("species")))) + " · T" + (tn == 0 ? "?" : tn) + " · "
        + (show(r.get("mode")).equals("BATTLE") ? Tr.s("zianutilities.raids.editor.v.battle", "Batalla") : Tr.s("zianutilities.raids.editor.v.duel", "Duelo"));
  }

  private void raidsWidgets() {
    int x = left(), w = cw(), bw = (w - 3 * BAR_GAP) / 4;
    if (formIdx < 0) {
      JsonArray list = raidList();
      List<Row> settings = rows();
      int first = settings.size(), count = itemCount();
      scroll = Math.max(0, Math.min(Math.max(0, count - visibleRows()), scroll));
      Set<String> saved = savedIds();
      for (int i = scroll; i < count && i < scroll + visibleRows(); i++) {
        if (i < first) {
          settings.get(i).build().accept(listTop() + (i - scroll) * ROW_STEP);
          continue;
        }
        if (list.isEmpty()) break;
        int idx = i - first, by = listTop() + (i - scroll) * ROW_STEP + (ROW_H - BTN_H) / 2;
        String id = show(list.get(idx).getAsJsonObject().get("id"));
        int rx = x + w - MARGIN;
        add(new Btn(rx - 18, by, 18, "✕", false, () -> true, () -> {
          list.remove(idx);
          changed();
        }, List.of(Component.literal(h("remove_raid", "Quitar esta raid de la lista (se guarda al pulsar Guardar)")))));
        add(new Btn(rx - 18 - GAP - 64, by, 64, Tr.s("zianutilities.raids.editor.fix", "Fijar"), false, () -> saved.contains(id) && !dirty(true) && !state.activeId().equals(id), () -> send(RaidEditorNetwork.FIX, id, -1),
            List.of(Component.literal(h("fix", "Pone esta raid como la activa ahora. Solo con la lista guardada y sin cambios pendientes")))));
        add(new Btn(rx - 18 - 2 * GAP - 64 - 64, by, 64, Tr.s("zianutilities.raids.editor.edit", "Editar"), false, () -> true, () -> {
          formIdx = idx;
          scroll = 0;
          rebuildWidgets();
        }, null));
      }
      add(new Btn(x, footY(), bw, Tr.s("zianutilities.raids.editor.add_raid", "+ Raid semanal"), true, () -> list.size() < 40 && !state.weekly().isEmpty(), this::newRaid,
          List.of(Component.literal(h("add_raid", "Crea una raid nueva con valores de ejemplo; elige especie, tier y tipo en el formulario")))));
      return;
    }
    rowWidgets(formRows());
    if (speciesBox != null) setInitialFocus(speciesBox);
    showSuggestions();
    add(new Btn(x, footY(), bw, Tr.s("zianutilities.raids.editor.back", "Volver a la lista"), false, () -> true, () -> {
      formIdx = -1;
      scroll = 0;
      rebuildWidgets();
    }, null));
    int n = extraList().size();
    add(new Btn(x + bw + BAR_GAP, footY(), 2 * bw + BAR_GAP, Tr.s("zianutilities.raids.editor.extra_of_raid", "Premios extra de esta raid (%s)", n), true, () -> true, () -> {
      inRewards = true;
      scroll = 0;
      rebuildWidgets();
    }, List.of(Component.literal(h("extra_raid", "Premios que se dan además del botín de Raid Dens al llegar al daño requerido")))));
  }

  private Set<String> savedIds() {
    Set<String> out = new HashSet<>();
    JsonObject saved = parse(state.weekly());
    if (saved.has("raids") && saved.get("raids").isJsonArray()) for (JsonElement e : saved.getAsJsonArray("raids")) if (e.isJsonObject()) out.add(show(e.getAsJsonObject().get("id")));
    return out;
  }

  private void newRaid() {
    JsonArray list = raidList();
    Set<String> used = new HashSet<>();
    for (JsonElement e : list) used.add(show(e.getAsJsonObject().get("id")));
    int n = 1;
    while (used.contains("raid-" + n)) n++;
    JsonObject r = new JsonObject(), boss = new JsonObject(), mon = new JsonObject();
    r.addProperty("id", "raid-" + n);
    r.addProperty("displayName", Tr.s("zianutilities.raids.editor.new_name", "Nueva raid %s", n));
    r.addProperty("mode", "DUEL");
    mon.addProperty("species", "");
    boss.add("pokemon", mon);
    boss.addProperty("raid_tier", "TIER_FIVE");
    boss.addProperty("raid_type", "NORMAL");
    boss.addProperty("required_damage", 0.2);
    r.add("boss", boss);
    list.add(r);
    formIdx = list.size() - 1;
    scroll = 0;
    changed();
  }

  private List<Row> formRows() {
    List<Row> out = new ArrayList<>();
    if (formIdx < 0 || formIdx >= raidList().size()) return out;
    JsonObject r = raidObj(), boss = sub(r, "boss"), mon = sub(boss, "pokemon");
    String p = "raid." + formIdx + ".";
    out.add(textRow(Tr.s("zianutilities.raids.editor.f.id", "Id"), h("id", "Nombre interno, sin espacios: a-z, 0-9, _ y -. No se puede repetir. Ej.: semana-charizard"), r, "id", p + "id", 40));
    out.add(textRow(Tr.s("zianutilities.raids.editor.f.displayName", "Nombre visible"), h("displayName", "El nombre que ven los jugadores (hasta 80 caracteres). Ej.: Furia de Charizard"), r, "displayName", p + "displayName", 80));
    out.add(choiceRow(Tr.s("zianutilities.raids.editor.f.mode", "Modo"), h("mode", "Duelo: pelea de acción contra el jefe. Batalla: batalla Pokémon normal de Raid Dens"), r, "mode", p + "mode", List.of("DUEL", "BATTLE"),
        v -> v.equals("DUEL") ? Tr.s("zianutilities.raids.editor.v.duel", "Duelo") : Tr.s("zianutilities.raids.editor.v.battle", "Batalla"), "DUEL"));
    out.add(new Row(Tr.s("zianutilities.raids.editor.f.species", "Especie del jefe"), h("species", "Escribe parte del nombre y elige una sugerencia. Las de una generación cerrada no salen. Ej.: charizard"), p + "boss.pokemon.species", y -> {
      speciesBox = box(controlX(), y + (ROW_H - BTN_H) / 2, cw() - LABEL_W, 60, bare(show(mon.get("species"))), v -> {
        mon.addProperty("species", v.trim().toLowerCase(Locale.ROOT));
        showSuggestions();
      });
      speciesBox.setHint(Component.literal(Tr.s("zianutilities.raids.editor.species_hint", "Escribe parte del nombre, ej.: char")));
    }));
    out.add(choiceRow(Tr.s("zianutilities.raids.editor.f.raid_tier", "Tier del jefe"), h("raid_tier", "Dificultad de la raid de Raid Dens (1 a 7)"), boss, "raid_tier", p + "boss.raid_tier", RaidEditorChecks.TIERS,
        v -> Tr.s("zianutilities.raids.editor.tier_n", "Tier %s", RaidEditorChecks.TIERS.indexOf(v) + 1), "TIER_FIVE"));
    out.add(choiceRow(Tr.s("zianutilities.raids.editor.f.raid_type", "Tipo de la raid"), h("raid_type", "Tipo elemental de la raid (el tipo tera del jefe)"), boss, "raid_type", p + "boss.raid_type", RaidEditorChecks.TYPES, v -> nice(v.toLowerCase(Locale.ROOT)), "NORMAL"));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.required_damage", "Daño requerido"), h("required_damage", "Proporción de la vida del jefe (0 a 1) que hay que quitar para ganar el premio aunque pierdas. Ej.: 0,2 = 20 %"), boss, "required_damage", p + "boss.required_damage", false));
    out.add(boolRow(Tr.s("zianutilities.raids.editor.f.alphaBoss", "Jefe alfa"), h("alphaBoss", "El jefe sale como alfa de Cobblemon. La dificultad sigue siendo la del tier (vida, armadura, daño, fases). Vale desde la siguiente pelea."), r, "alphaBoss", p + "alphaBoss"));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.alphaRewardChance", "Premio alfa (%)"), h("alphaRewardChance", "Probabilidad de que el Pokémon que se gana al derrotar al jefe salga alfa. 0 = nunca. Los IVs perfectos mínimos se ajustan aparte. Ej.: 5. Vale desde la siguiente pelea."), r, "alphaRewardChance", p + "alphaRewardChance", false, RaidUnits.PERCENT, new com.google.gson.JsonPrimitive(0)));
    out.add(boolRow(Tr.s("zianutilities.raids.editor.f.shinyBoss", "Jefe shiny"), h("shinyBoss", "El jefe sale como shiny. La dificultad no cambia. Vale desde la siguiente pelea."), r, "shinyBoss", p + "shinyBoss"));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.shinyRewardChance", "Premio shiny (%)"), h("shinyRewardChance", "Probabilidad de que el Pokémon que se gana al derrotar al jefe salga shiny. 0 = lo que decida Raid Dens (su probabilidad shiny del tier). Con más de 0 decide esta probabilidad. Ej.: 1. Vale desde la siguiente pelea."), r, "shinyRewardChance", p + "shinyRewardChance", false, RaidUnits.PERCENT, new com.google.gson.JsonPrimitive(0)));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardChance", "Premio: probabilidad (%)"), h("rewardChance", "Probabilidad de que el jugador se lleve el Pokémon al ganar. Si no le toca, recibe el botín de la raid. 100 = siempre. Ej.: 45"), r, "rewardChance", p + "rewardChance", false, RaidUnits.PERCENT, new com.google.gson.JsonPrimitive(0.4)));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardIvMin", "Premio: IVs mínimo"), h("rewardIvMin", "IVs mínimo: cada estadística del Pokémon de premio sale al azar entre este valor y el máximo (0 a 31). Sustituye la cifra «IVs perfectos» de Raid Dens de este tier. Ej.: 25"), r, "rewardIvMin", p + "rewardIvMin", true, RaidUnits.PLAIN, new com.google.gson.JsonPrimitive(25)));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardIvMax", "Premio: IVs máximo"), h("rewardIvMax", "IVs máximo: cada estadística del Pokémon de premio sale al azar entre el mínimo y este valor (0 a 31). Ej.: 31"), r, "rewardIvMax", p + "rewardIvMax", true, RaidUnits.PLAIN, new com.google.gson.JsonPrimitive(31)));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardPerfectIvs", "Premio: IVs a 31 garantizados"), h("rewardPerfectIvs", "IVs a 31 garantizados: cuántas estadísticas salen siempre a 31 (0 a 6; 0 = ninguna garantizada, solo el azar). Ej.: 0"), r, "rewardPerfectIvs", p + "rewardPerfectIvs", true, RaidUnits.PLAIN, new com.google.gson.JsonPrimitive(0)));
    out.add(numRow(Tr.s("zianutilities.raids.editor.f.rewardLevel", "Premio: nivel"), h("rewardLevel", "Nivel del Pokémon de premio (1 a 100). Vacío = el que decida Raid Dens. Ej.: 70"), r, "rewardLevel", p + "rewardLevel", true, RaidUnits.PLAIN));
    out.add(textRow(Tr.s("zianutilities.raids.editor.f.loot_table", "Tabla de botín"), h("loot_table", "Id de la tabla de botín de Raid Dens que se da de premio; el servidor comprueba que existe. Ej.: cobblemonraiddens:raid/tier_5. Vacío = la del tier"), boss, "loot_table", p + "boss.loot_table", 100));
    return out;
  }

  /** Up to three species that contain what was typed (starting with it first), never the ones the generation filter has closed; a click puts one in the box. */
  private void showSuggestions() {
    for (AbstractButton b : suggestions) removeWidget(b);
    suggestions.clear();
    if (speciesBox == null) return;
    String q = speciesBox.getValue().trim().toLowerCase(Locale.ROOT);
    int sy = bar1Y(), x = left(), bw = (cw() - 2 * GAP) / 3;
    if (q.isEmpty()) return;
    List<String> starts = new ArrayList<>(), contains = new ArrayList<>();
    for (String id : species()) {
      String b = bare(id);
      if (denied.contains(id) || denied.contains(b) || b.equals(q)) continue;
      if (b.startsWith(q)) starts.add(id);
      else if (id.contains(q)) contains.add(id);
    }
    starts.addAll(contains);
    for (int i = 0; i < Math.min(3, starts.size()); i++) {
      String id = starts.get(i);
      Btn b = new Btn(x + i * (bw + GAP), sy, bw, nice(id), false, () -> true, () -> {
        speciesBox.setValue(bare(id));
        setFocused(speciesBox);
      }, List.of(Component.literal(Tr.s("zianutilities.raids.editor.suggest_tip", "Clic para usar esta especie")), Component.literal(id).withStyle(net.minecraft.ChatFormatting.GRAY)));
      suggestions.add(b);
      addRenderableWidget(b);
    }
  }

  // ---------------------------------------------------------------- extra prizes (a tier or a weekly raid)

  private JsonObject extraOwner() { return tab == 2 ? tierObj() : raidObj(); }

  private String extraPath() { return tab == 2 ? "tier." + tier + ".extra" : "raid." + formIdx + ".extra"; }

  /** The list as it is now; a raid or tier that has none reads as an empty one (looking at a screen never changes the draft). */
  private JsonArray extraList() {
    if (tab == 3 && (formIdx < 0 || formIdx >= raidList().size())) return new JsonArray();
    if (tab == 2 && state.raids().isEmpty()) return new JsonArray();
    JsonObject o = extraOwner();
    return o.has("extraRewards") && o.get("extraRewards").isJsonArray() ? o.getAsJsonArray("extraRewards") : new JsonArray();
  }

  private JsonArray extraListForWrite() {
    JsonObject o = extraOwner();
    if (!o.has("extraRewards") || !o.get("extraRewards").isJsonArray()) o.add("extraRewards", new JsonArray());
    return o.getAsJsonArray("extraRewards");
  }

  private static JsonObject rewardOf(JsonElement entry) {
    return entry.getAsJsonObject().has("reward") && entry.getAsJsonObject().get("reward").isJsonObject() ? entry.getAsJsonObject().getAsJsonObject("reward") : new JsonObject();
  }

  private ItemStack iconOf(JsonObject rw) {
    return switch (show(rw.get("type"))) {
      case "item" -> stack(show(rw.get("item")));
      case "coins" -> stack(show(rw.get("currency")));
      case "pokemon" -> {
        ItemStack ball = stack("cobblemon:poke_ball");
        yield ball.isEmpty() ? new ItemStack(Items.EGG) : ball;
      }
      case "command" -> new ItemStack(Items.COMMAND_BLOCK);
      default -> ItemStack.EMPTY;
    };
  }

  private static ItemStack stack(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    var item = key == null ? Items.AIR : BuiltInRegistries.ITEM.getOptional(key).orElse(Items.AIR);
    return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
  }

  private String describe(JsonObject rw) {
    switch (show(rw.get("type"))) {
      case "item" -> {
        ItemStack s = stack(show(rw.get("item")));
        return (s.isEmpty() ? nice(show(rw.get("item"))) : s.getHoverName().getString()) + (rw.has("count") && rw.get("count").getAsInt() > 1 ? " x" + num(rw.get("count").getAsInt()) : "");
      }
      case "coins" -> {
        ItemStack s = stack(show(rw.get("currency")));
        return num(rw.has("amount") ? rw.get("amount").getAsLong() : 0) + " " + (s.isEmpty() ? nice(show(rw.get("currency"))) : s.getHoverName().getString());
      }
      case "command" -> {
        return Tr.s("zianutilities.raids.editor.command_row", "Comando: /%s", show(rw.get("command")));
      }
      case "pokemon" -> {
        List<String> parts = new ArrayList<>();
        parts.add(rw.has("species") ? Tr.s("zianutilities.raids.editor.pokemon_row", "Pokémon: %s", nice(show(rw.get("species")))) : Tr.s("zianutilities.raids.editor.pokemon_any", "Pokémon aleatorio"));
        parts.add(Tr.s("zianutilities.raids.editor.pk_level", "Nv %s", rw.has("level") ? rw.get("level").getAsInt() : 1));
        if (rw.has("shiny") && rw.get("shiny").getAsBoolean()) parts.add("Shiny");
        if (rw.has("alpha") && rw.get("alpha").getAsBoolean()) parts.add(Tr.s("zianutilities.raids.editor.pk_alpha", "Alfa"));
        return String.join(" · ", parts);
      }
      default -> {
        return show(rw.get("type"));
      }
    }
  }

  private void rewardsWidgets() {
    int x = left(), w = cw();
    JsonArray list = extraList();
    scroll = Math.max(0, Math.min(Math.max(0, list.size() - visibleRows()), scroll));
    for (int i = scroll; i < list.size() && i < scroll + visibleRows(); i++) {
      int idx = i, by = listTop() + (i - scroll) * ROW_STEP + (ROW_H - BTN_H) / 2;
      JsonObject entry = list.get(i).getAsJsonObject(), rw = rewardOf(entry);
      int rx = x + w - MARGIN;
      add(new Btn(rx - 18, by, 18, "✕", false, () -> true, () -> {
        list.remove(idx);
        changed();
      }, List.of(Component.literal(h("remove", "Quitar de la lista")))));
      boolean on = !entry.has("enabled") || entry.get("enabled").getAsBoolean();
      int ax = rx - 18 - GAP - 62;
      add(new Btn(ax, by, 62, on ? Tr.s("zianutilities.raids.editor.on", "Activa") : Tr.s("zianutilities.raids.editor.off", "Inactiva"), on, () -> true, () -> {
        if (on) entry.addProperty("enabled", false);
        else entry.remove("enabled");
        changed();
      }, List.of(Component.literal(h("active", "Una entrada inactiva se queda en la lista pero no sale en el sorteo")))));
      int wx = ax - GAP - NUM_W;
      EditBox wb = box(wx, by, NUM_W, 7, show(entry.get("weight")), v -> put(entry, "weight", v, true));
      wb.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(h("weight", "Peso en el sorteo: cuanto mayor, más probable. Ejemplo: pesos 30 y 10 dan 75 % y 25 %"))));
      wb.setHint(Component.literal(Tr.s("zianutilities.raids.editor.hint.weight", "peso")));
      String type = show(rw.get("type"));
      if (type.equals("item") || type.equals("coins")) {
        String key = type.equals("item") ? "count" : "amount";
        EditBox qb = box(wx - GAP - NUM_W, by, NUM_W, 7, show(rw.get(key)), v -> put(rw, key, v, true));
        qb.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(h("quantity", "Cantidad que se entrega al ganar. Ejemplo: 5 entrega x5"))));
        qb.setHint(Component.literal(Tr.s("zianutilities.raids.editor.hint.quantity", "cantidad")));
      }
    }
    int bw = (w - 3 * BAR_GAP) / 4, y = bar1Y();
    boolean cmd = state.op4();
    add(new Btn(x, y, bw, Tr.s("zianutilities.raids.editor.add_hand", "+ Ítem de la mano"), false, () -> true, this::addHand,
        List.of(Component.literal(Tr.s("zianutilities.raids.editor.add_hand_tip", "Añade el ítem que llevas en la mano, con nombre, lore y todos sus componentes")))));
    add(new Btn(x + (bw + BAR_GAP), y, bw, Tr.s("zianutilities.raids.editor.add_item", "+ Ítem por id"), false, () -> true, () -> open(Picker.ITEM), null));
    add(new Btn(x + 2 * (bw + BAR_GAP), y, bw, Tr.s("zianutilities.raids.editor.add_coin", "+ AveCoins"), false, () -> true, () -> open(Picker.COIN), null));
    add(new Btn(x + 3 * (bw + BAR_GAP), y, bw, Tr.s("zianutilities.raids.editor.add_command", "+ Comando"), false, () -> cmd, () -> open(Picker.COMMAND),
        cmd ? null : List.of(Component.literal(Tr.s("zianutilities.raids.editor.command_op4", "Los comandos exigen OP de nivel 4")))));
    add(new Btn(x, footY(), bw, Tr.s("zianutilities.raids.editor.add_pokemon", "+ Pokémon"), false, () -> true, () -> open(Picker.POKEMON),
        List.of(Component.literal(Tr.s("zianutilities.raids.editor.add_pokemon_tip", "Añade un Pokémon: una especie concreta o uno al azar con filtros (legendario, shiny, alfa, nivel, IV)")))));
    if (tab == 3) add(new Btn(x + 3 * (bw + BAR_GAP), footY(), bw, Tr.s("zianutilities.raids.editor.back_form", "Volver a la raid"), false, () -> true, () -> {
      inRewards = false;
      scroll = 0;
      rebuildWidgets();
    }, null));
  }

  private void open(Picker next) {
    picker = next;
    scroll = 0;
    query = "";
    rebuildWidgets();
  }

  private void addEntry(JsonObject reward, int weight) {
    JsonObject e = new JsonObject();
    e.addProperty("weight", weight);
    e.add("reward", reward);
    JsonArray list = extraListForWrite();
    if (list.size() >= 100) {
      localNotice = Tr.s("zianutilities.raids.editor.list_full", "No caben más premios en esta lista");
    } else {
      list.add(e);
      scroll = Math.max(0, list.size() - 1);
    }
    picker = Picker.NONE;
    changed();
  }

  private static JsonObject itemReward(String id, int count, String components) {
    JsonObject o = new JsonObject();
    o.addProperty("type", "item");
    o.addProperty("item", id);
    o.addProperty("count", count);
    if (components != null) o.addProperty("components", components);
    return o;
  }

  private void addHand() {
    var player = Minecraft.getInstance().player;
    ItemStack held = player == null ? ItemStack.EMPTY : player.getMainHandItem();
    if (held.isEmpty()) {
      localNotice = Tr.s("zianutilities.raids.editor.hold_item", "Sostén en la mano el ítem que quieras añadir");
      return;
    }
    String components = RewardStacks.components(held, Minecraft.getInstance().level.registryAccess());
    if (components != null && components.length() > 6000) {
      localNotice = Tr.s("zianutilities.raids.editor.too_much_data", "Ese ítem lleva demasiados datos para guardarlo como premio");
      return;
    }
    addEntry(itemReward(BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), Math.min(held.getCount(), 6400), components), 10);
  }

  private void pickerWidgets() {
    int px = left(), pw = cw(), y = listTop();
    add(new Btn(px + pw - 90, mainY(), 90, Tr.s("zianutilities.raids.editor.cancel", "Cancelar"), false, () -> true, () -> {
      picker = Picker.NONE;
      rebuildWidgets();
    }, null));
    switch (picker) {
      case ITEM -> {
        queryBox = box(px, y, pw, 60, query, v -> {
          query = v;
          showMatches();
        });
        queryBox.setHint(Component.literal(Tr.s("zianutilities.raids.editor.search_hint", "Escribe parte del id o del nombre")));
        setInitialFocus(queryBox);
        showMatches();
      }
      case COIN -> {
        int i = 0;
        for (String coin : RewardChecks.COINS) {
          ItemStack icon = stack(coin);
          add(new Btn(px, y + i++ * ROW_STEP, pw, (icon.isEmpty() ? "" : icon.getHoverName().getString() + " · ") + coin, false, () -> true, () -> {
            JsonObject o = new JsonObject();
            o.addProperty("type", "coins");
            o.addProperty("currency", coin);
            o.addProperty("amount", 100);
            addEntry(o, 10);
          }, null));
        }
      }
      case COMMAND -> {
        EditBox b = box(px, y, pw, 256, command, v -> command = v);
        b.setHint(Component.literal(Tr.s("zianutilities.raids.editor.command_hint", "Comando de la lista blanca, sin barra")));
        setInitialFocus(b);
        add(new Btn(px, y + BTN_H + GAP, 120, Tr.s("zianutilities.raids.editor.add_confirm", "Añadir"), true, () -> state.op4() && !command.isBlank(), () -> {
          JsonObject o = new JsonObject();
          o.addProperty("type", "command");
          o.addProperty("command", command.trim());
          addEntry(o, 10);
        }, null));
      }
      case POKEMON -> pokemonWidgets();
      default -> { }
    }
  }

  private void showMatches() {
    for (AbstractButton b : suggestions) removeWidget(b);
    suggestions.clear();
    String q = query.trim().toLowerCase(Locale.ROOT);
    matches.clear();
    if (!q.isEmpty())
      for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
        var item = BuiltInRegistries.ITEM.get(id);
        if (item != Items.AIR && (id.toString().contains(q) || item.getDescription().getString().toLowerCase(Locale.ROOT).contains(q))) matches.add(id);
      }
    matches.sort(null);
    int px = left(), pw = cw(), y = listTop() + BTN_H + GAP;
    int rows = Math.max(1, (listBottom() - y + GAP) / ROW_STEP);
    for (int i = 0; i < rows && i < matches.size(); i++) {
      ResourceLocation id = matches.get(i);
      ItemStack icon = new ItemStack(BuiltInRegistries.ITEM.get(id));
      Btn b = new Btn(px, y + i * ROW_STEP, pw, icon.getHoverName().getString() + " · " + id, false, () -> true, () -> addEntry(itemReward(id.toString(), 1, null), 10), null);
      suggestions.add(b);
      addRenderableWidget(b);
    }
  }

  private int line(int n) { return listTop() + n * (BTN_H + GAP); }

  private void pokemonWidgets() {
    int fx = left() + 120, fw = left() + cw() - fx;
    add(new Btn(fx, line(0), 110, pkRandom ? Tr.s("zianutilities.raids.editor.pk_random", "Aleatoria") : Tr.s("zianutilities.raids.editor.pk_fixed", "Concreta"), false, () -> true, () -> {
      pkRandom = !pkRandom;
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.raids.editor.pk_mode_tip", "Aleatoria: el servidor sortea la especie entre las que cumplan los filtros. Concreta: una especie que eliges. Clic para cambiar")))));
    int n = pkRandom ? 2 : 4;
    if (!pkRandom) {
      speciesBox = box(fx + 114, line(0), fw - 114, 64, pkSpecies, v -> {
        pkSpecies = v;
        pkSuggestions(fx, fw);
      });
      speciesBox.setHint(Component.literal(Tr.s("zianutilities.raids.editor.species_hint", "Escribe parte del nombre, ej.: char")));
      setInitialFocus(speciesBox);
      pkSuggestions(fx, fw);
    } else {
      add(new Btn(fx, line(1), 220, new String[] {Tr.s("zianutilities.raids.editor.pk_legend_any", "Cualquiera"), Tr.s("zianutilities.raids.editor.pk_legend_only", "Solo legendarios"), Tr.s("zianutilities.raids.editor.pk_legend_none", "Sin legendarios")}[pkLegend], false, () -> true, () -> {
        pkLegend = (pkLegend + 1) % 3;
        rebuildWidgets();
      }, List.of(Component.literal(Tr.s("zianutilities.raids.editor.pk_legend_tip", "Qué especies pueden salir: cualquiera, solo legendarios y míticos, o ninguno. Clic para cambiar")))));
    }
    add(new Btn(fx, line(n), 108, Tr.s("zianutilities.raids.editor.pk_shiny", "Shiny: %s", pkShiny ? Tr.s("zianutilities.raids.editor.yes", "Sí") : Tr.s("zianutilities.raids.editor.no", "No")), pkShiny, () -> true, () -> {
      pkShiny = !pkShiny;
      rebuildWidgets();
    }, null));
    add(new Btn(fx + 112, line(n), 108, Tr.s("zianutilities.raids.editor.pk_alpha_btn", "Alfa: %s", pkAlpha ? Tr.s("zianutilities.raids.editor.yes", "Sí") : Tr.s("zianutilities.raids.editor.no", "No")), pkAlpha, () -> true, () -> {
      pkAlpha = !pkAlpha;
      rebuildWidgets();
    }, null));
    digitsBox(fx, line(n + 1), 60, 3, pkLevel, v -> pkLevel = v);
    EditBox min = digitsBox(fx, line(n + 2), 50, 2, pkIvMin, v -> pkIvMin = v);
    min.setHint(Component.literal(Tr.s("zianutilities.raids.editor.pk_iv_min_hint", "mín")));
    EditBox max = digitsBox(fx + 56, line(n + 2), 50, 2, pkIvMax, v -> pkIvMax = v);
    max.setHint(Component.literal(Tr.s("zianutilities.raids.editor.pk_iv_max_hint", "máx")));
    digitsBox(fx, line(n + 3), 50, 1, pkPerfect, v -> pkPerfect = v);
    add(new Btn(fx, line(n + 4), 120, Tr.s("zianutilities.raids.editor.add_confirm", "Añadir"), true, () -> true, this::submitPokemon, null));
  }

  private EditBox digitsBox(int x, int y, int w, int max, String value, Consumer<String> r) {
    EditBox b = box(x, y, w, max, value, r);
    b.setFilter(t -> t.chars().allMatch(Character::isDigit));
    return b;
  }

  private void pkSuggestions(int fx, int fw) {
    for (AbstractButton b : suggestions) removeWidget(b);
    suggestions.clear();
    String q = pkSpecies.trim().toLowerCase(Locale.ROOT);
    if (q.isEmpty()) return;
    List<String> starts = new ArrayList<>(), contains = new ArrayList<>();
    for (String id : species()) {
      String b = bare(id);
      if (b.equals(q)) continue;
      if (b.startsWith(q)) starts.add(id);
      else if (id.contains(q)) contains.add(id);
    }
    starts.addAll(contains);
    for (int i = 0; i < Math.min(3, starts.size()); i++) {
      String id = starts.get(i);
      Btn b = new Btn(fx, line(1 + i), fw, nice(id) + " · " + id, false, () -> true, () -> {
        pkSpecies = bare(id);
        speciesBox.setValue(pkSpecies);
        setFocused(speciesBox);
      }, null);
      suggestions.add(b);
      addRenderableWidget(b);
    }
  }

  private static long digits(String text, long fallback) {
    try {
      return text == null || text.isBlank() ? fallback : Long.parseLong(text.trim());
    } catch (NumberFormatException tooBig) {
      return fallback;
    }
  }

  private void submitPokemon() {
    long level = digits(pkLevel, -1), min = digits(pkIvMin, -1), max = digits(pkIvMax, -1), perfect = digits(pkPerfect, -1);
    String bad = null;
    if (level < 1 || level > 100) bad = Tr.s("zianutilities.raids.editor.range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", 1, 100, 30);
    else if (min < 0 || min > 31 || max < 0 || max > 31) bad = Tr.s("zianutilities.raids.editor.range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", 0, 31, 31);
    else if (min > max) bad = Tr.s("zianutilities.raids.editor.pk_iv_order", "El IV mínimo no puede ser mayor que el máximo");
    else if (perfect < 0 || perfect > 6) bad = Tr.s("zianutilities.raids.editor.range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", 0, 6, 0);
    else if (perfect > 0 && max < 31) bad = Tr.s("zianutilities.raids.editor.pk_perfect_conflict", "Los IV perfectos piden un IV máximo de 31");
    else if (!pkRandom && pkSpecies.isBlank()) bad = Tr.s("zianutilities.raids.editor.pk_need_species", "Escribe la especie o elige «Aleatoria»");
    if (bad != null) {
      localNotice = bad;
      return;
    }
    JsonObject o = new JsonObject();
    o.addProperty("type", "pokemon");
    if (!pkRandom) o.addProperty("species", pkSpecies.trim().toLowerCase(Locale.ROOT));
    o.addProperty("legendary", pkRandom ? new String[] {"any", "only", "none"}[pkLegend] : "any");
    o.addProperty("level", level);
    o.addProperty("shiny", pkShiny);
    o.addProperty("alpha", pkAlpha);
    if (min > 0) o.addProperty("iv_min", min);
    if (max < 31) o.addProperty("iv_max", max);
    if (perfect > 0) o.addProperty("min_perfect_ivs", perfect);
    addEntry(o, 10);
  }

  // ---------------------------------------------------------------- input

  private int barX() { return left() + cw() + 2; }

  private boolean scrollable() { return picker == Picker.NONE && !problemOpen(weeklyGroup()) && itemCount() > visibleRows(); }

  /** The thin bar at the right of the list: the thumb is as long as the part of the list that shows. */
  private int[] thumb() {
    int top = listTop(), track = listBottom() - top, total = itemCount(), vis = visibleRows();
    int len = Math.max(14, track * vis / total);
    int at = top + (track - len) * scroll / Math.max(1, total - vis);
    return new int[] {at, len};
  }

  private void scrollToBar(double y) {
    int top = listTop(), track = listBottom() - top, total = itemCount(), vis = visibleRows(), len = thumb()[1];
    double frac = Math.max(0, Math.min(1, (y - top - len / 2.0) / Math.max(1, track - len)));
    int next = (int) Math.round(frac * (total - vis));
    if (next != scroll) {
      scroll = next;
      rebuildWidgets();
    }
  }

  @Override
  protected boolean canvasMouseClicked(double x, double y, int button) {
    if (button == 0 && scrollable() && x >= barX() - 2 && x <= barX() + 5 && y >= listTop() && y <= listBottom()) {
      dragging = true;
      scrollToBar(y);
      return true;
    }
    return super.canvasMouseClicked(x, y, button);
  }

  @Override
  protected boolean canvasMouseDragged(double x, double y, int button, double dx, double dy) {
    if (dragging) {
      scrollToBar(y);
      return true;
    }
    return super.canvasMouseDragged(x, y, button, dx, dy);
  }

  @Override
  protected boolean canvasMouseReleased(double x, double y, int button) {
    dragging = false;
    return super.canvasMouseReleased(x, y, button);
  }

  @Override
  protected boolean canvasMouseScrolled(double x, double y, double dx, double dy) {
    scroll(dy < 0 ? 1 : -1);
    return true;
  }

  @Override
  public boolean keyPressed(int key, int scan, int modifiers) {
    if (key == 256 && picker != Picker.NONE) {
      picker = Picker.NONE;
      rebuildWidgets();
      return true;
    }
    return super.keyPressed(key, scan, modifiers);
  }

  /** With unsaved changes the first press only warns; pressing Cerrar (or Esc) again drops them. */
  @Override
  public void onClose() {
    boolean unsaved = (!state.raids().isEmpty() && dirty(false)) || (!state.weekly().isEmpty() && dirty(true));
    if (unsaved && !closeArmed) {
      closeArmed = true;
      noticeLive = false;
      localNotice = Tr.s("zianutilities.raids.editor.close_confirm", "Hay cambios sin guardar. Pulsa Cerrar otra vez para descartarlos, o Guardar para conservarlos");
      return;
    }
    super.onClose();
  }

  @Override
  public void removed() {
    RaidEditorNetwork.send(state.session(), RaidEditorNetwork.CLOSE, "");
  }

  @Override
  public boolean isPauseScreen() { return false; }

  // ---------------------------------------------------------------- layout debug

  private record TextRect(String text, int x, int y, int w, int h, int[] box) {}

  private final List<TextRect> rects = new ArrayList<>();
  private List<Component> tip = List.of();
  private int[] tipBox;
  private final Set<String> reported = new HashSet<>();

  private void str(GuiGraphics g, String text, int x, int y, int color, int[] box) {
    g.drawString(font, text, x, y, color);
    if (DEBUG_LAYOUT && !text.isBlank()) rects.add(new TextRect(text, x, y, font.width(text), 8, box));
  }

  private String ellipsize(String text, int w) {
    if (font.width(text) <= w) return text;
    return font.plainSubstrByWidth(text, Math.max(1, w - font.width("…"))) + "…";
  }

  /** Same rule as the pass editor: texts must not overlap, leave their box, or come within 2 px of its edge (accents rise 2 px). */
  private void checkLayout() {
    if (!DEBUG_LAYOUT) return;
    for (int i = 0; i < rects.size(); i++) {
      TextRect a = rects.get(i);
      int[] box = a.box() == null ? new int[] {0, 0, width, height} : a.box();
      if (a.x() < box[0] || a.y() < box[1] || a.x() + a.w() > box[2] || a.y() + a.h() > box[3]) report("fuera de su caja", a, null);
      else if (a.x() - box[0] < 2 || a.y() - 2 - box[1] < 2 || box[2] - (a.x() + a.w()) < 2 || box[3] - (a.y() + a.h()) < 2) report("a menos de 2 px del borde", a, null);
      for (int j = i + 1; j < rects.size(); j++) {
        TextRect b = rects.get(j);
        if (a.x() < b.x() + b.w() && b.x() < a.x() + a.w() && a.y() < b.y() + b.h() && b.y() < a.y() + a.h()) report("solapado", a, b);
      }
    }
    rects.clear();
  }

  private void report(String why, TextRect a, TextRect b) {
    String key = why + "|" + a.text() + "|" + (b == null ? "" : b.text());
    if (reported.add(key)) org.slf4j.LoggerFactory.getLogger("ZianUtilities/RaidEditorScreen").error("ZIAN-LAYOUT-OVERLAP {} '{}' [{},{} {}x{}]{}", why, a.text(), a.x(), a.y(), a.w(), a.h(),
        b == null ? "" : " con '" + b.text() + "' [" + b.x() + "," + b.y() + " " + b.w() + "x" + b.h() + "]");
  }

  // ---------------------------------------------------------------- drawing

  @Override
  public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

  private static String num(long n) {
    String s = String.format(Locale.ROOT, "%,d", n);
    String lang = Minecraft.getInstance().options.languageCode;
    return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es") ? s.replace(',', '.') : s;
  }

  private static boolean has(String text) { return text != null && !text.isEmpty(); }

  private boolean bad(String path) {
    for (RaidEditorChecks.Issue i : issues(weeklyGroup())) if (i.path().equals(path) || i.path().startsWith(path + ".")) return true;
    return path.equals(badPath) || (!badPath.isEmpty() && badPath.startsWith(path + "."));
  }

  private String firstIssue() {
    var list = issues(weeklyGroup());
    if (list.isEmpty()) return "";
    var i = list.get(0);
    return Tr.decS(Tr.enc(i.key(), i.es(), i.args().toArray()));
  }

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    int x = left(), w = cw(), hy = headY();
    int room = w - 64 - 80 - 76 - 3 * GAP;
    str(g, ellipsize(Tr.s("zianutilities.raids.editor.title", "Editor de raids"), room - 6), x + 2, hy + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {x, hy, x + room, hy + BTN_H});
    drawNotice(g, x, w);
    tip = List.of();
    tipBox = null;
    int px = left(), pw = cw();
    if (problemOpen(weeklyGroup())) {
      str(g, ellipsize(Tr.decS(weeklyGroup() ? state.weeklyProblem() : state.raidsProblem()), pw - 12), px + 6, listTop() + 6, RED, new int[] {px, listTop(), px + pw, listTop() + ROW_H});
    } else if (picker == Picker.POKEMON) {
      drawPokemonLabels(g);
    } else if (picker == Picker.COMMAND) {
      int ny = listTop() + 2 * (BTN_H + GAP);
      str(g, ellipsize(Tr.s("zianutilities.raids.editor.command_note", "Solo comandos de la lista blanca (config/zianutilities-pase-commands.json); esa lista se edita por archivo o consola, nunca aquí"), pw - 12), px + 6, ny, ZianTheme.TEXT_MUTED, new int[] {px, ny - 4, px + pw, ny + 12});
    } else if (picker == Picker.NONE) {
      if (rewardsView()) {
        JsonArray list = extraList();
        if (list.isEmpty())
          str(g, ellipsize(Tr.s("zianutilities.raids.editor.empty_extra", "Sin premios extra: solo se da el botín de Raid Dens. Añade uno con los botones de abajo"), pw - 12), px + 6, listTop() + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, listTop(), px + pw, listTop() + ROW_H});
        long total = 0;
        for (JsonElement e : list) total += activeWeight(e.getAsJsonObject());
        for (int i = scroll; i < list.size() && i < scroll + visibleRows(); i++) {
          int ry = listTop() + (i - scroll) * ROW_STEP;
          JsonObject entry = list.get(i).getAsJsonObject(), rw = rewardOf(entry);
          boolean bad = bad(extraPath() + "." + i);
          g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
          g.renderOutline(px, ry, pw, ROW_H, bad ? RED : ZianTheme.GOLD_DARK);
          ItemStack icon = iconOf(rw);
          if (!icon.isEmpty()) g.renderItem(icon, px + 4, ry + (ROW_H - 16) / 2);
          String type = show(rw.get("type"));
          int nameRight = px + pw - MARGIN - 18 - GAP - 62 - GAP - NUM_W - (type.equals("item") || type.equals("coins") ? GAP + NUM_W : 0) - GAP;
          String name = describe(rw);
          str(g, ellipsize(name, nameRight - px - 28), px + 26, ry + (ROW_H - 8) / 2, bad ? RED : ZianTheme.TEXT, new int[] {px + 24, ry, nameRight + 2, ry + ROW_H});
          if (mx >= px && mx < nameRight && my >= ry && my < ry + ROW_H) {
            tipBox = new int[] {px, ry, pw, ROW_H};
            long mine = activeWeight(entry);
            tip = List.of(Component.literal(name), Component.literal(mine > 0 && total > 0 ? Tr.s("zianutilities.raids.editor.chance", "Probabilidad: %s %%", String.format(Locale.ROOT, "%.1f", com.zianblk.zianutilities.core.config.WeightedList.percent(mine, total))) : Tr.s("zianutilities.raids.editor.chance_off", "No sale en el sorteo")).withStyle(net.minecraft.ChatFormatting.GRAY));
          }
        }
        if (tab == 3 && formIdx >= 0 && formIdx < raidList().size())
          str(g, ellipsize(Tr.s("zianutilities.raids.editor.rewards_of", "Raid: %s", show(raidObj().get("id"))), 200), px + pw - 210, mainY() + 5, ZianTheme.TEXT_MUTED, new int[] {px + pw - 214, mainY(), px + pw, mainY() + BTN_H});
      } else if (weeklyList()) {
        JsonArray list = raidList();
        List<Row> settings = rows();
        int first = settings.size(), count = itemCount();
        int nx = px + (pw - 3 * BAR_GAP) / 4 + BAR_GAP + 4, nw = px + pw - nx;
        str(g, ellipsize(Tr.s("zianutilities.raids.editor.active_note", "Editar la raid activa vale desde la siguiente rotación"), nw - 8), nx + 4, footY() + (BTN_H - 8) / 2, ZianTheme.GOLD_TEXT, new int[] {nx, footY(), px + pw, footY() + BTN_H});
        if (mx >= nx && my >= footY() && my < footY() + BTN_H) {
          tipBox = new int[] {nx, footY(), nw, BTN_H};
          tip = List.of(Component.literal(Tr.s("zianutilities.raids.editor.active_note", "Editar la raid activa vale desde la siguiente rotación")));
        }
        for (int i = scroll; i < count && i < scroll + visibleRows(); i++) {
          int ry = listTop() + (i - scroll) * ROW_STEP;
          if (i < first) {
            drawRow(g, px, pw, ry, settings.get(i), mx, my);
            continue;
          }
          if (list.isEmpty()) {
            str(g, ellipsize(Tr.s("zianutilities.raids.editor.empty_raids", "No hay raids semanales: crea la primera con «+ Raid semanal»"), pw - 12), px + 6, ry + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, ry, px + pw, ry + ROW_H});
            break;
          }
          int n = i - first;
          JsonObject r = list.get(n).getAsJsonObject();
          boolean bad = bad("raid." + n), active = show(r.get("id")).equals(state.activeId());
          g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
          g.renderOutline(px, ry, pw, ROW_H, bad ? RED : active ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
          int nameRight = px + pw - MARGIN - 18 - 2 * GAP - 64 - 64 - GAP;
          String name = (active ? "★ " : "") + raidSummary(r);
          str(g, ellipsize(name, nameRight - px - 12), px + 6, ry + (ROW_H - 8) / 2, bad ? RED : ZianTheme.TEXT, new int[] {px, ry, nameRight + 2, ry + ROW_H});
          if (mx >= px && mx < nameRight && my >= ry && my < ry + ROW_H) {
            tipBox = new int[] {px, ry, pw, ROW_H};
            tip = List.of(Component.literal(name), Component.literal(active ? Tr.s("zianutilities.raids.editor.active_until", "Es la raid activa; cambia el %s", state.activeUntil()) : Tr.s("zianutilities.raids.editor.not_active", "No es la activa")).withStyle(net.minecraft.ChatFormatting.GRAY));
          }
        }
      } else {
        List<Row> rows = tab == 3 ? formRows() : rows();
        for (int i = scroll; i < rows.size() && i < scroll + visibleRows(); i++) drawRow(g, px, pw, listTop() + (i - scroll) * ROW_STEP, rows.get(i), mx, my);
      }
    }
    super.renderCanvas(g, mx, my, partial);
    if (scrollable()) {
      int[] th = thumb();
      g.fill(barX(), listTop(), barX() + 3, listBottom(), ZianTheme.BUTTON);
      g.fill(barX(), th[0], barX() + 3, th[0] + th[1], dragging ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
    }
    if (picker == Picker.ITEM && matches.isEmpty() && !query.isBlank())
      str(g, Tr.s("zianutilities.raids.editor.no_match", "Ningún ítem coincide"), px + 6, listTop() + BTN_H + GAP + 6, ZianTheme.TEXT_MUTED, null);
    if (tip.isEmpty() && noticeCut && my >= noticeY() && my < noticeY() + NOTICE_H && mx >= left() && mx < left() + cw()) {
      tip = List.of(Component.literal(noticeFull));
      tipBox = new int[] {left(), noticeY(), cw(), NOTICE_H};
    }
    if (!tip.isEmpty()) {
      if (tipBox == null) queueTooltip(tip);
      else queueTooltip(tip, tipBox[0], tipBox[1], tipBox[2], tipBox[3]);
    }
    checkLayout();
  }

  private void drawRow(GuiGraphics g, int px, int pw, int ry, Row r, int mx, int my) {
    boolean bad = bad(r.path());
    int lw = r.labelW() > 0 ? r.labelW() : LABEL_W;
    g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
    g.renderOutline(px, ry, pw, ROW_H, bad ? RED : ZianTheme.GOLD_DARK);
    if (!r.label().isEmpty()) str(g, ellipsize(r.label(), lw - 12), px + 6, ry + (ROW_H - 8) / 2, bad ? RED : ZianTheme.TEXT, new int[] {px, ry, px + lw - 4, ry + ROW_H});
    if (r.heads() != null) for (int k = 0; k < 4; k++) {
      int cx = px + PH_X + k * PH_STEP;
      String head = ellipsize(r.heads()[k], PH_W - 8);
      str(g, head, cx + (PH_W - font.width(head)) / 2, ry + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {cx, ry, cx + PH_W, ry + ROW_H});
    }
    if (r.tips() != null && my >= ry && my < ry + ROW_H && mx >= px + PH_X && mx < px + PH_X + 3 * PH_STEP + PH_W) {
      int k = Math.min(3, (mx - px - PH_X) / PH_STEP);
      if (mx - px - PH_X - k * PH_STEP < PH_W) {
        tipBox = new int[] {px + PH_X + k * PH_STEP, ry, PH_W, ROW_H};
        tip = List.of(Component.literal(r.tips()[k]));
        return;
      }
    }
    if (mx >= px && mx < px + lw - 4 && my >= ry && my < ry + ROW_H) {
      tipBox = new int[] {px, ry, pw, ROW_H};
      tip = java.util.Arrays.stream(r.help().split("\n")).map(Component::literal).map(c -> (Component) c).toList();
    }
  }

  private static long activeWeight(JsonObject entry) {
    boolean on = !entry.has("enabled") || entry.get("enabled").getAsBoolean();
    return on && entry.has("weight") && entry.get("weight").isJsonPrimitive() && entry.get("weight").getAsJsonPrimitive().isNumber() ? Math.max(0, entry.get("weight").getAsLong()) : 0;
  }

  private void drawPokemonLabels(GuiGraphics g) {
    int px = left();
    int n = pkRandom ? 2 : 4;
    String[] labels = new String[n + 5];
    labels[0] = Tr.s("zianutilities.raids.editor.pk_label_species", "Especie");
    if (pkRandom) labels[1] = Tr.s("zianutilities.raids.editor.pk_label_legend", "Legendario");
    labels[n] = Tr.s("zianutilities.raids.editor.pk_label_shiny", "Shiny y alfa");
    labels[n + 1] = Tr.s("zianutilities.raids.editor.pk_label_level", "Nivel");
    labels[n + 2] = Tr.s("zianutilities.raids.editor.pk_label_iv", "Rango de IV");
    labels[n + 3] = Tr.s("zianutilities.raids.editor.pk_label_perfect", "IV perfectos");
    for (int i = 0; i < labels.length; i++) {
      if (labels[i] == null) continue;
      int ly = line(i);
      str(g, ellipsize(labels[i], 106), px + 6, ly + (BTN_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, ly, px + 114, ly + BTN_H});
    }
  }

  private void drawNotice(GuiGraphics g, int x, int w) {
    int y = noticeY();
    String text;
    int color;
    boolean wk = weeklyGroup();
    if (localNotice != null) {
      text = localNotice;
      color = RED;
    } else if (noticeLive && has(state.notice())) {
      text = Tr.decS(state.notice());
      color = state.ok() ? GREEN : RED;
    } else if (problemOpen(wk)) {
      text = Tr.decS(wk ? state.weeklyProblem() : state.raidsProblem());
      color = RED;
    } else if (!issues(wk).isEmpty()) {
      text = Tr.s("zianutilities.raids.editor.invalid", "Corrige para guardar (%s): %s", issues(wk).size(), firstIssue());
      color = RED;
    } else if (dirty(wk)) {
      text = Tr.s("zianutilities.raids.editor.dirty", "Hay cambios sin guardar");
      color = ZianTheme.GOLD_TEXT;
    } else {
      text = wk ? Tr.s("zianutilities.raids.editor.hint_weekly", "La raid en curso no cambia: los cambios valen desde la siguiente rotación") : Tr.s("zianutilities.raids.editor.hint", "Lo que cambies vale desde que guardes, sin reiniciar el servidor");
      color = ZianTheme.TEXT_MUTED;
    }
    g.fill(x, y, x + w, y + NOTICE_H, ZianTheme.BUTTON);
    g.renderOutline(x, y, w, NOTICE_H, ZianTheme.GOLD_DARK);
    noticeFull = text;
    /* Up to two lines; what does not fit is cut with an ellipsis and read whole in the tooltip. */
    var lines = font.getSplitter().splitLines(text, w - 12, net.minecraft.network.chat.Style.EMPTY);
    String first = lines.isEmpty() ? "" : lines.get(0).getString();
    String second = lines.size() < 2 ? "" : ellipsize(text.substring(Math.min(text.length(), first.length())).trim(), w - 12);
    noticeCut = lines.size() > 2;
    int top = second.isEmpty() ? (NOTICE_H - 8) / 2 : 4;
    int[] box = {x, y, x + w, y + NOTICE_H};
    str(g, first, x + 6, y + top, color, box);
    if (!second.isEmpty()) str(g, second, x + 6, y + top + 9, color, box);
  }

  // ---------------------------------------------------------------- widgets

  /** Same look as the pass editor button; {@code enabled} is asked on every frame (the state behind it changes while typing). Its label is checked by the layout debug too. */
  private final class Btn extends AbstractButton {
    private final Runnable action;
    private final boolean gold;
    private final BooleanSupplier enabled;
    private final List<Component> tip;

    Btn(int x, int y, int w, String label, boolean gold, BooleanSupplier enabled, Runnable action, List<Component> tip) {
      super(x, y, w, BTN_H, Component.literal(label));
      this.gold = gold;
      this.enabled = enabled;
      this.action = action;
      this.tip = tip;
      this.active = enabled.getAsBoolean();
    }

    @Override
    public void onPress() { action.run(); }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }

    @Override
    protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
      active = enabled.getAsBoolean();
      boolean hot = isHovered && active;
      g.fill(getX(), getY(), getX() + width, getY() + height, !active ? ZianTheme.PANEL : gold ? (hot ? ZianTheme.BUTTON_GOLD_HOVER : ZianTheme.BUTTON_GOLD) : (hot ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON));
      g.renderOutline(getX(), getY(), width, height, !active ? ZianTheme.BUTTON_DISABLED : gold || hot ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
      String label = ellipsize(getMessage().getString(), width - 12);
      int tx = getX() + (width - font.width(label)) / 2, ty = getY() + (height - 8) / 2;
      g.drawString(font, label, tx, ty, active ? ZianTheme.TEXT : ZianTheme.TEXT_DISABLED);
      if (DEBUG_LAYOUT) rects.add(new TextRect(label, tx, ty, font.width(label), 8, new int[] {getX(), getY(), getX() + width, getY() + height}));
      if (isHovered && tip != null) queueTooltip(tip, getX(), getY(), width, height);
    }
  }
}
