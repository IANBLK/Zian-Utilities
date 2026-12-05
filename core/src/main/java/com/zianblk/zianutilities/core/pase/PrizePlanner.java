package com.zianblk.zianutilities.core.pase;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Turns progress into owed prizes. It looks at the XP, not at the level events, so a premium bought late, an old save and a
 * lost event all give the same result, and running it again never adds a prize twice (the id is the key).
 */
public final class PrizePlanner {
  private PrizePlanner() {}

  /**
   * Adds the missing prizes of the given seasons. A season whose rewards are not available ({@code rewardsOf} returns null)
   * is skipped and picked up the next time. Returns how many prizes were added.
   */
  public static int sync(PlayerPase p, PaseRules rules, List<String> seasonIds, Function<String, SeasonRewards> rewardsOf, long now) {
    int added = 0;
    for (String season : seasonIds) {
      SeasonRewards rewards = rewardsOf.apply(season);
      PlayerPase.Progress pr = p.seasons.get(season);
      if (rewards == null || pr == null) continue;
      boolean premium = p.premium.contains(season);
      long top = Math.min(rules.levels(), pr.xp / rules.xpPerLevel());
      for (int level = 1; level <= top; level++) {
        SeasonRewards.Level entry = rewards.level(level);
        if (entry == null) continue;
        long reached = reachedAt(p, season, level);
        added += add(p, season, Prize.Track.FREE, level, entry.free(), now, reached);
        /* The paid reward is earned when both things are true, the level reached and the premium bought: the later of the two counts. */
        if (premium) added += add(p, season, Prize.Track.PREMIUM, level, entry.premium(), now, Math.max(reached, p.premiumSince.getOrDefault(season, 0L)));
      }
      if (!premium) continue;
      long extra = pr.extraXp / rules.extraLevelXp();
      for (int level = rewards.extraEvery(); level <= extra; level += rewards.extraEvery()) {
        if (p.prizes.containsKey(Prize.idOf(season, Prize.Track.EXTRA, level, "0"))) continue;
        PaseReward drawn = LootTable.draw(rewards.loot(), LootTable.seed(p.id, season, level));
        if (drawn != null) added += add(p, season, Prize.Track.EXTRA, level, List.of(drawn.withId("0")), now, Long.MAX_VALUE);
      }
    }
    if (added > 0) p.dirty = true;
    return added;
  }

  /** When the player reached a level, from its level event; -1 when the event is gone (it was handed out long ago). */
  private static long reachedAt(PlayerPase p, String season, int level) {
    long at = -1;
    for (LevelEvent e : p.events) if (!e.extra() && e.level() == level && e.seasonId().equals(season)) at = Math.max(at, e.atMillis());
    return at;
  }

  private static int add(PlayerPase p, String season, Prize.Track track, int level, List<PaseReward> rewards, long now, long reached) {
    int added = 0;
    if (p.legacyLevels.contains(Prize.levelKey(season, track, level))) return 0;
    for (PaseReward reward : rewards) {
      /* A reward the editor added after the player reached this level is not owed to them: only what is earned from now on. */
      if (reward.addedAt() > 0 && reached < reward.addedAt()) continue;
      PaseReward given = reward;
      if (reward.kind() == PaseReward.Kind.RANDOM) {
        /* The server draws now and the prize keeps the result: claiming twice, a restart or an edit of the file cannot change it. */
        PaseReward drawn = LootTable.draw(reward.table(), LootTable.seed(p.id, season + "|" + track.name().toLowerCase(java.util.Locale.ROOT) + "|" + reward.id(), level));
        if (drawn == null) continue;
        given = drawn.withId(reward.id()).withAddedAt(reward.addedAt());
      }
      Prize z = new Prize(season, track, level, reward.id() == null ? "0" : reward.id(), given);
      if (p.prizes.putIfAbsent(z.id, z) == null) {
        z.updated = now;
        added++;
      }
    }
    return added;
  }

  /** A refund: the paid prizes of that season that were not given yet are dropped. Given or uncertain ones stay for the admin. Returns how many. */
  public static int revokePremium(PlayerPase p, String seasonId) {
    List<String> drop = new ArrayList<>();
    for (Prize z : p.prizes.values()) if (z.seasonId.equals(seasonId) && z.premiumOnly() && z.state == Prize.State.PENDING) drop.add(z.id);
    drop.forEach(p.prizes::remove);
    // The paid levels are not "already planned" any more: a premium bought again must create their prizes.
    if (p.legacyLevels.removeIf(k -> k.startsWith(seasonId + "|premium|"))) p.dirty = true;
    if (!drop.isEmpty()) p.dirty = true;
    return drop.size();
  }

  /** Delivered prizes of seasons that can no longer produce prizes are forgotten; pending ones are never dropped. */
  public static void prune(PlayerPase p, List<String> keepSeasons) {
    if (p.prizes.values().removeIf(z -> z.state == Prize.State.DELIVERED && !keepSeasons.contains(z.seasonId))) p.dirty = true;
  }

  public static long pending(PlayerPase p) {
    return p.prizes.values().stream().filter(z -> z.state == Prize.State.PENDING).count();
  }
}
