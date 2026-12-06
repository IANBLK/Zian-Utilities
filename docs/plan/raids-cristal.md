# Raids R3: daño visible, cristal semanal, filtro, Jade (feat/raids-cristal)

Base: feat/raids-editor 0604ced (PR #101). Un commit por punto. Raid Dens 0.14.4 (MIT) solo como dependencia, sin copiar su código; nada de PokeAurora.

- [x] 1. Daño visible en el duelo: parpadeo, sonido, partículas, retroceso, número flotante (`text_display` de 24 ticks), vida de la entidad proporcional (nunca 0) y porcentaje en la barra. Vida del jefe por defecto del tier 5: 200 (una espada de diamante quita el 3,5 %); configurable.
- [x] 2. Filtro de generación en cristales: solo depende de `respectGenerationFilter`, también en RAID_DEN_LOAD (solo dens naturales, `IS_NATURAL`), y sin candidato el cristal queda sin jefe (SET_RAID a null) o inactivo (carga). Los `/crd` no se tocan.
- [x] 3. Errores del editor con el nombre del campo («Especie del jefe»), en el idioma del lector.
- [x] 4. Jade opcional: «⚔ Raid PvP (duelo)» en rojo + «Combate cuerpo a cuerpo contra el Pokémon», o «Raid normal (combate Pokémon)».
- [x] 5. Cristal semanal en la entrada (`WeeklyCrystal`), reconocimiento por id `weekly/`.
- [x] 6. Duelo automático un tick después de llegar a la arena.
- [x] 7. `RaidDuelHookCheck` con las firmas del cristal.
- [x] 8. Banco Youer (smokes pase 1-4, R1 y weekly1-5), guion de cliente y capturas (jade-p16, duelo-*, editor c8-1).

## Decisiones

- **Firmas del cristal no encajan:** el servidor NO se detiene (el duelo sí sigue fallando al arrancar). La raid semanal vuelve al pedestal, el duelo empieza al pulsar al jefe y se avisa en el log y a los OP al entrar. Elegido porque el cristal es una mejora, no una condición del duelo.
- **Wishing pieces:** el cristal semanal queda con 0 deseos para que nadie cambie el jefe de la semana.
- **Cristal y límites:** intentos, premios y cola se miran en RAID_JOIN (antes de gastar nada); un jugador que entra y no pelea en 60 s devuelve el turno.
- **Dens naturales de tier alto:** solo entra el anfitrión (los demás ven «Otro jugador está en duelo»); requisitos mínimos, permiso y espera se comprueban antes de entrar.
- **Salida:** la del duelo en arena es la de Raid Dens (`queueStopInstance`); el duelo no teletransporta a nadie en arena.
- **Overrides de Generation Control:** hoy no existe ningún almacén de overrides en el mod (todos los usos pasan `null`); el filtro de raids usa el mismo resolver. Cuando exista, es un cambio en un solo sitio.
- **Cristal viejo tras mover la entrada:** solo se limpia mientras el servidor sigue encendido (el último sitio no se guarda).
- **Cristal en chunk descargado:** se coloca en cuanto el chunk carga (comprobación cada segundo).
