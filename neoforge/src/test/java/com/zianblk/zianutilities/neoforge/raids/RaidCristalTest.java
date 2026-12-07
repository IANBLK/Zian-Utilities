package com.zianblk.zianutilities.neoforge.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.zianblk.zianutilities.neoforge.Tr;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** R3: the weekly raid is recognised by its boss id, the generation filter does not need the duels switched on, and editor errors name the field. */
class RaidCristalTest {
    private static ResourceLocation id(String ns, String path) { return ResourceLocation.fromNamespaceAndPath(ns, path); }

    @Test void weeklyRaidIsRecognisedByTheIdOfItsBossNotByTheRaidUuid() {
        assertTrue(WeeklyBossFactory.isWeeklyId(id("zianutilities", "weekly/semana-a-w12")));
        assertTrue(WeeklyBossFactory.isWeeklyId(id("zianutilities", "weekly/semana-a")));
        assertFalse(WeeklyBossFactory.isWeeklyId(id("cobblemonraiddens", "weekly/semana-a")));
        assertFalse(WeeklyBossFactory.isWeeklyId(id("zianutilities", "other/x")));
        assertFalse(WeeklyBossFactory.isWeeklyId(null));
    }

    @Test void raidIdIsTakenOutOfTheBossId() {
        assertEquals("semana-a", WeeklyBossFactory.raidIdOf(id("zianutilities", "weekly/semana-a-w12")));
        assertEquals("semana-a", WeeklyBossFactory.raidIdOf(id("zianutilities", "weekly/semana-a")));
        assertEquals("semana-w", WeeklyBossFactory.raidIdOf(id("zianutilities", "weekly/semana-w-w3")));
    }

    @Test void generationFilterDoesNotNeedTheDuelsEnabled() {
        var off = RaidsConfig.parse("{\"formatVersion\":2,\"enabled\":false,\"respectGenerationFilter\":true}");
        assertFalse(off.enabled());
        assertTrue(RaidsConfig.filterApplies(off, true), "duels off, filter on: the filter still works");
        assertFalse(RaidsConfig.filterApplies(RaidsConfig.parse("{\"formatVersion\":2,\"respectGenerationFilter\":false}"), true));
        assertTrue(RaidsConfig.filterApplies(null, true), "a config that did not load keeps the filter on");
        assertFalse(RaidsConfig.filterApplies(off, false), "no server, nothing to ask");
    }

    @Test void aServerWithNoGenerationOpenDoesNotFilterRaids() {
        var none = com.zianblk.zianutilities.core.generation.GenerationState.Companion.none();
        assertTrue(RaidsConfig.noGenerationOpen(none));
        assertFalse(RaidsConfig.noGenerationOpen(com.zianblk.zianutilities.core.generation.GenerationState.Companion.all()));
    }

    @Test void editorErrorNamesTheFieldNotTheKey() {
        var doc = JsonParser.parseString("{\"enabled\":true,\"raids\":[{\"id\":\"a\",\"displayName\":\"A\",\"mode\":\"DUEL\",\"boss\":{\"pokemon\":{\"species\":\"\"},\"raid_tier\":\"TIER_FIVE\",\"raid_type\":\"FIRE\"}}]}").getAsJsonObject();
        var issue = RaidEditorChecks.weekly(doc).stream().filter(i -> i.path().endsWith("species")).findFirst().orElseThrow();
        String sent = Tr.enc(issue.key(), issue.es(), issue.args().toArray());
        assertFalse(sent.indexOf((char) 2) >= 0 && Tr.parse(sent)[1].indexOf((char) 2) >= 0, "the fallback text carries no marker");
        Component shown = Tr.dec(sent);
        var first = ((TranslatableContents) shown.getContents()).getArgs()[0];
        assertTrue(first instanceof Component, "the field name travels as a translatable component");
        assertEquals("zianutilities.raids.editor.f.species", ((TranslatableContents) ((Component) first).getContents()).getKey());
    }

    @Test void everyFieldNameHasItsLabelInAllLanguages() throws Exception {
        for (String lang : List.of("es_es", "es_mx", "en_us")) {
            var json = JsonParser.parseString(new String(RaidCristalTest.class.getResourceAsStream("/assets/zianutilities/lang/" + lang + ".json").readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            for (String field : RaidEditorChecks.FIELDS) assertTrue(json.has("zianutilities.raids.editor.f." + field), lang + " lacks the label of " + field);
        }
        assertNotEquals(RaidEditorChecks.field("species"), "species");
        assertEquals("rewardDelivery_unknown", RaidEditorChecks.field("rewardDelivery_unknown"));
    }
}
