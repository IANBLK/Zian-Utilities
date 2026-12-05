package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseEngine;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

class PaseMessagesTest {
    /** Translatable arguments must be Component, String, Number or Boolean (anything else makes the client throw), checked recursively. */
    static boolean validArguments(Component c) {
        if (c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t)
            for (Object arg : t.getArgs()) {
                if (arg instanceof Component inner) { if (!validArguments(inner)) return false; }
                else if (!(arg instanceof String || arg instanceof Number || arg instanceof Boolean)) return false;
            }
        for (Component sibling : c.getSiblings()) if (!validArguments(sibling)) return false;
        return true;
    }

    private static void renders(Component c) {
        String text = c.getString();
        assertFalse(text.isEmpty());
        assertTrue(validArguments(c), "argumentos no válidos en " + text);
    }

    private static PaseEngine.View view(boolean done, boolean previous, boolean boost, int level) {
        List<PaseEngine.MissionLine> lines = new ArrayList<>();
        for (MissionType t : MissionType.values()) lines.add(new PaseEngine.MissionLine(com.zianblk.zianutilities.core.pase.MissionDef.of("m-" + t.ordinal(), t, 5, 300, 10), 2, 5, 300, done));
        return new PaseEngine.View("temporada-2", level, 120, 800, 200, 3, 100, 400, previous ? "temporada-1" : null, 150, done, boost, 4000, 1200, 17, done, List.copyOf(lines));
    }

    @Test void everyMessageWithTypedArgumentsBuildsAndRenders() {
        for (MissionType t : MissionType.values()) {
            renders(PaseMessages.missionName(t, 3, "es_es"));
            renders(PaseMessages.missionName(t, 1, "en_us"));
            renders(PaseMessages.missionDone(com.zianblk.zianutilities.core.pase.MissionDef.of("m", t, 3, 300, 10), 300, "es_es"));
            renders(PaseMessages.missionShort(t));
        }
        for (boolean flag : new boolean[] {true, false})
            for (int level : new int[] {5, 200}) {
                for (Component c : PaseMessages.view(view(flag, flag, flag, level), "04:00", "es_es")) renders(c);
            }
        List<PaseEngine.MissionLine> none = List.of();
        for (Component c : PaseMessages.view(new PaseEngine.View("temporada-1", 0, 0, 800, 200, 0, 100, 0, null, 0, false, false, 4000, 4000, 60, false, none), "04:00", "es_es")) renders(c);
        for (Component c : List.of(
            PaseMessages.levelUp(5), PaseMessages.capReached("day", "04:00"), PaseMessages.capReached("mission", "04:00"), PaseMessages.capReached("boss", "04:00"), PaseMessages.capReached("raid", "04:00"), PaseMessages.capReached("weeklyRaid", "04:00"), PaseMessages.capReached("otra", "04:00"), PaseMessages.extraLevelUp(2), PaseMessages.xpGiven(5000L, "Ian", "en_us"), PaseMessages.xpNone("Ian"), PaseMessages.xpRemoved(10L, "Ian", "es_es"),
            PaseMessages.levelsGiven(3, "Ian"), PaseMessages.season("temporada-2", "2026-12-01 00:00", "2027-02-01 00:00", false),
            PaseMessages.season("temporada-1", "2026-10-01 00:00", "2026-12-01 00:00", true), PaseMessages.noPreviousSeason(),
            PaseMessages.seasonStarted("temporada-3", "2027-04-01 00:00"), PaseMessages.reloaded(), PaseMessages.reloadFailed("x"),
            PaseMessages.playerReset("Ian"), PaseMessages.failed("boom")))
            renders(c);
    }

    @Test void exploreAndTravelReadAsFullSentencesEverywhere() {
        var explore = PaseMessages.missionTitle(com.zianblk.zianutilities.core.pase.MissionDef.of("e", MissionType.EXPLORE, 3, 400, 10), "es_es");
        assertEquals("Descubre 3 biomas o estructuras nuevos", explore.getString());
        var travel = PaseMessages.missionTitle(com.zianblk.zianutilities.core.pase.MissionDef.of("t", MissionType.TRAVEL, 1500, 300, 10), "es_es");
        assertEquals("Recorre 1.500 bloques", travel.getString());
        assertEquals("Recorre 1 bloque", PaseMessages.missionName(MissionType.TRAVEL, 1, "es_es").getString());
        assertTrue(validArguments(travel));
    }

