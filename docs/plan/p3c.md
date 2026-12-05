# P3c: calendario de conexión

Rama `feat/p3c-calendario` (desde main ed219b4). Un commit por parte.

- [x] 1. Núcleo: `CalendarConfig`, `PlayerCalendar`, `CalendarEngine` (sin racha, una reclamación por día de juego, ciclo 7 o 28, vuelta a 1, cambio de ciclo) y pruebas.
- [x] 2. Archivos: configuración `zianutilities-calendario.json` (ejemplo editable, formatVersion) y datos por jugador (lazy, atómico, diario de premios).
- [x] 3. Servidor: módulo (cargar, minutos conectado, entrega segura con diario, pendientes tras reinicio, aviso al entrar), comandos (`calendario` jugador; `calendario ver|poner|reiniciar` admin).
- [x] 4. Pantalla del jugador (rejilla 7x4, tooltips, contador, tarjeta del hub).
- [x] 5. Editor OP: pestaña «Calendario» (interruptor, ciclo, días grandes, minutos, premios por casilla).
- [x] 6. Textos es_es, es_mx, en_us; maquetación e2/e3/e4.
- [x] Pruebas: unitarias (core 31 + neoforge), build, banco Youer (smoke del diario fases 5-6 y pase 1-4), guion de cliente es_es e2/e4, en_us e2, hold, comandos con y sin OP, capturas.
- [ ] Pendiente: banco NeoForge (`todo --plataforma neoforge`), `carga` con el diario activo y capturas de en_us e4.

## Reglas

- Día de juego = el del pase (hora de reinicio de `zianutilities-pase.json`), aunque el pase esté apagado.
- Racha (`streak`, por defecto activada, cambio pedido por Ian): faltar un día de juego completo (con el servidor encendido) vuelve a la casilla 1 con ciclo nuevo; lo entregado o pendiente no se pierde. Apagada: sin racha, sigue por donde iba. Un día sin servidor (sin tick) no rompe la racha de nadie: el módulo guarda los últimos 60 días vivos en `alive.json`.
- Al reclamar las 28 (`onFinish`): `restart` (por defecto) ciclo nuevo al día siguiente, la racha sigue; `hold` se queda en la última casilla («Calendario completado») hasta que el admin reinicie. Nunca dos premios el mismo día.
- Cambio de ciclo a mitad: si lo reclamado >= nuevo ciclo, el siguiente día de juego empieza ciclo nuevo en la casilla 1 (lo pendiente se conserva, lo ya dado no se repite). Si el ciclo crece, sigue donde iba.
- Premios: mismo diario que el pase (`PrizeClaimer`), temporada ficticia `calendario-<ciclo>`; el ciclo nuevo usa otro número y por eso un premio entregado nunca se repite.
- El archivo de datos del jugador solo se crea al reclamar (o al contar minutos si `minOnlineMinutes > 0`); los premios entregados de ciclos viejos se podan.

## Nombre y decisiones

- Lo que ve el jugador se llama «Diario del entrenador» (en_us «Trainer's Journal»); en código, claves, JSON y comandos sigue `calendario`, con alias `diario`.
- Editor: pestaña «Diario» (días, como una pista gratis) con botón «Ajustes» (interruptor, ciclo, racha, al terminar, minutos); el botón «Día grande» está en la barra inferior.
- No se añadió botón en PaseScreen: la entrada es la tarjeta del hub y el comando.
