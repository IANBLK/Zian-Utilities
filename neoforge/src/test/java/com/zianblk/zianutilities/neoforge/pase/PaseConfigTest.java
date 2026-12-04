package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.PaseRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PaseConfigTest {
    private static String edit(Consumer<JsonObject> change) {
        JsonObject o = JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
        change.accept(o);
        return o.toString();
    }

    private static void rejects(Consumer<JsonObject> change, String part) {
        var e = assertThrows(IllegalArgumentException.class, () -> PaseConfig.parse(edit(change)));
        assertTrue(e.getMessage().contains(part), e.getMessage());
    }

    @Test void defaultsAreOffAndMatchTheDecidedNumbers() {
        PaseConfig c = PaseConfig.defaults();
        assertFalse(c.enabled());
        PaseRules r = c.rules();
        assertEquals(200, r.levels());
        assertEquals(800, r.xpPerLevel());
        assertEquals(4000, r.dailyCap());
        assertEquals(8000, r.boostCap());
        assertEquals(2, r.boostFactor());
        assertEquals(10, r.boostDays());
        assertEquals(1500, r.extraLevelXp());
        assertEquals(2, r.seasonMonths());
        assertFalse(r.streakEnabled());
        assertEquals(java.time.LocalTime.of(4, 0), r.resetTime());
        assertEquals(PaseRules.defaultPool().size(), r.missions().size());
        assertEquals(java.util.List.of("minecraft:overworld"), r.unlockedDimensions());
        assertEquals(1400, r.sourceCap("mission"));
        assertTrue(r.sourceCap("mission") <= (int) (0.35 * r.dailyCap()));
        assertEquals(PaseRules.defaults().missions(), r.missions());
    }

    @Test void anEmptyZoneMeansTheSystemZoneAndAfkDefaultsTo150() {
        PaseConfig c = PaseConfig.defaults();
        assertEquals(java.time.ZoneId.systemDefault(), c.rules().zone());
        assertEquals(150, c.afkSeconds());
        assertEquals(java.time.ZoneId.systemDefault(), PaseConfig.parse(edit(o -> o.getAsJsonObject("daily").addProperty("zone", "  "))).rules().zone());
        assertEquals(java.time.ZoneId.of("Europe/Madrid"), PaseConfig.parse(edit(o -> o.getAsJsonObject("daily").addProperty("zone", "Europe/Madrid"))).rules().zone());
    }

    @Test void theFileWrittenTheFirstTimeLoadsBack(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config/zianutilities-pase.json");
        PaseConfig c = PaseConfig.load(file);
        assertTrue(Files.exists(file));
        assertFalse(c.enabled());
        assertEquals(c.rules(), PaseConfig.load(file).rules());
    }

    @Test void unknownKeysBadTypesAndNewerVersionsFailClosed() {
        rejects(o -> o.addProperty("surprise", 1), "Clave desconocida");
        rejects(o -> o.getAsJsonObject("xp").addProperty("dailyCapp", 5), "Clave desconocida");
        rejects(o -> o.addProperty("formatVersion", 3), "formatVersion");
        rejects(o -> o.remove("formatVersion"), "formatVersion");
        rejects(o -> o.addProperty("enabled", "yes"), "true o false");
        rejects(o -> o.getAsJsonObject("xp").addProperty("xpPerLevel", "lots"), "entero");
        rejects(o -> o.getAsJsonObject("xp").addProperty("xpPerLevel", 0), "entre");
        rejects(o -> o.getAsJsonObject("xp").addProperty("boostCap", 1000), "boostCap");
        rejects(o -> o.getAsJsonObject("daily").addProperty("zone", "Mars/Base"), "zona");
        rejects(o -> o.getAsJsonObject("daily").addProperty("resetTime", "25:99"), "hora");
        rejects(o -> o.getAsJsonObject("season").addProperty("firstStart", "ayer"), "firstStart");
        assertThrows(IllegalArgumentException.class, () -> PaseConfig.parse("{not json"));
        assertThrows(IllegalArgumentException.class, () -> PaseConfig.parse("[]"));
    }

    @Test void missionsCannotPassThirtyFivePercentOfTheDailyCap() {
        rejects(o -> o.getAsJsonObject("missions").addProperty("dailyCap", 1401), "35 %");
        PaseConfig ok = PaseConfig.parse(edit(o -> o.getAsJsonObject("missions").addProperty("dailyCap", 1000)));
        assertEquals(1000, ok.rules().sourceCap("mission"));
    }

    private static JsonObject entry(PaseConfig unused, JsonObject o, String id) {
        for (var e : o.getAsJsonObject("missions").getAsJsonArray("pool")) if (e.getAsJsonObject().get("id").getAsString().equals(id)) return e.getAsJsonObject();
        throw new AssertionError(id);
    }

    @Test void aDisabledMissionLeavesThePool() {
        PaseConfig c = PaseConfig.parse(edit(o -> entry(null, o, "fish").addProperty("enabled", false)));
        assertTrue(c.rules().missions().stream().noneMatch(m -> m.id().equals("fish")));
        assertEquals(PaseRules.defaultPool().size() - 1, c.rules().missions().size());
    }

    @Test void theDefaultPoolHasOnlyRawMaterialsAndOverworldFirst() {
        for (var m : PaseRules.defaultPool()) {
            for (String f : m.filter()) assertFalse(f.contains("ingot") || f.contains("block") || f.contains("nugget") || f.contains("netherite") || f.contains("scrap"), m.id());
            assertTrue(m.xp() >= 300 && m.xp() <= 400, m.id());
        }
        assertTrue(PaseConfig.warnings(PaseRules.defaults()).isEmpty());
        assertTrue(PaseRules.defaultPool().stream().anyMatch(m -> m.dimension().equals(PaseRules.NETHER)));
        assertTrue(PaseRules.defaultPool().stream().anyMatch(m -> m.dimension().equals(PaseRules.END)));
    }

    @Test void theConfigRejectsBadMissions() {
        rejects(o -> entry(null, o, "fish").addProperty("target", 0), "entre");
        rejects(o -> entry(null, o, "fish").addProperty("target", -3), "entre");
        rejects(o -> entry(null, o, "fish").addProperty("xp", -1), "entre");
        rejects(o -> entry(null, o, "fish").addProperty("weight", -1), "entre");
        rejects(o -> entry(null, o, "fish").addProperty("type", "dance"), "desconocido");
        rejects(o -> entry(null, o, "mine-iron").add("filter", JsonParser.parseString("[\"Not A Thing\"]")), "filtro");
        rejects(o -> entry(null, o, "fish").add("filter", JsonParser.parseString("[\"minecraft:cod\"]")), "filter");
        rejects(o -> entry(null, o, "fish").addProperty("id", "trade"), "repetido");
        rejects(o -> entry(null, o, "fish").addProperty("requiresDimension", "Mars Base"), "dimensión");
        rejects(o -> o.getAsJsonObject("missions").addProperty("perDay", 9), "entre");
        rejects(o -> o.getAsJsonObject("missions").getAsJsonArray("unlockedDimensions").add("no es valida"), "dimensión");
        rejects(o -> entry(null, o, "fish").addProperty("surprise", 1), "Clave desconocida");
        /* A dimension nobody has (it may come from a mod) is fine. */
        PaseConfig.parse(edit(o -> entry(null, o, "fish").addProperty("requiresDimension", "somemod:deep_dark_realm")));
    }

    @Test void deliveringIngotsOnlyWarns() {
        PaseConfig c = PaseConfig.parse(edit(o -> {
            var e = entry(null, o, "give-coal");
            e.add("filter", JsonParser.parseString("[\"minecraft:iron_ingot\", \"minecraft:iron_block\"]"));
        }));
        assertEquals(2, PaseConfig.warnings(c.rules()).size());
    }

    private static final String V1 = "{\"formatVersion\":1,\"enabled\":true,\"missions\":{\"perDay\":6,\"dailyCap\":1000,\"types\":{\"fish\":{\"target\":7,\"xp\":111,\"enabled\":false},\"trade\":{\"target\":5}}}}";

    @Test void aVersionOneFileMigratesKeepingItsNumbers() {
        PaseConfig c = PaseConfig.parse(V1);
        assertTrue(c.enabled());
        assertEquals(6, c.rules().missionsPerDay());
        assertEquals(1000, c.rules().sourceCap("mission"));
        assertEquals(6, c.rules().missions().size());
        var trade = c.rules().missions().stream().filter(m -> m.id().equals("trade")).findFirst().orElseThrow();
        assertEquals(5, trade.target());
        assertEquals(300, trade.xp());
        assertEquals(150, c.rules().missions().stream().filter(m -> m.id().equals("breakBlocks")).findFirst().orElseThrow().target());
        assertTrue(c.rules().missions().stream().noneMatch(m -> m.id().equals("fish")));
        assertEquals(java.util.List.of("minecraft:overworld"), c.rules().unlockedDimensions());
    }

    @Test void migrationOnDiskKeepsABackupAndNeverOverwritesAnOlderOne(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("zianutilities-pase.json");
        Files.writeString(file, V1);
        Files.writeString(dir.resolve("zianutilities-pase.json.bak"), "old backup");
        PaseConfig c = PaseConfig.load(file);
        assertEquals(6, c.rules().missions().size());
        assertEquals("old backup", Files.readString(dir.resolve("zianutilities-pase.json.bak")));
        assertEquals(V1, Files.readString(dir.resolve("zianutilities-pase.json.bak2")));
        assertEquals(2, JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("formatVersion").getAsInt());
        assertEquals(c.rules(), PaseConfig.load(file).rules());
    }

    @Test void aBrokenVersionOneFileIsLeftAloneAndFailsClosed(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("zianutilities-pase.json");
        String broken = V1.replace("\"target\":5", "\"target\":\"mucho\"");
        Files.writeString(file, broken);
        assertThrows(IllegalArgumentException.class, () -> PaseConfig.load(file));
        assertEquals(broken, Files.readString(file));
        assertFalse(Files.exists(dir.resolve("zianutilities-pase.json.bak")));
    }

    @Test void aFutureVersionIsRefusedAndNeverRewritten(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("zianutilities-pase.json");
        String future = PaseConfig.defaultJson().replace("\"formatVersion\": 2", "\"formatVersion\": 3");
        Files.writeString(file, future);
        assertThrows(IllegalArgumentException.class, () -> PaseConfig.load(file));
        assertEquals(future, Files.readString(file));
    }

    @Test void openingAndClosingADimensionIsSavedAndSurvivesAReload(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("zianutilities-pase.json");
        PaseConfig.load(file);
        PaseConfig.saveUnlocked(file, java.util.List.of("minecraft:overworld", "minecraft:the_nether"));
        assertEquals(java.util.List.of("minecraft:overworld", "minecraft:the_nether"), PaseConfig.load(file).rules().unlockedDimensions());
        PaseConfig.saveUnlocked(file, java.util.List.of("minecraft:overworld"));
        assertEquals(java.util.List.of("minecraft:overworld"), PaseConfig.load(file).rules().unlockedDimensions());
        assertEquals(PaseRules.defaultPool().size(), PaseConfig.load(file).rules().missions().size());
        assertThrows(IllegalArgumentException.class, () -> PaseConfig.saveUnlocked(file, java.util.List.of("no valida")));
        assertEquals(java.util.List.of("minecraft:overworld"), PaseConfig.load(file).rules().unlockedDimensions());
    }

    @Test void sourcesCarryTheirOwnXpAndCap() {
        PaseConfig c = PaseConfig.parse(edit(o -> { o.getAsJsonObject("boss").addProperty("xp", 123); o.getAsJsonObject("raid").addProperty("enabled", false); }));
        assertEquals(123, c.source("boss").xp());
        assertFalse(c.source("raid").enabled());
        assertEquals(1500, c.source("weeklyRaid").dailyCap());
    }
}
