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

- [ ] Pools diario y semanal con el mismo editor, dimensiones abiertas, perDay y perWeek, topes, hora y día de reinicio, `ui.rouletteEnabled`.
