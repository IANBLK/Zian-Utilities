package com.zianblk.zianutilities.neoforge.breeding;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.zianblk.zianutilities.core.breeding.BreedingJob;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Local server smoke of the breeding editor (ZIANUTILITIES_BREEDING_EDITOR_SMOKE=true, never packaged in the release jar). A fake player drives the server side of the
 * editor (BreedingEditor.handle, the code every packet reaches): permission, checks that a modified client could skip, a file changed on disk, an unknown coin, and
 * what a change does to running crianzas. Writes breeding-editor-smoke-result.txt next to the server and halts it.
 */
final class BreedingEditorSmoke {
  private static final StringBuilder REPORT = new StringBuilder();
  private static final List<String> MESSAGES = new ArrayList<>();
  private static final List<BreedingEditorNetwork.State> REPLIES = new ArrayList<>();
  private static int age;
  private static boolean done;
  private static ServerPlayer player;
  private static GameProfile profile;

  private BreedingEditorSmoke() {}

  private static void check(boolean ok, String what) {
    REPORT.append(ok ? "PASS " : "FAIL ").append(what).append('\n');
    if (!ok) throw new IllegalStateException(what);
  }

  private static Pokemon pokemon(String properties) { return PokemonProperties.Companion.parse(properties, " ").create(null); }

  private static String disk() throws Exception { return StorageFiles.readString(BreedingEditor.configPath()); }

  private static JsonObject doc() throws Exception { return BreedingEditorChecks.docOf(BreedingEditor.parse(disk())); }

  /** One action of the editor as the packet handler would run it; the reply (if any) comes back through the spy. */
  private static BreedingEditorNetwork.State act(String token, byte op, JsonObject doc) {
    REPLIES.clear();
    BreedingEditor.handle(player, new BreedingEditorNetwork.Action(token, op, doc == null ? "" : doc.toString()));
    return REPLIES.isEmpty() ? null : REPLIES.get(REPLIES.size() - 1);
  }

  private static boolean said(String part) { return MESSAGES.stream().anyMatch(m -> m.contains(part)); }

  static void tick() {
    var server = BreedingRuntime.server;
    if (server == null || done || ++age < 100 || BreedingRuntime.store == null) return;
    done = true;
    boolean ok = false;
    try {
      run(server);
      ok = true;
    } catch (Throwable failure) {
      REPORT.append("FAIL ").append(failure).append('\n');
    } finally {
      BreedingEditor.spy = null;
    }
    try {
      Files.writeString(Path.of("breeding-editor-smoke-result.txt"), (ok ? "PASS\n" : "FAIL\n") + REPORT);
    } catch (Exception ignored) { }
    server.halt(false);
  }

  private static void run(net.minecraft.server.MinecraftServer server) throws Exception {
    check(BreedingEditor.spy == null, "no spy in production");
    BreedingEditor.spy = REPLIES::add;
    profile = new GameProfile(UUID.randomUUID(), "EditorSmoker");
    player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault()) {
      @Override
      public void sendSystemMessage(Component message) { MESSAGES.add(message.toString()); }
    };
    /* A known starting file: one coin AveCoins manages and one it does not (an old row that must survive). */
    Path file = BreedingEditor.configPath();
    Files.writeString(file, "{\n  \"enabled\": true,\n  \"balanceRevision\": 1,\n  \"currencyReductionsMinutes\": {\"avecoins:goldcoin\": 10, \"foo:legacy\": 3}\n}\n");
    BreedingRuntime.reload();
    check(BreedingRuntime.enabled() && BreedingRuntime.config.baseMinutes == 720, "the fixture file is loaded (12 h base)");

    /* 1. A player who is not OP: open and save are refused and the file does not change. */
    String before = disk();
    check(!server.getPlayerList().isOp(profile) && !BreedingEditor.allowed(player), "a non-OP player is not allowed");
    BreedingEditor.open(player);
    check(said("breeding.editor.no_permission") && REPLIES.isEmpty(), "open: refused with the no_permission message and no editor state sent");
    server.getPlayerList().op(profile);
    check(BreedingEditor.allowed(player), "the same player is allowed once OP");
    String token = BreedingEditor.beginForSmoke(player);
    server.getPlayerList().deop(profile);
    MESSAGES.clear();
    JsonObject edit = doc();
    edit.addProperty("baseMinutes", 900);
    check(act(token, BreedingEditorNetwork.SAVE, edit) == null && said("breeding.editor.session_expired"), "save as non-OP (even with a token from when it was OP): refused, session closed");
    check(disk().equals(before) && BreedingRuntime.config.baseMinutes == 720, "case 1: the file and the live config are untouched");
    server.getPlayerList().op(profile);

