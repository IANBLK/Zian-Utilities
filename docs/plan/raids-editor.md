# Editor OP de raids (feat/raids-editor)

Base: main e826806. Un commit por parte.

- [x] 1. Núcleo: requisitos mínimos (`minPlayerLevel`, `minArmor`), orden de fases, pruebas
- [x] 2. Esquema v2 de los dos JSON (requisitos y `extraRewards`), lectura de v1, escritura canónica, pruebas de ida y vuelta
- [ ] 3. Premios extra: diario propio con la entrega segura del pase, enganches en duelo/batalla, sin doble entrega
- [ ] 4. Requisitos mínimos al empezar el duelo (sin gastar el intento)
- [ ] 5. Servidor del editor: sesión, validación, guardado atómico con historial, concurrencia, recarga con vuelta atrás
- [ ] 6. Comandos: `raid admin editor`, `raid semanal deshacer`
- [ ] 7. Red + pantalla: General, Tiers, Premios extra, Semanal (lista y formulario)
- [ ] 8. Tarjeta del hub (solo OP)
- [ ] 9. Textos es_es / es_mx / en_us
- [ ] 10. `gradlew build --rerun-tasks`, banco Youer (smokes R1/R2 y pase), guion de cliente y capturas

Decisiones: los premios extra son una lista con pesos de la que se sortea UNO por victoria (como el sorteo extra del pase; por eso no admite «premio aleatorio» anidado). Una victoria = daño requerido alcanzado (duelo) o victoria (batalla de Raid Dens).
