package com.zianblk.zianutilities.neoforge.cobblenav;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Warns at server start when Cobblenav is installed but the optional generation-filter mixin did not apply; checks structure, never a version number. */
public final class CobblenavHookCheck {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("ZianUtilities");
    static final String TARGET = "com.metacontent.cobblenav.spawndata.SpawnDataHelper";
    /** Methods the mixin hooks (name, parameter types) (the mixin wraps a Cobblemon call inside each). */
    static final java.util.Map<String, java.util.List<String>> HOOKED = java.util.Map.of(
        "checkPlayerSpawns", java.util.List.of("net.minecraft.server.level.ServerPlayer", "java.lang.String"),
        "checkFishingSpawns", java.util.List.of("net.minecraft.server.level.ServerPlayer"),
        "checkFixedAreaSpawns", java.util.List.of("net.minecraft.core.BlockPos", "net.minecraft.server.level.ServerPlayer", "java.lang.String"));

    private CobblenavHookCheck() {}

    /** True when the target class carries the marker interface the mixin adds. */
    static boolean applied(Class<?> target) {
        return ZianCobblenavHooked.class.isAssignableFrom(target);
    }

    static final String SELECTOR = "com/cobblemon/mod/common/api/spawning/selection/SpawningSelector";
    /** Exact descriptor the mixin's @At target uses. */
    static final String PROBABILITIES_DESC = "(Lcom/cobblemon/mod/common/api/spawning/spawner/Spawner;Ljava/lang/String;Ljava/util/List;)Ljava/util/Map;";

    /** Reads the original bytes (without the mixin) of the target and checks them; an unreadable class reports itself. */
    static java.util.List<String> missing(Class<?> target) {
        byte[] bytes = null;
        var loader = target.getClassLoader();
        if (loader != null) {
            try (var in = loader.getResourceAsStream(target.getName().replace('.', '/') + ".class")) {
                if (in != null) {
                    bytes = in.readAllBytes();
                }
            } catch (java.io.IOException e) {
                /* reported below as unreadable */
            }
        }
        if (bytes == null) {
            var out = new java.util.ArrayList<String>();
            if (!applied(target)) {
                out.add("mixin");
            }
            out.add(target.getName() + " (bytes)");
            return out;
        }
        return missing(bytes, applied(target));
    }

    /** What does not fit: "mixin" if the marker is missing, and "method[params]" / "method->getProbabilities" for each hooked method that is absent or no longer calls the wrapped Cobblemon method. */
    static java.util.List<String> missing(byte[] classBytes, boolean marker) {
        var out = new java.util.ArrayList<String>();
        if (!marker) {
            out.add("mixin");
        }
        var present = new java.util.HashSet<String>();
        var calls = new java.util.HashSet<String>();
        new org.objectweb.asm.ClassReader(classBytes).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                var params = java.util.Arrays.stream(org.objectweb.asm.Type.getArgumentTypes(desc)).map(org.objectweb.asm.Type::getClassName).toList();
                var h = HOOKED.get(name);
                if (h == null || !h.equals(params)) {
                    return null;
                }
                present.add(name);
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                        if (SELECTOR.equals(owner) && "getProbabilities".equals(n) && PROBABILITIES_DESC.equals(d)) {
                            calls.add(name);
                        }
                    }
                };
            }
        }, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        for (var h : new java.util.TreeMap<>(HOOKED).entrySet()) {
            if (!present.contains(h.getKey())) {
                out.add(h.getKey() + h.getValue());
            } else if (!calls.contains(h.getKey())) {
                out.add(h.getKey() + "\u2192getProbabilities");
            }
        }
        return out;
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try {
                if (!ModList.get().isLoaded("cobblenav")) {
                    return;
                }
                var missing = missing(Class.forName(TARGET, false, CobblenavHookCheck.class.getClassLoader()));
                String version = ModList.get().getModContainerById("cobblenav")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
                if (missing.isEmpty()) {
                    LOGGER.info("Zian Utilities: generation filter active in Cobblenav {}", version);
                } else {
                    LOGGER.warn("Zian Utilities: the generation filter for Cobblenav {} was not applied; its lists show every generation. Missing: {}", version, missing);
                }
            } catch (Throwable t) {
                LOGGER.warn("Zian Utilities: could not check the Cobblenav generation filter", t);
            }
        });
    }
}