    @Test void travelIsInTheDefaultFileButSwitchedOffAndOldPoolsAreNotTouched() {
        var o = com.google.gson.JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
        for (String section : new String[] {"missions", "weekly"}) {
            boolean found = false;
            for (var e : o.getAsJsonObject(section).getAsJsonArray("pool")) {
                var m = e.getAsJsonObject();
                if (m.get("type").getAsString().equals("travel")) {
                    found = true;
                    assertFalse(m.get("enabled").getAsBoolean());
                }
            }
            assertTrue(found, section);
        }
        assertTrue(PaseConfig.parse(PaseConfig.defaultJson()).rules().missions().stream().noneMatch(m -> m.type() == MissionType.TRAVEL));
        assertTrue(PaseRulesPoolHasNoTravel());
    }

    private static boolean PaseRulesPoolHasNoTravel() {
        return com.zianblk.zianutilities.core.pase.PaseRules.defaultPool().stream().noneMatch(m -> m.type() == MissionType.TRAVEL);
    }

    @Test void problemReasonsAreTranslatableAndNeverRawEnglish() {
        for (String reason : new String[] {"disabled in config", "not started", "formatVersion no soportado", "", null}) renders(PaseMessages.off(reason));
        assertFalse(PaseMessages.off("disabled in config").getString().contains("disabled in config"));
        assertFalse(PaseMessages.off("not started").getString().contains("not started"));
    }

