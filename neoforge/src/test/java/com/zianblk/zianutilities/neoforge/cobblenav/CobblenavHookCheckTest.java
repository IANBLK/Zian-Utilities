package com.zianblk.zianutilities.neoforge.cobblenav;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CobblenavHookCheckTest {
    static class Hooked implements ZianCobblenavHooked {}

    @Test
    void detectsMarker() {
        assertTrue(CobblenavHookCheck.applied(Hooked.class));
        assertFalse(CobblenavHookCheck.applied(Object.class));
    }

    @Test
    void unreadableForeignClassReportsMarkerAndBytes() {
        var m = CobblenavHookCheck.missing(Object.class);
        assertTrue(m.contains("mixin"));
        assertTrue(m.contains("java.lang.Object (bytes)"), m.toString());
    }

    private static final String SP = "net/minecraft/server/level/ServerPlayer";

    /** A fake target with the three hooked methods; callsBy lists the ones that call getProbabilities with the given descriptor. */
    private static byte[] fake(java.util.Set<String> callsBy, String desc, boolean dropFishing, boolean wrongFishingSig) {
        var cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, "fake/Helper", null, "java/lang/Object", null);
        var defs = new java.util.LinkedHashMap<String, String>();
        defs.put("checkPlayerSpawns", "(L" + SP + ";Ljava/lang/String;)V");
        if (!dropFishing) {
            defs.put("checkFishingSpawns", wrongFishingSig ? "(Ljava/lang/String;)V" : "(L" + SP + ";)V");
        }
        defs.put("checkFixedAreaSpawns", "(Lnet/minecraft/core/BlockPos;L" + SP + ";Ljava/lang/String;)V");
        for (var e : defs.entrySet()) {
            var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, e.getKey(), e.getValue(), null, null);
            mv.visitCode();
            if (callsBy.contains(e.getKey())) {
                mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
                mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
                mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
                mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
                mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE, CobblenavHookCheck.SELECTOR, "getProbabilities", desc, true);
                mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            }
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(5, 5);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final java.util.Set<String> ALL = java.util.Set.of("checkPlayerSpawns", "checkFishingSpawns", "checkFixedAreaSpawns");

    @Test
    void nothingMissingWhenEveryHookedMethodCallsTheWrappedMethod() {
        assertTrue(CobblenavHookCheck.missing(fake(ALL, CobblenavHookCheck.PROBABILITIES_DESC, false, false), true).isEmpty());
    }

    @Test
    void methodWithoutTheCallIsReported() {
        var m = CobblenavHookCheck.missing(fake(java.util.Set.of("checkPlayerSpawns", "checkFixedAreaSpawns"), CobblenavHookCheck.PROBABILITIES_DESC, false, false), true);
        assertTrue(m.size() == 1 && m.get(0).equals("checkFishingSpawns\u2192getProbabilities"), m.toString());
    }

    @Test
    void changedCallDescriptorIsReported() {
        var m = CobblenavHookCheck.missing(fake(ALL, "(Ljava/lang/String;)Ljava/util/Map;", false, false), true);
        assertTrue(m.size() == 3, m.toString());
    }

    @Test
    void changedSignatureOrMissingMethodIsReported() {
        assertTrue(CobblenavHookCheck.missing(fake(ALL, CobblenavHookCheck.PROBABILITIES_DESC, false, true), true).stream().anyMatch(x -> x.startsWith("checkFishingSpawns[")));
        assertTrue(CobblenavHookCheck.missing(fake(ALL, CobblenavHookCheck.PROBABILITIES_DESC, true, false), true).stream().anyMatch(x -> x.startsWith("checkFishingSpawns[")));
    }

    @Test
    void missingMarkerIsReported() {
        assertTrue(CobblenavHookCheck.missing(fake(ALL, CobblenavHookCheck.PROBABILITIES_DESC, false, false), false).contains("mixin"));
    }
}
