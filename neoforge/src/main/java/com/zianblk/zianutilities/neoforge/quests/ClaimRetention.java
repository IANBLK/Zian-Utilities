package com.zianblk.zianutilities.neoforge.quests;

/** Which paid reward journals can be dropped: only those of closed windows nobody will ask for again. */
final class ClaimRetention {
    private ClaimRetention() {}

    /** Global quest claims have sourceId "windowStart:objective"; they only matter inside their own window. */
    static boolean globalQuestClosed(String module, String sourceId, long currentWindow) {
        if (!"global_quest".equals(module)) return false;
        try {
            return Long.parseLong(sourceId.substring(0, sourceId.indexOf(':'))) < currentWindow;
        } catch (RuntimeException unknown) {
            return false;
        }
    }

    /** Progression weekly claims have sourceId "weekly:start:objective"; returns {start, objective} or null. */
    static String[] weekly(String module, String sourceId) {
        if (!"progression_quest".equals(module) || !sourceId.startsWith("weekly:")) return null;
        String[] parts = sourceId.split(":");
        if (parts.length != 3) return null;
        try {
            Long.parseLong(parts[1]);
        } catch (NumberFormatException unknown) {
            return null;
        }
        return new String[]{parts[1], parts[2]};
    }
}
