package com.zianblk.zianutilities.neoforge.quests;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ClaimRetentionTest {
    @Test
    void onlyClosedGlobalWindowsExpire() {
        assertTrue(ClaimRetention.globalQuestClosed("global_quest", "100:capture", 200));
        assertFalse(ClaimRetention.globalQuestClosed("global_quest", "200:capture", 200));
        assertFalse(ClaimRetention.globalQuestClosed("pase", "100:capture", 200));
        assertFalse(ClaimRetention.globalQuestClosed("global_quest", "garbage", 200));
    }

    @Test
    void weeklyKeysParseOrAreIgnored() {
        assertArrayEquals(new String[]{"123", "battle"}, ClaimRetention.weekly("progression_quest", "weekly:123:battle"));
        assertNull(ClaimRetention.weekly("progression_quest", "campaign:gen1:0"));
        assertNull(ClaimRetention.weekly("pase", "weekly:123:battle"));
        assertNull(ClaimRetention.weekly("progression_quest", "weekly:x:battle"));
    }
}
