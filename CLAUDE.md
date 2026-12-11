# Zian-Utilities

Pase de batalla (el módulo más grande: misiones diarias y semanales del pase, editor OP en el juego, menú `/ZianUtilities menu`, premios con Pokémon, comandos y AveCoins), gacha, misiones globales semanales (`quests`, distintas de las del pase), filtro de generación (ex Zian-Generation-Spawns), vuelo con Pokémon y Zian Breeding (crianza propia, sin Cobbreeding ni Incubator). Módulos `core` y `neoforge`. Cobblemon 1.8.4.

## Reglas fijas (detalle en la skill `zian-mods`)

- Responde y escribe commits y PRs en español. Un hallazgo = un commit con su número; un lote = una rama (`fix/lote-x`) = un PR. Nunca se toca `main`.
- No reformatear líneas que no cambias. No subir jars. No subir dependencias fuera de ramas `chore/*`.
- No cambiar formatos de datos guardados sin migración. Los ids de registro son intocables.
- Todo subcomando admin lleva `.requires` explícito (en Youer olvidarlo lo abre a todos). Lo nuevo no depende de plugins: debe funcionar en NeoForge puro.
- Texto nuevo en `es_es`, `en_us` y `es_mx` con las mismas claves; el `es_es` existente no cambia salvo que Ian lo pida (el hook solo avisa).
- Toda función nueva trae su configuración editable dentro del juego (por ahora solo OP).
- No des nada por terminado sin compilar y probar; si no puedes, dilo.
- Pruebas completas con el banco (`D:\Claude\zian\banco`, skill `zian-banco`) antes de pedir prueba o fusión.

## Compilar y probar (Windows)

- `.\gradlew.bat build`. Para gastar menos tokens usa el resumen de la skill `zian-mods` (sección "Cómo gastar pocos tokens").

## Este repo

- Compila y prueba los módulos `core` y `neoforge`. Raíces `ZianUtilities` y `crianza`; nodos `admin.*` y `breeding-admin`.
- Usa `UtilitiesPermissions.allows(source, nodo, false)` para que la denegación de LuckPerms siga ganando.
- El filtro de generación lo respetan crianza, raids, pase y Cobblenav.
- Breeding reutiliza la idea del diario durable del GTS sin acoplar los mods; la prioridad es evitar duplicar Pokémon y cobros dobles.
- Raids (`raids/`): editor OP `/ZianUtilities raid admin editor` (config con requisitos mínimos y premios extra, `raid semanal deshacer`), cristal semanal (`WeeklyCrystal`), daño visible del duelo, Jade opcional, jefe y premio alfa/shiny (`alphaBoss`, `alphaRewardChance`). Planes: `docs/plan/raids-*.md`.
- Editor de crianza OP (`breeding/BreedingEditor`, mismo permiso que `breeding-admin`); calendario del pase (`pase/Calendar*`, `/ZianUtilities calendario` y `calendario ver|poner|reiniciar`, nodo `zianutilities.admin.calendario`, `zianutilities-calendario.json`); en el menú Zian los editores solo salen si el permiso (LuckPerms) lo permite.