    /* 2. An invalid save that skips the client (minimum longer than base) reaches the server and is refused. */
    token = BreedingEditor.beginForSmoke(player);
    edit = doc();
    edit.addProperty("baseMinutes", 240);
    edit.addProperty("minimumMinutes", 300);
    var reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && !reply.ok() && reply.notice().contains("time_order") && reply.noticePath().equals("minimumMinutes"), "case 2: minimum > base refused with its message: " + (reply == null ? "no reply" : reply.notice().replace((char) 31, '|')));
    check(disk().equals(before) && BreedingRuntime.config.baseMinutes == 720, "case 2: the file and the live config are intact");
    edit = doc();
    edit.addProperty("defaultSlots", 5);
    edit.addProperty("vipSlots", 3);
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && !reply.ok() && reply.notice().contains("slots_order") && disk().equals(before), "case 2: unordered slots refused too");

    /* 3. The file changes on disk after the editor opened: the save does not overwrite it and says so. */
    token = BreedingEditor.beginForSmoke(player);
    String external = before.replace("\"enabled\": true", "\"enabled\": true, \"alphaChance\": 0.5");
    Files.writeString(file, external);
    edit = doc();
    edit.addProperty("baseMinutes", 900);
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && !reply.ok() && reply.notice().contains("file_changed"), "case 3: a file changed after opening is reported as file_changed");
    check(disk().equals(external), "case 3: the other writer's file is not overwritten");
    Files.writeString(file, before);
    BreedingRuntime.reload();

    /* 4. A new coin AveCoins does not know is refused; the old unknown row in the file is kept. */
    token = BreedingEditor.beginForSmoke(player);
    var known = AvecoinsKnown.coins();
    check(!known.isEmpty() && known.contains("avecoins:goldcoin"), "AveCoins is asked for its coins (" + known.size() + ")");
    edit = doc();
    edit.getAsJsonArray("currencies").add(JsonParser.parseString("{\"id\":\"avecoins:notacoin\",\"minutes\":5}"));
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && !reply.ok() && reply.notice().contains("unknown_currency") && disk().equals(before), "case 4: a new unknown coin is refused");
    edit = doc();
    edit.addProperty("alphaChance", 0.1);
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && reply.ok(), "case 4: a change with the old unknown row still in the list is saved: " + (reply == null ? "no reply" : reply.notice().replace((char) 31, '|')));
    check(disk().contains("foo:legacy") && BreedingRuntime.config.currencyReductionsMinutes.containsKey("foo:legacy") && BreedingRuntime.config.alphaChance == 0.1, "case 4: the old row survived in the file and in the live config");

    /* 5. A crianza in course keeps its times when the base time is changed by the editor; a new one uses the new time. */
    var mother = pokemon("bulbasaur gender=female");
    var father = pokemon("bulbasaur gender=male");
    var mother2 = pokemon("bulbasaur gender=female");
    var father2 = pokemon("bulbasaur gender=male");
    var party = Cobblemon.INSTANCE.getStorage().getParty(player);
    check(party.add(mother) && party.add(father) && party.add(mother2) && party.add(father2), "four parents in the party");
    BreedingJob first = BreedingRuntime.start(player, mother.getUuid(), father.getUuid(), UUID.randomUUID());
    long firstReady = first.readyAt();
    check(first.baseMillis() == 720 * 60_000L && firstReady - first.startedAt() == 720 * 60_000L, "the first crianza started with the 12 h base");
    token = BreedingEditor.beginForSmoke(player);
    edit = doc();
    edit.addProperty("baseMinutes", 1440);
    edit.addProperty("defaultSlots", 2);
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && reply.ok() && BreedingRuntime.config.baseMinutes == 1440 && BreedingRuntime.config.defaultSlots == 2, "case 5: the editor applied 24 h base and 2 slots without a restart");
    BreedingJob again = BreedingRuntime.store.jobs.get(first.id());
    check(again != null && again.readyAt() == firstReady && again.baseMillis() == 720 * 60_000L && again.minimumMillis() == first.minimumMillis(), "case 5: the crianza in course keeps its end time and its times");
    BreedingJob second = BreedingRuntime.start(player, mother2.getUuid(), father2.getUuid(), UUID.randomUUID());
    check(second.baseMillis() == 1440 * 60_000L && second.readyAt() - second.startedAt() == 1440 * 60_000L, "case 5: a new crianza uses the 24 h base");

    /* 6. Turning breeding off loses nothing: the jobs stay, with the same times and state, and work again when it is turned on. */
    edit = doc();
    edit.addProperty("enabled", false);
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && reply.ok() && !BreedingRuntime.enabled(), "case 6: breeding turned off by the editor");
    BreedingJob off1 = BreedingRuntime.store.jobs.get(first.id()), off2 = BreedingRuntime.store.jobs.get(second.id());
    check(off1 != null && off2 != null && off1.status() == BreedingJob.Status.ACTIVE && off2.status() == BreedingJob.Status.ACTIVE && off1.readyAt() == firstReady && off2.readyAt() == second.readyAt(),
        "case 6: both crianzas are still there, ACTIVE, with the same end time");
    edit = doc();
    edit.addProperty("enabled", true);
    reply = act(token, BreedingEditorNetwork.SAVE, edit);
    check(reply != null && reply.ok() && BreedingRuntime.enabled() && BreedingRuntime.store.jobs.get(first.id()).readyAt() == firstReady && BreedingRuntime.mine(player).size() == 2, "case 6: turned on again, the owner sees both crianzas");

    /* Undo through the editor brings the previous file back and applies it. */
    reply = act(token, BreedingEditorNetwork.UNDO, null);
    check(reply != null && reply.ok() && BreedingRuntime.config.enabled == false, "undo: the last save is reverted and applied (enabled=false again)");
  }

  /** The coins AveCoins manages, as the editor asks for them. */
  private static final class AvecoinsKnown {
    static List<String> coins() { return com.zianblk.zianutilities.neoforge.economy.AvecoinsContractProbe.inspect().currencies(); }
  }
}
