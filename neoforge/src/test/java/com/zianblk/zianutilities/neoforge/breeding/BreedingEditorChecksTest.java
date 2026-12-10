package com.zianblk.zianutilities.neoforge.breeding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The validation, the units and the file merge of the breeding editor (pure, no game). */
class BreedingEditorChecksTest {
    private static JsonObject defaults() { return BreedingEditorChecks.docOf(new BreedingConfig()); }

    private static List<String> paths(JsonObject doc) { return BreedingEditorChecks.check(doc).stream().map(BreedingEditorChecks.Issue::path).toList(); }

    @Test void theFactoryValuesAreValidAndMatchTheLoader() {
        assertTrue(BreedingEditorChecks.check(defaults()).isEmpty());
        new BreedingConfig().validate();
    }

    @Test void minimumLongerThanBaseIsRejected() {
        JsonObject doc = defaults();
        doc.addProperty("baseMinutes", 240);
        doc.addProperty("minimumMinutes", 300);
        var issues = BreedingEditorChecks.check(doc);
        assertEquals(List.of("minimumMinutes"), issues.stream().map(BreedingEditorChecks.Issue::path).toList());
        assertTrue(issues.get(0).key().endsWith("time_order"));
        assertEquals(List.of("5", "4"), issues.get(0).args());
    }

    @Test void timesBelowTwoHoursOrAboveAYearAreRejected() {
        JsonObject doc = defaults();
        doc.addProperty("minimumMinutes", 60);
        assertEquals(List.of("minimumMinutes"), paths(doc));
        doc = defaults();
        doc.addProperty("baseMinutes", 525_601);
        assertEquals(List.of("baseMinutes"), paths(doc));
        doc.addProperty("baseMinutes", 525_600);
        assertTrue(paths(doc).isEmpty());
    }

    @Test void unorderedOrOutOfRangeSlotsAreRejected() {
        JsonObject doc = defaults();
        doc.addProperty("defaultSlots", 3);
        doc.addProperty("vipSlots", 2);
        assertEquals(List.of("vipSlots"), paths(doc));
        doc = defaults();
        doc.addProperty("vipSlots", 9);
        doc.addProperty("maxSlots", 9);
        assertEquals(List.of("vipSlots", "maxSlots"), paths(doc));
        doc = defaults();
        doc.addProperty("defaultSlots", 0);
        assertEquals(List.of("defaultSlots"), paths(doc));
        doc = defaults();
        doc.addProperty("defaultSlots", 2);
        doc.addProperty("vipSlots", 2);
        doc.addProperty("maxSlots", 2);
        assertTrue(paths(doc).isEmpty());
        doc.addProperty("maxSlots", 1.5);
        assertEquals(List.of("maxSlots"), paths(doc));
    }

    @Test void alphaChanceOutsideZeroToOneHundredPercentIsRejected() {
        for (double bad : new double[] {-0.01, 1.01, 5}) {
            JsonObject doc = defaults();
            doc.addProperty("alphaChance", bad);
            assertEquals(List.of("alphaChance"), paths(doc), "alpha " + bad);
        }
        for (double ok : new double[] {0, 0.05, 1}) {
            JsonObject doc = defaults();
            doc.addProperty("alphaChance", ok);
            assertTrue(paths(doc).isEmpty(), "alpha " + ok);
        }
        JsonObject doc = defaults();
        doc.addProperty("alphaChance", "mucho");
        assertEquals(List.of("alphaChance"), paths(doc));
    }

    @Test void textInANumberFieldAndMissingBooleansAreRejected() {
        JsonObject doc = defaults();
        doc.addProperty("baseMinutes", "doce");
        doc.remove("enabled");
        assertEquals(List.of("enabled", "baseMinutes"), paths(doc));
    }

    private static JsonObject withCoins(String json) {
        JsonObject doc = defaults();
        doc.add("currencies", JsonParser.parseString(json));
        return doc;
    }

    @Test void currenciesNeedAValidUniqueIdAndMinutesInRange() {
        assertTrue(paths(withCoins("[{\"id\":\"avecoins:goldcoin\",\"minutes\":10}]")).isEmpty());
        assertTrue(paths(withCoins("[]")).isEmpty());
        assertEquals(List.of("currency.0"), paths(withCoins("[{\"id\":\"Oro Coin\",\"minutes\":10}]")));
        assertEquals(List.of("currency.0"), paths(withCoins("[{\"id\":\"\",\"minutes\":10}]")));
        assertEquals(List.of("currency.0"), paths(withCoins("[{\"id\":\"a:b\",\"minutes\":0}]")));
        assertEquals(List.of("currency.0"), paths(withCoins("[{\"id\":\"a:b\",\"minutes\":525601}]")));
        assertEquals(List.of("currency.0"), paths(withCoins("[{\"id\":\"a:b\",\"minutes\":\"diez\"}]")));
        assertEquals(List.of("currency.1"), paths(withCoins("[{\"id\":\"a:b\",\"minutes\":1},{\"id\":\"a:b\",\"minutes\":2}]")));
    }

