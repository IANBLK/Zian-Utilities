# Zian Utilities

Battle pass, raids, breeding, gachas, slot machines, quests and more for Cobblemon servers, with in-game editors. / Pase de batalla, raids, crianza, gachas, tragaperras, misiones y más, con editores en el juego.

## 📖 Guide / Guía

**Full guide with installation, commands, permissions and configuration:** [English](https://ianblk.github.io/Zian-Docs/en/utilities/) · [Español](https://ianblk.github.io/Zian-Docs/utilities/)

All Zian mods: [ianblk.github.io/Zian-Docs/en](https://ianblk.github.io/Zian-Docs/en/) · [ianblk.github.io/Zian-Docs](https://ianblk.github.io/Zian-Docs/)

## What it does

- **Battle pass** with seasons (200 levels, daily XP caps, double-XP final days), daily and weekly missions, free and premium rewards (Tebex compatible) and a **daily rewards calendar**.
- **Raids** with duels against the boss, crystals with per-crystal cooldown, a rotating **weekly raid**, alpha raids and an in-game raid editor (with Cobblemon Raid Dens).
- Pokémon **breeding** with waiting time, slots and acceleration with currencies; an in-game breeding editor.
- **Gachas** with visible prize odds, **slot machines** with exact charging and safe prize delivery, and global capture **quests**.
- **Generation control** for spawns, a **speed and stamina limit** for Pokémon mounts (flying, running, swimming) and a command-only 3×3 mining enchantment.
- Everything is set up with **in-game editors** that validate what you type and save with a backup. Optional SQLite storage through Zian Core.

## Requirements

Install on **client and server**:

| | Version |
|---|---|
| Minecraft | 1.21.1 |
| NeoForge | 21.1.268 |
| Java | 21 |
| Cobblemon | 1.8.4 (1.8.x) |
| Kotlin for Forge | 5.13 (5.10 or newer 5.x) |
| **Zian Core** | 1.0.0 or newer (required) |
| **Cobblemon Raid Dens** | 0.14.10 or newer 0.14.x — required for raids and PvP (0.14.8 and 0.14.9 are broken) |
| **Cloth Config** | required by Cobblemon Raid Dens |
| AVECOINS | 3.0, optional (currencies and tickets) |
| Jade | 15.10 or newer, optional |

**Language notice:** in-game texts exist in Spain Spanish, Mexican Spanish and English; texts written by the administrator are never translated.

## Español

- **Pase de batalla** de 200 niveles con misiones diarias y semanales, recompensas gratis y de pago (compatible con Tebex) y **calendario de recompensas diarias**.
- **Raids** con duelos contra el jefe, raid semanal rotatoria y editor en el juego; **crianza**, **gachas**, **tragaperras** y **misiones** globales.
- **Control de generaciones**, límite de velocidad y estamina de monturas y encantamiento de minado 3×3.
- Requisitos: Minecraft 1.21.1, NeoForge 21.1.268, Java 21, Cobblemon 1.8.4, Kotlin for Forge 5.13 y **Zian Core**. Para raids y PvP: **Cobblemon Raid Dens 0.14.10+** y **Cloth Config**. AVECOINS 3.0 y Jade son opcionales.
- **Guía completa:** [ianblk.github.io/Zian-Docs/utilities](https://ianblk.github.io/Zian-Docs/utilities/)

## Latest update — 0.2.2

`/zianstorage` is now unified across Zian mods: each mod checks its own permission (`zianutilities.admin.storage`) and a player without permission no longer sees the command. LuckPerms wildcards (`*`) do not grant the admin permissions; without LuckPerms, OP level 3 is required. Updating all Zian mods at once is recommended (with mixed versions, an admin who only has the LuckPerms node may not get in). Error messages of `/zianstorage` are now translated.

## Novedades — Español

`/zianstorage` queda unificado entre los mods Zian: cada mod comprueba su propio permiso (`zianutilities.admin.storage`) y un jugador sin permiso ya no ve el comando. Los comodines de LuckPerms (`*`) no conceden los permisos de administración; sin LuckPerms hace falta OP 3. Se recomienda actualizar todos los mods Zian a la vez (con versiones mezcladas, un admin con solo el nodo de LuckPerms puede no entrar). Los mensajes de error de `/zianstorage` ya están traducidos.

Minecraft 1.21.1 · NeoForge · Java 21. Install the same mod version on client and server. Back up your world before upgrading; replace the old JAR instead of keeping both copies.
