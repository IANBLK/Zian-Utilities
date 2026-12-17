package com.zianblk.zianutilities.neoforge.pase;

import com.mojang.authlib.GameProfile;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.tragaperras.SlotLedger;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.core.tragaperras.SlotSymbol;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotMachineBlockEntity;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotNetwork;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Local server smoke of the slot machines (ZIANUTILITIES_SLOT_SMOKE=1 or 2; never packaged in the jar, see -PkeepSlotSmoke).
 * 1: refusals charge nothing (no funds, too far, no valid price, wait, spin in progress); exact charge of 1 iron ingot per spin; delivered prizes match the paid
 *    prize winners of the journal; AveCoins spin when AveCoins is loaded (else SKIP); then two spins are left in DEBIT_PENDING like a crash would and the server halts.
 * 2: after the restart those spins are DEBIT_UNCERTAIN and block the player; resolving "not charged" and "charged" closes them (the charged one gives its prize once); the player spins again.
 * Writes slot-smoke-result-N.txt in the server folder (PASS/FAIL and the reasons) and halts the server.
 */
public final class SlotSmoke {
  private static final UUID ID = UUID.nameUUIDFromBytes("SlotSmoke-P1".getBytes(StandardCharsets.UTF_8));
  private static final String IRON = "minecraft:iron_ingot";
  private static final StringBuilder REPORT = new StringBuilder();
  private static final int SPINS = 10;
  private static int phase = -1, step, wait, age, done, wins;
  private static boolean finished;
  private static ServerPlayer player;
  private static BlockPos pos;

  private SlotSmoke() {}

  private static void check(boolean ok, String what) {
    REPORT.append(ok ? "PASS " : "FAIL ").append(what).append('\n');
    if (!ok) throw new IllegalStateException(what);
  }

  private static SlotProfile profile(String id, int amount, int cooldown) {
    return new SlotProfile(id, "Smoke", SlotPrice.item(IRON, amount), cooldown,
        List.of(SlotPrize.none(40), SlotPrize.item(60, SlotSymbol.SIETE, "minecraft:stick", 1)));
  }

  private static int count(Item item) {
    int n = 0;
    for (ItemStack s : player.getInventory().items) if (s.is(item)) n += s.getCount();
    return n;
  }

  private static long delivered() { return SlotPrizes.get(ID).journal.prizes.values().stream().filter(z -> z.state == Prize.State.DELIVERED).count(); }

  public static void tick() {
    var server = SlotPrizes.server();
    if (server == null || finished || !SlotPrizes.ready()) return;
    if (phase < 0) phase = Integer.parseInt(System.getenv("ZIANUTILITIES_SLOT_SMOKE").trim());
    if (++age < 60) return;
    try {
      if (wait > 0) { wait--; return; }
      if (phase == 1) one();
      else if (phase == 2) two();
      else check(false, "unknown phase " + phase);
    } catch (Throwable failure) {
      REPORT.append("ERROR ").append(failure).append('\n');
      SlotPrizes.LOG.error("Slot smoke failed", failure);
      finish(false);
    }
  }

