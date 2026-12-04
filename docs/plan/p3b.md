# P3b: editor en el juego para los OP (pase)

Lo pide Ian: «las recompensas del pase también las pueda configurar desde dentro del juego, ya que podría agregar cosas de algún mod o incluso ítems custom de algún plugin». Reglas: skill `zian-config-gui`.

Se reparte en dos PR para que cada uno se pueda probar:

## P3b-1 Recompensas (rama feat/p3b-editor-premios)

- [x] Modelo (sin dibujar) del editor de listas con pesos, genérico y reutilizable (raids, gacha y misiones lo usarán después): filas con tipo, peso, activo, cantidad mín/máx, añadir, editar, borrar, mover, validar.
- [x] Validación: peso ≤ 0, mín > máx, ítem inexistente, monedas fuera de la lista de AveCoins, comando fuera de la lista blanca o sin OP 4. Mensaje claro y nada se guarda.
- [x] Guardado del archivo de premios de la temporada: atómico, con `ConfigHistory` (copia rotando 10, deshacer, registro JSON por línea de quién y qué). Recarga en caliente con `PaseRewards.reload()`.
- [x] Red y servidor: solo OP (`opOnly(... "admin.pase")`); entradas de comando solo OP 4. La lista blanca no se edita desde el juego.
- [x] Pantalla: pistas gratis, premium y niveles extra (loot table con pesos). Tipos:
  - ítem de la mano (ItemStack completo con componentes, nombre, lore y CustomModelData);
  - ítem por id con buscador (de cualquier mod);
  - monedas de AveCoins elegidas de una lista (los tickets van como ítem);
  - comando (solo OP 4).
- [x] Las tarjetas y las filas muestran el ítem real. Una entrada de un mod que ya no está sale marcada como no válida y avisa a los OP al entrar.
- [x] Cambios a mitad de temporada: solo cambia lo que se gane desde ese momento.
- [x] Textos en es_es, en_us y es_mx. Maquetación limpia a escalas 2, 3 y 4, con debugLayout.
- [x] Pruebas del modelo, banco (editar, guardar, deshacer, reclamar el premio editado, ítem custom con componentes, ítem de mod quitado, comando sin OP 4) y capturas.

## P3b-2 Misiones y ajustes (rama aparte, después)

- [x] Modelo `MissionsDraft` (core): borrador del pool diario/semanal (con `WeightedList`), dimensiones, perDay/perWeek, topes, hora/día de reinicio y ruleta; validación con claves traducibles.
- [x] Validación de registro en el servidor (tipo, filtro bloque/ítem/entidad/tag, dimensión). Decisión: un `perDay`/`perWeek` mayor que las misiones activas y sorteables **se rechaza** (no se limita en silencio); abrir el Nether o activar misiones lo arregla.
- [x] Guardado atómico con `ConfigHistory`, recarga en caliente con vuelta atrás (`PaseModule.reload`), deshacer seguro y detección de dos OP a la vez. `pase admin dimension` escribe el mismo archivo con la misma recarga; el editor lo relee si cambió.
- [x] Red (`pase-editor-2`) y servidor: solo OP (`admin.pase`), todo se valida de nuevo en el servidor, paquetes acotados (200 filas por lista, textos de 8.000).
- [x] Cambios a mitad de día/semana: las misiones sorteadas hoy y esta semana se fijan (`BoardPins`, guardadas en `boards.json`) antes de cambiar las reglas, con la misión completa; borrar, desactivar o editar una misión en curso no cambia su objetivo ni su XP hasta el reinicio; el pool nuevo se usa en el siguiente sorteo. Cambiar la hora o el día de reinicio: las claves de día y de semana solo suben, así que cada frontera reinicia una vez, nunca dos ni ninguna; una semana guardada hasta 6 días por delante (por un día de reinicio anterior) ya no se retrocede. Si el nuevo límite ya había pasado, el reinicio llega una sola vez en la siguiente acción del jugador. Pruebas unitarias en `MissionsEditorTest`.
- [x] Pantalla: pestañas Misiones, Semanales y Ajustes (scroll, números con un clic, formulario de alta y edición, medidas mínimas).
- [x] Textos en es_es, en_us y es_mx (los avisos de dimensión del comando cambian de «desde ahora» a «desde el próximo reinicio»).
- [x] `gradlew build --rerun-tasks`, banco (compilar, smokes pase/raids/extras) y guion de cliente `pase-editor-misiones-p3b2` con capturas a e2/e3/e4 en es_es y en_us.
