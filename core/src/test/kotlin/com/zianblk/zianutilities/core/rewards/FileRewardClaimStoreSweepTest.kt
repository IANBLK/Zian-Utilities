package com.zianblk.zianutilities.core.rewards

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class FileRewardClaimStoreSweepTest {
    @TempDir lateinit var dir: Path

    private fun claim() = RewardClaim(
        UUID.randomUUID(), UUID.randomUUID(), "global_quest", "1:capture",
        listOf(RewardComponent("capture", Reward.Currency("avecoins:coppercoin", 1))),
    )

    @Test fun `sweep removes only claimed journals the policy expires and is idempotent`() {
        val store = FileRewardClaimStore(dir)
        val states = mapOf(
            ComponentStatus.APPLIED to true, ComponentStatus.PENDING to false, ComponentStatus.IN_FLIGHT to false,
            ComponentStatus.UNCERTAIN to false, ComponentStatus.REJECTED to false,
        )
        val ids = states.map { (status, _) ->
            val c = claim(); store.save(RewardClaimRecord.pending(c).withComponent("capture", status)); status to c.claimId
        }.toMap()
        Files.writeString(dir.resolve("garbage.properties"), "x")
        assertEquals(1, store.sweepClaimed { true })
        assertEquals(0, store.sweepClaimed { true })
        for ((status, id) in ids) assertEquals(status != ComponentStatus.APPLIED, Files.exists(dir.resolve("$id.properties")), status.name)
        assertTrue(Files.exists(dir.resolve("garbage.properties")))
    }

    @Test fun `sweep keeps claimed journals the policy does not expire`() {
        val store = FileRewardClaimStore(dir); val c = claim()
        store.save(RewardClaimRecord.pending(c).withComponent("capture", ComponentStatus.APPLIED))
        assertEquals(0, store.sweepClaimed { false })
        assertTrue(Files.exists(dir.resolve("${c.claimId}.properties")))
    }
}