  private static void setup() throws ReflectiveOperationException {
    var server = SlotPrizes.server();
    GameProfile profile = new GameProfile(ID, "SlotSmokeP1");
    player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
    player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(profile, false)) {
      @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
      @Override public void send(net.minecraft.network.protocol.Packet<?> packet, net.minecraft.network.PacketSendListener listener) {}
    };
    var byUuid = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
    byUuid.setAccessible(true);
    @SuppressWarnings("unchecked")
    var map = (java.util.Map<UUID, ServerPlayer>) byUuid.get(server.getPlayerList());
    map.put(ID, player);
    player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
    var level = server.overworld();
    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, 6, 0);
    pos = new BlockPos(6, y, 0);
    level.setBlockAndUpdate(pos, SlotRegistry.BLOCK.get().defaultBlockState());
    player.moveTo(3.5, y, 0.5, 0, 0);
    player.getInventory().clearContent();
  }

  private static void releasePlayer() throws ReflectiveOperationException {
    SlotPrizes.onLogout(ID);
    var byUuid = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
    byUuid.setAccessible(true);
    ((java.util.Map<?, ?>) byUuid.get(SlotPrizes.server().getPlayerList())).remove(ID);
  }

  private static void one() throws Exception {
    switch (step) {
      case 0 -> {
        setup();
        SlotPrizes.get(ID);
        SlotProfile p = profile("smoke", 1, 20);
        var be = (SlotMachineBlockEntity) SlotPrizes.server().overworld().getBlockEntity(pos);
        check(be != null, "the machine block has its block entity");
        be.setProfile("smoke");
        check(be.profile().equals("smoke"), "the machine stores only the profile id");
        check(SlotNetwork.machine(player, pos) != null, "a machine within 6 blocks is reachable");
        check(SlotPrizes.spin(player, p).status() == SlotPrizes.Status.NO_FUNDS, "without iron the spin is refused");
        check(SlotPrizes.review(ID).isEmpty() && SlotPrizes.get(ID).ledger.entries().isEmpty(), "a refused spin leaves nothing in the journal");
        check(SlotPrizes.spin(player, profile("free", 0, 20)).status() == SlotPrizes.Status.BAD_PROFILE, "a profile without a valid price never spins");
        player.getInventory().add(new ItemStack(Items.IRON_INGOT, SPINS + 4));
        check(SlotPrizes.spin(player, profile("free", 0, 20)).status() == SlotPrizes.Status.BAD_PROFILE && count(Items.IRON_INGOT) == SPINS + 4, "a free profile still charges and gives nothing, even with iron");
        player.moveTo(40.5, pos.getY(), 0.5, 0, 0);
        check(SlotNetwork.machine(player, pos) == null, "a machine more than 6 blocks away is refused");
        player.moveTo(3.5, pos.getY(), 0.5, 0, 0);
        step = 1;
      }
      case 1 -> {
        SlotProfile p = profile("smoke", 1, 20);
        int before = count(Items.IRON_INGOT);
        var r = SlotPrizes.spin(player, p);
        check(r.status() == SlotPrizes.Status.OK, "spin " + (done + 1) + " is accepted");
        check(count(Items.IRON_INGOT) == before - 1, "spin " + (done + 1) + " charges exactly one iron ingot");
        check(r.prize().wins() == (r.reels()[0] == r.reels()[1] && r.reels()[1] == r.reels()[2]), "the reels match the result of spin " + (done + 1));
        if (r.prize().wins()) wins++;
        done++;
        if (done == 1) {
          check(SlotPrizes.spin(player, p).status() == SlotPrizes.Status.BUSY && count(Items.IRON_INGOT) == before - 1, "a second spin during the first one is refused and charges nothing");
        }
        wait = 62;
        if (done >= SPINS) step = 2;
      }
      case 2 -> {
        check(SlotPrizes.review(ID).isEmpty(), "no spin is left open");
        long paid = SlotPrizes.get(ID).ledger.entries().stream().filter(e -> e.phase == SlotLedger.Phase.PAID).count();
        check(paid == SPINS, "the journal has " + SPINS + " PAID spins (" + paid + ")");
        check(count(Items.IRON_INGOT) == 4, "ten spins took exactly ten iron ingots");
        check(delivered() == wins, "delivered prizes in the journal (" + delivered() + ") equal the winning spins (" + wins + ")");
        check(count(Items.STICK) == wins, "sticks in the inventory (" + count(Items.STICK) + ") equal the winning spins (" + wins + ")");
        int before = count(Items.IRON_INGOT);
        check(SlotPrizes.spin(player, profile("slow", 1, 1000)).status() == SlotPrizes.Status.COOLDOWN && count(Items.IRON_INGOT) == before, "the wait of the profile blocks the next spin (the last was 62 ticks ago) and charges nothing");
        step = 3;
      }
      case 3 -> {
        avecoins();
        /* A crash between the journal and the charge: two spins written as DEBIT_PENDING and nothing taken. Both would give a stick if they turn out to be charged. */
        releasePlayer();
        var h = new SlotPrizes.Holder(ID);
        h.ledger.begin(UUID.nameUUIDFromBytes("smoke-a".getBytes(StandardCharsets.UTF_8)), "smoke", SlotPrice.item(IRON, 1), SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1), 1);
        h.ledger.begin(UUID.nameUUIDFromBytes("smoke-b".getBytes(StandardCharsets.UTF_8)), "smoke", SlotPrice.item(IRON, 1), SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1), 2);
        Path file = SlotPrizes.file(ID);
        Files.createDirectories(file.getParent());
        Files.writeString(file, SlotPrizes.write(h), StandardCharsets.UTF_8);
        REPORT.append("PASS two spins left in DEBIT_PENDING for the restart\n");
        finish(true);
      }
      default -> check(false, "bad step");
    }
  }

  private static void avecoins() {
    if (!net.neoforged.fml.ModList.get().isLoaded("avecoins") || !SlotPrizes.economyAvailable()) {
      REPORT.append("SKIP AveCoins is not in the server classpath: no AveCoins spin\n");
      return;
    }
    try {
      var port = PaseRewards.economyPort();
      String coin = "avecoins:goldcoin";
      var before = ((com.zianblk.zianutilities.core.economy.EconomyBalanceResult.Available) port.balance(ID, coin)).getAmount();
      var credit = port.credit(new com.zianblk.zianutilities.core.economy.EconomyOperation(UUID.randomUUID(), ID, coin, 5));
      check(credit instanceof com.zianblk.zianutilities.core.economy.EconomyMutationResult.Applied, "AveCoins: 5 coins credited to the fake player");
      SlotProfile p = new SlotProfile("coins", "Smoke", SlotPrice.avecoins(coin, 2), 20, List.of(SlotPrize.none(1), SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1)));
      var r = SlotPrizes.spin(player, p);
      check(r.status() == SlotPrizes.Status.OK, "AveCoins: a spin paid in coins is accepted");
      var after = ((com.zianblk.zianutilities.core.economy.EconomyBalanceResult.Available) port.balance(ID, coin)).getAmount();
      check(after == before + 5 - 2, "AveCoins: the spin charged exactly 2 coins");
    } catch (ClassCastException unavailable) {
      REPORT.append("SKIP AveCoins wallet not readable for the fake player\n");
    }
  }

  private static void two() throws Exception {
    switch (step) {
      case 0 -> {
        setup();
        var open = SlotPrizes.review(ID);
        check(open.size() == 2 && open.stream().allMatch(e -> e.phase == SlotLedger.Phase.DEBIT_UNCERTAIN), "after the restart both half-done spins are DEBIT_UNCERTAIN");
        player.getInventory().add(new ItemStack(Items.IRON_INGOT, 3));
        check(SlotPrizes.spin(player, profile("smoke", 1, 20)).status() == SlotPrizes.Status.BLOCKED && count(Items.IRON_INGOT) == 3, "the player is blocked and nothing is charged");
        UUID a = UUID.nameUUIDFromBytes("smoke-a".getBytes(StandardCharsets.UTF_8)), b = UUID.nameUUIDFromBytes("smoke-b".getBytes(StandardCharsets.UTF_8));
        SlotPrizes.resolve(ID, a, false, "smoke: not charged", ID);
        check(SlotPrizes.review(ID).size() == 1 && count(Items.STICK) == 0, "resolving not charged closes it and gives nothing");
        check(SlotPrizes.spin(player, profile("smoke", 1, 20)).status() == SlotPrizes.Status.BLOCKED, "one open spin still blocks");
        SlotPrizes.resolve(ID, b, true, "smoke: charged", ID);
        check(SlotPrizes.review(ID).isEmpty(), "resolving charged closes the second one");
        wait = 5;
        step = 1;
      }
      case 1 -> {
        check(count(Items.STICK) == 1, "the charged spin gave its prize exactly once (" + count(Items.STICK) + ")");
        var r = SlotPrizes.spin(player, profile("smoke", 1, 20));
        check(r.status() == SlotPrizes.Status.OK && count(Items.IRON_INGOT) == 2, "after resolving, the player spins again and is charged one ingot");
        try {
          SlotPrizes.resolve(ID, UUID.randomUUID(), true, "smoke", ID);
          check(false, "resolving an unknown spin is refused");
        } catch (RuntimeException expected) {
          REPORT.append("PASS resolving an unknown spin is refused\n");
        }
        finish(true);
      }
      default -> check(false, "bad step");
    }
  }

  private static void finish(boolean ok) {
    finished = true;
    try {
      Files.writeString(Path.of("slot-smoke-result-" + phase + ".txt"), (ok ? "PASS\n" : "FAIL\n") + REPORT, StandardCharsets.UTF_8);
    } catch (Exception failure) {
      SlotPrizes.LOG.error("The slot smoke receipt could not be written", failure);
    }
    SlotPrizes.LOG.info("SLOT SMOKE {} phase {}\n{}", ok ? "PASS" : "FAIL", phase, REPORT);
    SlotPrizes.server().halt(false);
  }
}
