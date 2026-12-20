package com.zianblk.zianutilities.neoforge.generation;

import com.zianblk.zianutilities.core.generation.Generation;
import com.zianblk.zianutilities.core.generation.GenerationState;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoOpenGenerationWarningTest {
    @Test
    void warnsOnlyWhenNoGenerationIsOpen() {
        assertTrue(NoOpenGenerationWarning.needsWarning(GenerationState.Companion.none()));
        assertFalse(NoOpenGenerationWarning.needsWarning(new GenerationState(Set.of(Generation.GEN_1))));
        assertFalse(NoOpenGenerationWarning.needsWarning(GenerationState.Companion.all()));
    }
}