    @Test void aMessageWithAnEnumOrAnIdCannotEvenBeBuilt() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> com.zianblk.zianutilities.neoforge.Tr.c("k", "x %s", MissionType.FISH));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> com.zianblk.zianutilities.neoforge.Tr.c("k", "x %s", java.util.UUID.randomUUID()));
    }

    @Test void everyMissionOfTheDefaultPoolHasAName() {
        for (var def : com.zianblk.zianutilities.core.pase.PaseRules.defaultPool()) {
            renders(PaseMessages.missionTitle(def));
            renders(PaseMessages.missionDone(def, 300, "en_us"));
        }
        var iron = com.zianblk.zianutilities.core.pase.MissionDef.of("x", MissionType.BREAK_BLOCKS, 5, 100, 10, "#minecraft:iron_ores");
        var title = (net.minecraft.network.chat.contents.TranslatableContents) PaseMessages.missionTitle(iron).getContents();
        assertEquals("zianutilities.pase.title.break_blocks", title.getKey());
        var named = new com.zianblk.zianutilities.core.pase.MissionDef("y", MissionType.FISH, java.util.List.of(), 1, 1, 1, "", "Mi misión");
        assertEquals("Mi misión", PaseMessages.missionTitle(named).getString());
        renders(PaseMessages.delivered(128, Component.literal("x"), "en_us"));
        renders(PaseMessages.deliverNothing(Component.literal("x")));
        renders(PaseMessages.dimensionChanged("minecraft:the_nether", true));
        renders(PaseMessages.dimensionNoChange("minecraft:the_nether", false));
    }

    @Test void thousandsGetASeparatorByLanguage() {
        assertEquals("4.000", PaseMessages.num(4000, "es_es").getString());
        assertEquals("1.234.567", PaseMessages.num(1234567, "es_mx").getString());
        assertEquals("8,000", PaseMessages.num(8000, "en_us").getString());
        assertEquals("999", PaseMessages.num(999, "en_us").getString());
    }

    @Test void theViewIsShortAndEveryLineFitsTheDefaultChat() {
        var full = view(false, true, true, 5);
        var four = new PaseEngine.View(full.seasonId(), full.level(), full.xpIntoLevel(), full.xpPerLevel(), full.maxLevel(), full.extraLevels(), full.maxExtraLevels(), full.extraIntoLevel(),
            full.previousId(), full.previousLevel(), false, full.boost(), full.capTotal(), full.capLeft(), full.daysLeft(), full.premium(), full.missions().subList(0, 4));
        var lines = PaseMessages.view(four, "04:00", "es_es");
        assertTrue(lines.size() <= 10, "lineas: " + lines.size());
        for (Component c : lines) assertTrue(c.getString().replaceAll("§.", "").length() <= 52, c.getString());
        // The prefix the server adds is 12 characters long and only goes on the first line.
        assertTrue(lines.get(0).getString().replaceAll("§.", "").length() + 12 <= 60);
    }

    @Test void rewardMessagesBuildAndRenderWithValidArguments() {
        Component item = Component.literal("Diamante");
        String es = "es_es";
        for (long n : new long[] {1, 2, 1500}) {
            for (Component c : List.of(
                PaseMessages.rewardsClaimed(n, es), PaseMessages.rewardsPending(n, es), PaseMessages.remaining(n, es), PaseMessages.uncertain(n, es),
                PaseMessages.blocked("INVENTORY_FULL", n, es), PaseMessages.blocked("PC_FULL", n, es), PaseMessages.blocked("CONFIG_INVALID", n, es), PaseMessages.blocked("algo raro", n, es), PaseMessages.blocked(null, n, es),
                PaseMessages.premiumRemoved("temporada-1", "Ian", n, es), PaseMessages.prizesReopened(n, "Ian", es), PaseMessages.prizesMore(n, es),
                PaseMessages.prizesHeader("Ian", n, 10, 1, es)))
                renders(c);
        }
        for (Component c : List.of(
            PaseMessages.rewardItem(4, item, es), PaseMessages.rewardCoins(32L, Component.literal("goldcoin"), es), PaseMessages.rewardPokemon(Component.literal("Eevee")),
            PaseMessages.rewardPokemonRandom(), PaseMessages.rewardCommand(), PaseMessages.rewardClaimed(PaseMessages.rewardItem(4, item, es)),
            PaseMessages.rewardsNone(), PaseMessages.proof(), PaseMessages.premiumOn("temporada-2"), PaseMessages.itemDropped(item),
            PaseMessages.premiumGiven("temporada-2", java.util.UUID.randomUUID().toString(), "tbx-1"), PaseMessages.premiumDuplicate("tbx-1"),
            PaseMessages.premiumBadSeason("temporada-2", "temporada-1"), PaseMessages.premiumBadSeason("temporada-1", null),
            PaseMessages.premiumBadTransaction(), PaseMessages.premiumFailed(Component.literal("boom")), PaseMessages.premiumFailed(PaseMessages.premiumLocked()),
            PaseMessages.premiumFailed(PaseMessages.premiumTxUnreadable()), PaseMessages.premiumRemoveFailed(),
            PaseMessages.tebexProblem(PaseMessages.premiumBadTransaction(), "tbx-1", "uuid"), PaseMessages.tebexPending("tbx-1, tbx-2"),
            PaseMessages.prizesLine("temporada-1|free|1|base", PaseMessages.state(com.zianblk.zianutilities.core.pase.Prize.State.PENDING), PaseMessages.reason("INVENTORY_FULL")),
            PaseMessages.prizesOffline(), PaseMessages.failed(PaseMessages.lockedFile()), PaseMessages.failed(PaseMessages.pickOne())))
            renders(c);
        for (var state : com.zianblk.zianutilities.core.pase.Prize.State.values()) renders(PaseMessages.state(state));
        for (String code : new String[] {"INVENTORY_FULL", "PC_FULL", "CONFIG_INVALID", "NO_ECONOMY", "UNSUPPORTED_CURRENCY", "unsupported_currency", "wallet_full", "GENERATION_DISABLED", "NO_SPECIES", "COMMAND_NOT_ALLOWED", "COMMAND_REJECTED", "BAD_ITEM", "BAD_PLAYER_NAME",
            "NO_PREMIUM", "RESUME", "INTERRUPTED", "ADMIN_REDELIVER", "PROOF", "SAVE_FAILED", "CHECK_FAILED", "EXCEPTION", "DELIVERY_NOT_PROVEN", "DELIVERY_MISMATCH", "COINS_insufficient", "COMMAND_RESULT_0", "DESCONOCIDO"})
            renders(PaseMessages.reason(code));
        assertTrue(PaseMessages.reason("").getString().isEmpty());
        assertFalse(PaseMessages.blocked("CONFIG_INVALID", 5, es).getString().contains("CONFIG_INVALID"));
        assertFalse(PaseMessages.reason("INVENTORY_FULL").getString().contains("INVENTORY_FULL"));
        assertFalse(PaseMessages.state(com.zianblk.zianutilities.core.pase.Prize.State.UNCERTAIN).getString().contains("UNCERTAIN"));
    }

    @Test void countsUseThePluralFormAndThousandsGetASeparator() {
        assertTrue(PaseMessages.rewardsPending(1, "es_es").getString().contains("1 premio del pase pendiente"));
        assertTrue(PaseMessages.rewardsPending(2, "es_es").getString().contains("2 premios"));
        assertTrue(PaseMessages.rewardsClaimed(1, "es_es").getString().contains("1 premio "));
        assertEquals("zianutilities.pase.msg.rewards_pending.one", ((net.minecraft.network.chat.contents.TranslatableContents) PaseMessages.rewardsPending(1, "en_us").getContents()).getKey());
        assertEquals("zianutilities.pase.msg.rewards_pending", ((net.minecraft.network.chat.contents.TranslatableContents) PaseMessages.rewardsPending(7, "en_us").getContents()).getKey());
        assertTrue(PaseMessages.remaining(1, "es_es").getString().contains("Queda 1 premio"));
        assertTrue(PaseMessages.remaining(5, "es_es").getString().contains("Quedan 5 premios"));
        assertTrue(PaseMessages.rewardCoins(1500, Component.literal("oro"), "es_es").getString().contains("1.500"));
        assertTrue(PaseMessages.rewardCoins(1500, Component.literal("gold"), "en_us").getString().contains("1,500"));
        assertTrue(PaseMessages.prizesHeader("Ian", 12345, 1, 0, "es_es").getString().contains("12.345"));
        assertTrue(PaseMessages.premiumRemoved("temporada-2", "Ian", 1500, "es_es").getString().contains("1.500"));
        assertTrue(PaseMessages.premiumRemoved("temporada-2", "Ian", 1500, "es_es").getString().indexOf("temporada-2") < PaseMessages.premiumRemoved("temporada-2", "Ian", 1500, "es_es").getString().indexOf("Ian"));
    }

    @Test void seasonFileProblemsAreTranslatableWithTheirLevelTrackAndField() {
        String bad = "{\"formatVersion\":1,\"levels\":{\"7\":{\"free\":[{\"type\":\"item\",\"item\":\"minecraft:bread\",\"count\":0,\"id\":\"a\"}]}}}";
        var e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> PaseRewardJson.parseSeason(bad, 200));
        Component shown = PaseMessages.problem(e);
        renders(shown);
        var wrapper = (net.minecraft.network.chat.contents.TranslatableContents) shown.getContents();
        assertEquals("zianutilities.pase.problem.at", wrapper.getKey());
        assertEquals(7, wrapper.getArgs()[0]);
        assertEquals("free", wrapper.getArgs()[1]);
        assertTrue(wrapper.getArgs()[2] instanceof Component, "the nested problem is a translatable component too");
        renders(PaseMessages.rewardsInvalid(shown));
        renders(PaseMessages.problem(new IllegalStateException("raw")));
    }

    @Test void colorsAreAppliedToTheWholeMessageInCodeAndNeverBreakAfterAnArgument() {
        assertEquals(net.minecraft.ChatFormatting.GREEN.getColor(), PaseMessages.rewardsClaimed(12, "es_es").getStyle().getColor().getValue());
        assertEquals(net.minecraft.ChatFormatting.GREEN.getColor(), PaseMessages.rewardsClaimed(1, "es_es").getStyle().getColor().getValue());
        assertEquals(net.minecraft.ChatFormatting.YELLOW.getColor(), PaseMessages.rewardsPending(1500, "es_es").getStyle().getColor().getValue());
        assertEquals(net.minecraft.ChatFormatting.RED.getColor(), PaseMessages.uncertain(2, "en_us").getStyle().getColor().getValue());
        assertFalse(PaseMessages.rewardsClaimed(12, "es_es").getString().contains("§"));
    }

    @Test void unknownReasonsAndStatusesAreTranslatableAndTheCountsOfAMissionHavePluralForms() {
        var other = (net.minecraft.network.chat.contents.TranslatableContents) PaseMessages.reason("SOMETHING_ELSE").getContents();
        assertEquals("zianutilities.pase.reason.other", other.getKey());
        assertTrue(PaseMessages.reason("SOMETHING_ELSE").getString().startsWith("motivo desconocido"));
        assertTrue(PaseMessages.missionName(MissionType.TRADE, 1, "es_es").getString().contains("1 vez"));
        assertTrue(PaseMessages.missionName(MissionType.TRADE, 3, "es_es").getString().contains("3 veces"));
        assertTrue(PaseMessages.missionName(MissionType.BREAK_BLOCKS, 1500, "es_es").getString().contains("1.500 bloques"));
        assertEquals("zianutilities.pase.mission.fish.one", ((net.minecraft.network.chat.contents.TranslatableContents) PaseMessages.missionName(MissionType.FISH, 1, "en_us").getContents()).getKey());
        assertFalse(PaseMessages.premiumBadSeason("temporada-1", null).getString().contains("(-)"));
        assertFalse(PaseMessages.premiumBadSeason("temporada-1", null).getString().contains("anterior"));
        renders(PaseMessages.premiumNotRegistered());
        assertTrue(PaseMessages.premiumLocked().getString().charAt(0) == 'E' && PaseMessages.premiumTxUnreadable().getString().charAt(0) == 'E');
    }
}
