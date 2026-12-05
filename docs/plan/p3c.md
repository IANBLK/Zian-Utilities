# P3c: calendario de conexión

Rama `feat/p3c-calendario` (desde main ed219b4). Un commit por parte.

- [x] 1. Núcleo: `CalendarConfig`, `PlayerCalendar`, `CalendarEngine` (sin racha, una reclamación por día de juego, ciclo 7 o 28, vuelta a 1, cambio de ciclo) y pruebas.
- [ ] 2. Archivos: configuración `zianutilities-calendario.json` (ejemplo editable, formatVersion) y datos por jugador (lazy, atómico, diario de premios).
- [ ] 3. Servidor: módulo (cargar, minutos conectado, entrega segura con diario, pendientes tras reinicio, aviso al entrar), comandos (`calendario` jugador; `calendario ver|poner|reiniciar` admin).
- [ ] 4. Pantalla del jugador (rejilla 7x4, tooltips, contador, tarjeta del hub).
- [ ] 5. Editor OP: pestaña «Calendario» (interruptor, ciclo, días grandes, minutos, premios por casilla).
- [ ] 6. Textos es_es, es_mx, en_us; maquetación e2/e3/e4.
- [ ] Pruebas: unitarias, build, banco Youer, guion de cliente y capturas.

## Reglas

- Día de juego = el del pase (hora de reinicio de `zianutilities-pase.json`), aunque el pase esté apagado.
- Racha (`streak`, por defecto activada, cambio pedido por Ian): faltar un día de juego completo (con el servidor encendido) vuelve a la casilla 1 con ciclo nuevo; lo entregado o pendiente no se pierde. Apagada: sin racha, sigue por donde iba. Un día sin servidor (sin tick) no rompe la racha de nadie: el módulo guarda los últimos 60 días vivos en `alive.json`.
- Al reclamar las 28 (`onFinish`): `restart` (por defecto) ciclo nuevo al día siguiente, la racha sigue; `hold` se queda en la última casilla («Calendario completado») hasta que el admin reinicie. Nunca dos premios el mismo día.
- Cambio de ciclo a mitad: si lo reclamado >= nuevo ciclo, el siguiente día de juego empieza ciclo nuevo en la casilla 1 (lo pendiente se conserva, lo ya dado no se repite). Si el ciclo crece, sigue donde iba.
- Premios: mismo diario que el pase (`PrizeClaimer`), temporada ficticia `calendario-<ciclo>`; el ciclo nuevo usa otro número y por eso un premio entregado nunca se repite.
- El archivo de datos del jugador solo se crea al reclamar (o al contar minutos si `minOnlineMinutes > 0`); los premios entregados de ciclos viejos se podan.