    @Test void moreThanTheLoaderAllowsIsRejected() {
        JsonArray rows = new JsonArray();
        for (int i = 0; i <= BreedingEditorChecks.MAX_COINS; i++) {
            JsonObject row = new JsonObject();
            row.addProperty("id", "avecoins:coin" + i);
            row.addProperty("minutes", 1);
            rows.add(row);
        }
        JsonObject doc = defaults();
        doc.add("currencies", rows);
        assertEquals(List.of("currencies"), paths(doc));
    }

    @Test void whatTheEditorAcceptsTheLoaderAccepts() {
        JsonObject doc = defaults();
        doc.addProperty("baseMinutes", 90);
        doc.addProperty("minimumMinutes", 120 - 0);
        assertFalse(paths(doc).isEmpty());
        doc.addProperty("baseMinutes", 300);
        doc.addProperty("alphaChance", 0.155);
        doc.addProperty("defaultSlots", 2);
        doc.addProperty("vipSlots", 4);
        doc.addProperty("maxSlots", 8);
        assertTrue(paths(doc).isEmpty());
        JsonObject file = new JsonObject();
        file.addProperty("balanceRevision", 3);
        file.addProperty("somethingUnknown", "kept");
        BreedingEditorChecks.applyTo(doc, file);
        BreedingConfig loaded = new com.google.gson.Gson().fromJson(file, BreedingConfig.class);
        loaded.validate();
        assertEquals(300, loaded.baseMinutes);
        assertEquals(0.155, loaded.alphaChance);
        assertEquals(3, loaded.balanceRevision);
        assertEquals("kept", file.get("somethingUnknown").getAsString());
        assertEquals(BreedingConfig.defaultCurrencies(), loaded.currencyReductionsMinutes);
    }

    @Test void minutesReadAsHoursAndComeBackAsTheSameMinutes() {
        assertEquals("12", BreedingEditorChecks.showHours(720));
        assertEquals("1.5", BreedingEditorChecks.showHours(90));
        assertEquals("0", BreedingEditorChecks.showHours(0));
        assertEquals(720L, BreedingEditorChecks.hoursToMinutes("12"));
        assertEquals(90L, BreedingEditorChecks.hoursToMinutes("1,5"));
        assertEquals(90L, BreedingEditorChecks.hoursToMinutes(" 1.5 "));
        assertNull(BreedingEditorChecks.hoursToMinutes("doce"));
        assertNull(BreedingEditorChecks.hoursToMinutes(""));
        for (long m = 1; m <= 525_600; m += (m < 3000 ? 1 : 97))
            assertEquals(m, BreedingEditorChecks.hoursToMinutes(BreedingEditorChecks.showHours(m)), "minutes " + m);
    }

    @Test void fractionsReadAsPercentAndComeBack() {
        assertEquals("5", BreedingEditorChecks.showPercent(0.05));
        assertEquals("100", BreedingEditorChecks.showPercent(1));
        assertEquals("0.5", BreedingEditorChecks.showPercent(0.005));
        assertEquals(0.05, BreedingEditorChecks.percentToFraction("5"));
        assertEquals(0.055, BreedingEditorChecks.percentToFraction("5,5"));
        assertNull(BreedingEditorChecks.percentToFraction("x"));
        assertNull(BreedingEditorChecks.percentToFraction("NaN"));
        for (int tenth = 0; tenth <= 1000; tenth++) {
            double fraction = tenth / 1000.0;
            assertEquals(fraction, BreedingEditorChecks.percentToFraction(BreedingEditorChecks.showPercent(fraction)), "tenth " + tenth);
        }
    }

    @Test void coinIdsFollowTheLoaderPattern() {
        assertTrue(BreedingEditorChecks.validCoinId("avecoins:goldcoin"));
        assertTrue(BreedingEditorChecks.validCoinId("goldcoin"));
        assertFalse(BreedingEditorChecks.validCoinId("AveCoins:Gold"));
        assertFalse(BreedingEditorChecks.validCoinId("a:b:c"));
        assertFalse(BreedingEditorChecks.validCoinId(""));
        assertFalse(BreedingEditorChecks.validCoinId(null));
    }

    @Test void theChangeLineNamesWhatChanged() {
        JsonObject before = defaults(), after = defaults();
        assertEquals("", BreedingEditorChecks.diff(before, after));
        after.addProperty("baseMinutes", 900);
        after.getAsJsonArray("currencies").remove(0);
        String line = BreedingEditorChecks.diff(before, after);
        assertTrue(line.contains("baseMinutes: 720→900"), line);
        assertTrue(line.contains("moneda avecoins:coppercoin: 2→-"), line);
    }
}
