# Zian Utilities

**Requires Zian Core** (`ziancore`) on client and server. Raids and PvP need Cobblemon Raid Dens 0.14.10+ and Cloth Config. / **Requiere Zian Core** en cliente y servidor. Cobblemon Raid Dens (opcional) necesita Cloth Config.

**Language notice:** The current in-game interface, preset dialogues and administrator messages are primarily Spanish. English localization is incomplete. The English guide explains the controls and includes their Spanish button names. Changing Minecraft to English does not translate administrator-written NPC names, dialogues or configuration text.

[English user and administrator guide](https://github.com/IANBLK/Zian-Utilities/blob/main/docs/GUIDE.md) · [Guía en español](https://github.com/IANBLK/Zian-Utilities/blob/main/docs/GUIA_ES.md)

Manage Pokémon generations, breed compatible party Pokémon, run recurring quests and offer configurable Gachas from a responsive in-game hub.

Breeding displays both parents and estimated offspring with hover details. Players can inspect jobs, accelerate waiting with configured currencies and claim completed offspring to their PC. Breeding eligibility is independent from generation-based natural spawn restrictions.

Gachas open as a named catalog with configurable icons and descriptions. Prize probabilities are visible before spending a ticket. The hub includes Missions, Gachas and Breeding cards, with layouts improved for GUI scales 3 and 4.

Administrators can limit flying Pokémon mount speed and maximum stamina without changing player fly permissions. Disabling these limits restores normal riding; it does not prohibit flight.

A command-only 3x3 mining enchantment lets compatible pickaxes mine an area while respecting player block-breaking permissions, drops and durability. It is not added to normal enchanting or loot.

Custom bows accept durability enchantments and have distinct arrow-damage bonuses. Problematic Reforged armor is retired; existing pieces convert to vanilla equivalents with item components preserved. Weapons remain.

Install on client and server: Minecraft 1.21.1, Java 21, NeoForge 21.1.x, Cobblemon 1.8.2 and Kotlin for Forge 5.10 or compatible newer 5.x. AVECOINS 2.3/2.4/2.5 is optional for supported currency features.

Durable progress supports optional SQLite migration and safe administrative maintenance. Back up the world before upgrades or migration.

## Español

Controle generaciones, críe Pokémon, configure misiones y Gachas y limite velocidad/estamina de monturas. La crianza no depende del bloqueo de generaciones. Instale en cliente y servidor con Cobblemon 1.8.2. Respalde antes de actualizar.

## Latest update — 0.2.1

New **slot machine**: unbreakable block, profile editor, exact charging with a journal and safe prize delivery, "always wins" or "can lose" profiles. Riding speed and stamina limits now apply to flying, running and swimming; new switch to allow or block flying with Pokémon. Raid cooldown is per crystal, with view/reset from the console, support for Raid Dens phased adventures and Raid Dens 0.14.10 (**Cobblemon Raid Dens needs Cloth Config**). Cobblenav hides Pokémon from disabled generations. The public-permission warning names the real roots. GeckoLib 4.9.6, Kotlin for Forge 5.13.0. Review fixes included.

Requires **Zian Core** (`ziancore`) on client and server: it provides the SQLite driver, so the jar is much smaller. Built for NeoForge 21.1.268 with updated dependencies.

## Novedades — Español

Nueva **tragaperras**: bloque irrompible, editor de perfiles, cobro exacto con diario y entrega segura de premios, perfiles «siempre premia» o «puede perder». Los límites de velocidad y estamina de las monturas valen también para volar, correr y nadar; nuevo interruptor para permitir o bloquear volar con Pokémon. La espera de raids es por cristal, con ver/reiniciar desde la consola, aventuras por fases de Raid Dens y Raid Dens 0.14.10 (**Cobblemon Raid Dens necesita Cloth Config**). Cobblenav oculta los Pokémon de generaciones desactivadas. El aviso de permisos públicos nombra las raíces reales. GeckoLib 4.9.6 y Kotlin for Forge 5.13.0. Incluye las correcciones de la revisión.

Requiere **Zian Core** (`ziancore`) en cliente y servidor: aporta el driver SQLite y el jar pesa mucho menos. Compilado para NeoForge 21.1.268 con dependencias actualizadas.

Minecraft 1.21.1 · NeoForge · Java 21. Install the same mod version on client and server. Back up your world before upgrading; replace the old JAR instead of keeping both copies.
