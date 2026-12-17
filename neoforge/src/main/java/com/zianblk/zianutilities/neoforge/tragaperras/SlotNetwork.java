package com.zianblk.zianutilities.neoforge.tragaperras;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.tragaperras.SlotConfig;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.PayloadSafe;
import com.zianblk.zianutilities.neoforge.ReadThrottle;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import com.zianblk.zianutilities.neoforge.pase.SlotPrizes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client and server talk about a machine only by its position. Every handler checks, in this order and before touching any block entity: a rate limit per
 * player, the permission, that the chunk is loaded in the player's own dimension and that the player is within 6 blocks. The result of a spin is decided on
 * the server; the packet back is only the picture of it.
 */
public final class SlotNetwork {
  private static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Tragaperras");
  static final double MAX_DISTANCE_SQ = 36.0;
  static final int MAX_JSON = 200_000, MAX_TEXT = 8192;
  /** One request per player every 250 ms (a spin is also limited by the wait of its profile). */
  private static final ReadThrottle PLAY = new ReadThrottle(250);
  private static final ReadThrottle ADMIN = new ReadThrottle(300);

  public static final byte SPIN = 0, SAVE_PROFILE = 1, DELETE = 2, DUPLICATE = 3, UNDO = 4, ASSIGN = 5, NEW = 6, RESTORE = 7;

  private SlotNetwork() {}

  public static void register(RegisterPayloadHandlersEvent event) {
    var registrar = event.registrar("tragaperras-1");
    registrar.playToClient(Game.TYPE, Game.CODEC, (p, c) -> com.zianblk.zianutilities.neoforge.tragaperras.client.SlotGameScreen.open(p));
    registrar.playToClient(Result.TYPE, Result.CODEC, (p, c) -> com.zianblk.zianutilities.neoforge.tragaperras.client.SlotGameScreen.result(p));
    registrar.playToClient(Editor.TYPE, Editor.CODEC, (p, c) -> com.zianblk.zianutilities.neoforge.tragaperras.client.SlotEditorScreen.open(p));
    registrar.playToServer(Action.TYPE, Action.CODEC, SlotNetwork::onAction);
  }

  public static boolean hasClient(ServerPlayer p) {
    return NetworkRegistry.hasChannel(p.connection, Game.TYPE.id()) && NetworkRegistry.hasChannel(p.connection, Action.TYPE.id());
  }

  // ---------------------------------------------------------------- payloads

  /** What a prize looks like on the wire. kind: 0 none, 1 item, 2 AveCoins, 3 Pokémon. */
  public record PrizeView(byte kind, String id, long amount, int level, boolean shiny, byte symbol) {
    static final PrizeView NONE = new PrizeView((byte) 0, "", 0, 0, false, (byte) -1);

    static PrizeView of(SlotPrize p) {
      if (p == null || p.kind() == SlotPrize.Kind.NONE) return NONE;
      byte symbol = (byte) (p.symbol() == null ? -1 : p.symbol().ordinal());
      return switch (p.kind()) {
        case ITEM -> new PrizeView((byte) 1, p.item(), p.count(), 0, false, symbol);
        case AVECOINS -> new PrizeView((byte) 2, p.currency(), p.amount(), 0, false, symbol);
        default -> new PrizeView((byte) 3, p.species(), 0, p.level(), p.shiny(), symbol);
      };
    }

    void write(RegistryFriendlyByteBuf b) {
      b.writeByte(kind);
      PayloadSafe.utf(b, id, 128);
      b.writeVarLong(amount);
      b.writeVarInt(level);
      b.writeBoolean(shiny);
      b.writeByte(symbol);
    }

    static PrizeView read(RegistryFriendlyByteBuf b) { return new PrizeView(b.readByte(), b.readUtf(128), b.readVarLong(), b.readVarInt(), b.readBoolean(), b.readByte()); }
  }

