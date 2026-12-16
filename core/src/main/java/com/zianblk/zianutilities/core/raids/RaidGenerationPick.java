package com.zianblk.zianutilities.core.raids;

import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Re-draws a raid boss among candidates that pass the generation filter; empty when every one is denied. */
public final class RaidGenerationPick {
    private RaidGenerationPick() {}

    public static <T> Optional<T> reroll(List<T> candidates, Predicate<T> allowed, Random random) {
        List<T> ok = candidates.stream().filter(allowed).toList();
        return ok.isEmpty() ? Optional.empty() : Optional.of(ok.get(random.nextInt(ok.size())));
    }

    /**
     * Same tier first; when every boss of that tier is denied, the allowed bosses of the nearest tier (the lower one
     * on a tie), so a crystal never keeps a boss of a closed generation just because its tier has none open.
     */
    public static <T> Optional<T> nearestTier(List<T> candidates, ToIntFunction<T> tier, int wanted, Predicate<T> allowed, Random random) {
        List<T> ok = candidates.stream().filter(allowed).toList();
        if (ok.isEmpty()) return Optional.empty();
        int best = ok.stream().mapToInt(t -> distance(tier.applyAsInt(t), wanted)).min().getAsInt();
        List<T> closest = ok.stream().filter(t -> distance(tier.applyAsInt(t), wanted) == best).toList();
        return Optional.of(closest.get(random.nextInt(closest.size())));
    }

    /** Lower tiers rank before the higher one at the same distance. */
    private static int distance(int tier, int wanted) {
        return tier <= wanted ? 2 * (wanted - tier) : 2 * (tier - wanted) + 1;
    }
}
