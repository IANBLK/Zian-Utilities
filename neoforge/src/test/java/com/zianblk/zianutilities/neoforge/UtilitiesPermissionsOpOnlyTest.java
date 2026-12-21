package com.zianblk.zianutilities.neoforge;

import com.zianblk.zianutilities.neoforge.breeding.LuckPermsLookup.Decision;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UtilitiesPermissionsOpOnlyTest {
    @Test void opWithoutNodeIsAllowed() {
        assertTrue(UtilitiesPermissions.decideOpOnly(true, Decision.ABSENT, Decision.UNDEFINED));
    }
    @Test void nonOpWithExplicitTrueIsDenied() {
        assertFalse(UtilitiesPermissions.decideOpOnly(false, Decision.TRUE, Decision.TRUE));
    }
    @Test void levelFallbackAndLuckPermsDecisions() {
        assertTrue(UtilitiesPermissions.decideAtLevel(true, Decision.ABSENT, Decision.ABSENT));
        assertFalse(UtilitiesPermissions.decideAtLevel(false, Decision.UNDEFINED, Decision.UNDEFINED));
        assertTrue(UtilitiesPermissions.decideAtLevel(false, Decision.TRUE, Decision.UNDEFINED));
        assertFalse(UtilitiesPermissions.decideAtLevel(true, Decision.FALSE, Decision.TRUE));
        assertFalse(UtilitiesPermissions.decideAtLevel(true, Decision.TRUE, Decision.FALSE));
    }
    @Test void opWithExplicitFalseIsDenied() {
        assertFalse(UtilitiesPermissions.decideOpOnly(true, Decision.FALSE, Decision.ABSENT));
        assertFalse(UtilitiesPermissions.decideOpOnly(true, Decision.TRUE, Decision.FALSE));
    }
}