  /** The machine screen. {@code closed} (not empty) is the reason a spin is not possible, already in the Tr.enc form. */
  public record Game(BlockPos pos, String closed, String name, byte priceKind, String priceId, int priceAmount, int cooldownTicks, PrizeView last) implements CustomPacketPayload {
    public static final Type<Game> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "slot_game"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Game> CODEC = StreamCodec.of((b, v) -> {
      b.writeBlockPos(v.pos);
      PayloadSafe.utf(b, v.closed, 512);
      PayloadSafe.utf(b, v.name, 32);
      b.writeByte(v.priceKind);
      PayloadSafe.utf(b, v.priceId, 128);
      b.writeVarInt(v.priceAmount);
      b.writeVarInt(v.cooldownTicks);
      v.last.write(b);
    }, b -> new Game(b.readBlockPos(), b.readUtf(512), b.readUtf(32), b.readByte(), b.readUtf(128), b.readVarInt(), b.readVarInt(), PrizeView.read(b)));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** The picture of a spin: {@code message} is a refusal (Tr.enc) and then the reels do not move; with ok the three symbols and the prize. */
  public record Result(BlockPos pos, boolean ok, String message, int r0, int r1, int r2, PrizeView prize) implements CustomPacketPayload {
    public static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "slot_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Result> CODEC = StreamCodec.of((b, v) -> {
      b.writeBlockPos(v.pos);
      b.writeBoolean(v.ok);
      PayloadSafe.utf(b, v.message, 512);
      b.writeByte(v.r0);
      b.writeByte(v.r1);
      b.writeByte(v.r2);
      v.prize.write(b);
    }, b -> new Result(b.readBlockPos(), b.readBoolean(), b.readUtf(512), b.readByte(), b.readByte(), b.readByte(), PrizeView.read(b)));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** The editor: the whole config as JSON (read only for the client; it sends one profile back at a time). */
  public record Editor(boolean hasMachine, BlockPos pos, String assigned, String json, String notice, boolean ok, String closedProblem) implements CustomPacketPayload {
    public static final Type<Editor> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "slot_editor"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Editor> CODEC = StreamCodec.of((b, v) -> {
      b.writeBoolean(v.hasMachine);
      b.writeBlockPos(v.pos);
      PayloadSafe.utf(b, v.assigned, 32);
      PayloadSafe.utf(b, v.json, MAX_JSON);
      PayloadSafe.utf(b, v.notice, 512);
      b.writeBoolean(v.ok);
      PayloadSafe.utf(b, v.closedProblem, 512);
    }, b -> new Editor(b.readBoolean(), b.readBlockPos(), b.readUtf(32), b.readUtf(MAX_JSON), b.readUtf(512), b.readBoolean(), b.readUtf(512)));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  public record Action(byte kind, BlockPos pos, String text) implements CustomPacketPayload {
    public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "slot_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of((b, v) -> {
      b.writeByte(v.kind);
      b.writeBlockPos(v.pos);
      PayloadSafe.utf(b, v.text, MAX_TEXT);
    }, b -> new Action(b.readByte(), b.readBlockPos(), b.readUtf(MAX_TEXT)));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  public static void request(int kind, BlockPos pos, String text) { PacketDistributor.sendToServer(new Action((byte) kind, pos, text)); }

  // ---------------------------------------------------------------- server side

