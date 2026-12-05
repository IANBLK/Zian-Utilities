package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class PaseActivationTest {
    @Test void turningItOnOnlyChangesEnabledAndTheFileStillLoads() {
        String off = PaseConfig.defaultJson();
        assertFalse(PaseConfig.parse(off).enabled());
        String on = PaseConfig.withEnabled(off, true);
        PaseConfig c = PaseConfig.parse(on);
        assertTrue(c.enabled());
        assertEquals(PaseConfig.parse(off).rules(), c.rules());
        assertFalse(PaseConfig.parse(PaseConfig.withEnabled(on, false)).enabled());
    }

    @Test void theOtherKeysAreKept() {
        var o = JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
        o.getAsJsonObject("afk").addProperty("seconds", 99);
        String text = PaseConfig.withEnabled(o.toString(), true);
        assertEquals(99, PaseConfig.parse(text).afkSeconds());
    }

    @Test void aFileOfAnotherVersionIsNeverRewritten() {
        var o = JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
        o.addProperty("formatVersion", 99);
        assertThrows(IllegalArgumentException.class, () -> PaseConfig.withEnabled(o.toString(), true));
    }
}