  /** The machine at {@code pos} if the player may touch it: chunk loaded in the player's dimension and within 6 blocks. Null otherwise; no block entity is read before that. */
  public static SlotMachineBlockEntity machine(ServerPlayer p, BlockPos pos) {
    ServerLevel level = p.serverLevel();
    if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) return null;
    if (p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > MAX_DISTANCE_SQ) return null;
    return level.getBlockEntity(pos) instanceof SlotMachineBlockEntity be ? be : null;
  }

  private static String refusal(SlotPrizes.Status s, long waitTicks) {
    return switch (s) {
      case COOLDOWN -> Tr.enc("zianutilities.tragaperras.msg.cooldown", "Espera %s s antes de volver a girar.", (waitTicks + 19) / 20);
      case BUSY -> Tr.enc("zianutilities.tragaperras.msg.busy", "La tirada anterior todavía está girando.");
      case NO_FUNDS -> Tr.enc("zianutilities.tragaperras.msg.no_funds", "No tienes con qué pagar esta tirada.");
      case NO_ECONOMY -> Tr.enc("zianutilities.tragaperras.msg.no_economy", "AveCoins no está disponible: esta máquina no gira ahora.");
      case PC_FULL -> Tr.enc("zianutilities.tragaperras.msg.pc_full", "Tu PC está lleno: libera espacio antes de girar (esta máquina puede dar Pokémon).");
      case SAVE_FAILED -> Tr.enc("zianutilities.tragaperras.msg.save_failed", "No se pudo anotar la tirada; no se ha cobrado nada. Inténtalo de nuevo.");
      case UNCERTAIN -> Tr.enc("zianutilities.tragaperras.msg.uncertain", "No se pudo confirmar el cobro. Un administrador revisará la tirada; no vuelvas a girar hasta entonces.");
      case BLOCKED -> Tr.enc("zianutilities.tragaperras.msg.blocked", "Tienes una tirada en revisión; un administrador debe resolverla antes de que puedas girar de nuevo.");
      case LOCKED -> Tr.enc("zianutilities.tragaperras.msg.locked", "Tu diario de la tragaperras no se puede leer; avisa a un administrador.");
      case BAD_PROFILE -> Tr.enc("zianutilities.tragaperras.msg.bad_profile", "Esta máquina está cerrada o mal configurada y no gira.");
      default -> Tr.enc("zianutilities.tragaperras.msg.unavailable", "La tragaperras no está disponible ahora mismo.");
    };
  }

  /** Why a machine cannot be played right now (Tr.enc), or "" when it can. */
  private static String closed(SlotMachineBlockEntity be) {
    if (SlotModule.config() == null) return Tr.enc("zianutilities.tragaperras.msg.unavailable", "La tragaperras no está disponible ahora mismo.");
    SlotProfile p = SlotModule.profile(be.profile());
    if (p == null) return Tr.enc("zianutilities.tragaperras.msg.no_profile", "Esta máquina no tiene perfil asignado.");
    if (!SlotModule.blockedReason(p.id()).isEmpty()) return Tr.enc("zianutilities.tragaperras.msg.bad_profile", "Esta máquina está cerrada o mal configurada y no gira.");
    if (p.price().kind() == SlotPrice.Kind.AVECOINS && !SlotPrizes.economyAvailable()) return Tr.enc("zianutilities.tragaperras.msg.no_economy", "AveCoins no está disponible: esta máquina no gira ahora.");
    return "";
  }

  static void openGame(ServerPlayer p, BlockPos pos) {
    if (!PLAY.tryAcquire(p.getUUID())) return;
    if (!hasClient(p)) {
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.tragaperras.msg.no_client", "Instala la misma versión de Zian Utilities en tu cliente para usar la tragaperras.")));
      return;
    }
    SlotMachineBlockEntity be = machine(p, pos);
    if (be == null) return;
    if (!UtilitiesPermissions.allows(p, "tragaperras.use", false)) {
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.tragaperras.msg.no_use", "No tienes permiso para usar la tragaperras.")));
      return;
    }
    SlotProfile profile = SlotModule.profile(be.profile());
    String closed = closed(be);
    PacketDistributor.sendToPlayer(p, profile == null ? new Game(pos, closed, "", (byte) 0, "", 0, 0, PrizeView.NONE)
        : new Game(pos, closed, profile.name(), (byte) profile.price().kind().ordinal(), profile.price().kind() == SlotPrice.Kind.AVECOINS ? profile.price().currency() : profile.price().item(),
            profile.price().amount(), profile.cooldownTicks(), PrizeView.of(SlotPrizes.lastPrize(p.getUUID()))));
  }

  public static void openEditor(ServerPlayer p, BlockPos pos) { sendEditor(p, pos, "", true); }

  static void sendEditor(ServerPlayer p, BlockPos pos, String notice, boolean ok) {
    if (!UtilitiesPermissions.opOnly(p, "admin.tragaperras")) return;
    if (!hasClient(p)) {
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.tragaperras.msg.no_client", "Instala la misma versión de Zian Utilities en tu cliente para usar la tragaperras.")));
      return;
    }
    SlotMachineBlockEntity be = pos == null ? null : machine(p, pos);
    PacketDistributor.sendToPlayer(p, new Editor(be != null, be == null ? BlockPos.ZERO : pos, be == null ? "" : be.profile(), SlotJson.write(SlotModule.editable()), notice, ok,
        SlotModule.config() == null ? SlotModule.problem() : ""));
  }

  private static void onAction(Action a, IPayloadContext ctx) {
    if (!(ctx.player() instanceof ServerPlayer p)) return;
    if (a.kind() == SPIN) {
      if (PLAY.tryAcquire(p.getUUID())) spin(p, a.pos());
      return;
    }
    /* Permission before anything is read or parsed. */
    if (!UtilitiesPermissions.opOnly(p, "admin.tragaperras") || !ADMIN.tryAcquire(p.getUUID())) return;
    String notice;
    boolean ok = true;
    try {
      notice = admin(p, a);
    } catch (RuntimeException | java.io.IOException failure) {
      ok = false;
      notice = failure instanceof LocalizedException.Info ? Tr.errEnc(failure) : Tr.enc("zianutilities.tragaperras.err.bad_request", "La petición no es válida: %s", String.valueOf(failure.getMessage()));
      LOG.warn("[ZIAN-AUDIT] action=slot_admin_refused admin={} kind={} reason={}", p.getUUID(), a.kind(), String.valueOf(failure.getMessage()));
    }
    BlockPos at = a.kind() == ASSIGN ? a.pos() : null;
    sendEditor(p, at, notice, ok);
  }

  private static String admin(ServerPlayer p, Action a) throws java.io.IOException {
    /* A closed module (file unreadable) never starts an edit from the defaults behind the admin's back: only undo or an explicit, confirmed restore. */
    if (SlotModule.config() == null && a.kind() != UNDO) {
      if (a.kind() != RESTORE) throw new LocalizedException.State("zianutilities.tragaperras.err.closed", "La tragaperras está cerrada porque su archivo no se puede leer (%s): restaura los valores por defecto o deshaz el último cambio", SlotModule.problem());
      if (!"confirm".equals(a.text())) throw new LocalizedException.State("zianutilities.tragaperras.err.restore_confirm", "Falta la confirmación para restaurar los valores por defecto");
      SlotModule.save(p, SlotConfig.defaults(), "restaurar valores por defecto");
      return Tr.enc("zianutilities.tragaperras.editor.restored", "Valores por defecto restaurados (se guardó una copia del archivo anterior)");
    }
    SlotConfig now = SlotModule.editable();
    switch (a.kind()) {
      case SAVE_PROFILE -> {
        SlotProfile edited = SlotJson.profile(JsonParser.parseString(a.text()).getAsJsonObject());
        List<SlotProfile> list = new ArrayList<>(now.profiles());
        int at = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(edited.id())) at = i;
        if (at < 0) list.add(edited);
        else list.set(at, edited);
        SlotModule.save(p, new SlotConfig(SlotConfig.FORMAT_VERSION, list), "editar perfil " + edited.id());
      }
      case NEW, DUPLICATE -> {
        SlotProfile base = a.kind() == DUPLICATE ? now.profile(a.text()) : SlotConfig.defaults().profiles().get(0);
        if (base == null) throw new LocalizedException.State("zianutilities.tragaperras.err.no_profile", "Ese perfil ya no existe");
        List<SlotProfile> list = new ArrayList<>(now.profiles());
        String id = freeId(list, a.kind() == DUPLICATE ? base.id() + "-copia" : "perfil");
        list.add(new SlotProfile(id, a.kind() == DUPLICATE ? "Copia de " + base.name() : "Perfil " + id, base.price(), base.cooldownTicks(), base.prizes(), base.alwaysWins()));
        SlotModule.save(p, new SlotConfig(SlotConfig.FORMAT_VERSION, list), (a.kind() == DUPLICATE ? "duplicar perfil " + base.id() + " como " : "crear perfil ") + id);
      }
      case DELETE -> {
        SlotProfile gone = now.profile(a.text());
        if (gone == null) throw new LocalizedException.State("zianutilities.tragaperras.err.no_profile", "Ese perfil ya no existe");
        if (now.profiles().size() <= 1) throw new LocalizedException.State("zianutilities.tragaperras.err.last_profile", "Debe quedar al menos un perfil");
        List<SlotProfile> list = new ArrayList<>(now.profiles());
        list.remove(gone);
        SlotModule.save(p, new SlotConfig(SlotConfig.FORMAT_VERSION, list), "borrar perfil " + gone.id());
      }
      case UNDO -> SlotModule.undo(p);
      case ASSIGN -> {
        SlotMachineBlockEntity be = machine(p, a.pos());
        if (be == null) throw new LocalizedException.State("zianutilities.tragaperras.msg.no_machine", "No estás cerca de una tragaperras.");
        if (SlotModule.profile(a.text()) == null) throw new LocalizedException.State("zianutilities.tragaperras.err.no_profile", "Ese perfil ya no existe");
        be.setProfile(a.text());
        LOG.info("[ZIAN-AUDIT] action=slot_assign admin={} pos={} profile={}", p.getUUID(), a.pos(), a.text());
        return Tr.enc("zianutilities.tragaperras.editor.assigned", "Perfil «%s» asignado a la máquina", a.text());
      }
      default -> throw new IllegalArgumentException("acción desconocida " + a.kind());
    }
    return Tr.enc("zianutilities.tragaperras.editor.saved", "Guardado. Lo que los jugadores ya han ganado no cambia");
  }

  private static String freeId(List<SlotProfile> list, String base) {
    String root = base.length() > 28 ? base.substring(0, 28) : base;
    for (int n = 1; n < 1000; n++) {
      String id = n == 1 && !root.equals("perfil") ? root : root + "-" + n;
      if (list.stream().noneMatch(x -> x.id().equals(id))) return id;
    }
    throw new LocalizedException.State("zianutilities.tragaperras.err.no_id", "No se pudo elegir un id libre");
  }

  private static void spin(ServerPlayer p, BlockPos pos) {
    SlotMachineBlockEntity be = machine(p, pos);
    if (be == null) {
      PacketDistributor.sendToPlayer(p, new Result(pos, false, Tr.enc("zianutilities.tragaperras.msg.no_machine", "No estás cerca de una tragaperras."), 0, 0, 0, PrizeView.NONE));
      return;
    }
    String why = null;
    if (!UtilitiesPermissions.allows(p, "tragaperras.use", false)) why = Tr.enc("zianutilities.tragaperras.msg.no_use", "No tienes permiso para usar la tragaperras.");
    else why = closed(be).isEmpty() ? null : closed(be);
    if (why != null) {
      PacketDistributor.sendToPlayer(p, new Result(pos, false, why, 0, 0, 0, PrizeView.NONE));
      return;
    }
    SlotPrizes.Spin r;
    try {
      r = SlotPrizes.spin(p, SlotModule.profile(be.profile()));
    } catch (RuntimeException | LinkageError failure) {
      /* Never charge or give anything here: whatever the spin had written is in the journal and settles by itself or goes to review. */
      LOG.error("[ZIAN-AUDIT] action=slot_spin player={} result=ERROR", p.getUUID(), failure);
      r = SlotPrizes.Spin.fail(SlotPrizes.Status.UNAVAILABLE);
    }
    if (r.status() != SlotPrizes.Status.OK) {
      PacketDistributor.sendToPlayer(p, new Result(pos, false, refusal(r.status(), r.waitTicks()), 0, 0, 0, PrizeView.NONE));
      return;
    }
    be.startSpin(p.serverLevel().getGameTime() + SlotPrizes.ANIMATION_TICKS);
    PacketDistributor.sendToPlayer(p, new Result(pos, true, "", r.reels()[0], r.reels()[1], r.reels()[2], PrizeView.of(r.prize())));
  }
}
