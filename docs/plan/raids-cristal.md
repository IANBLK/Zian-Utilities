# Raids R3: daño visible, cristal semanal, filtro, Jade (feat/raids-cristal)

Base: feat/raids-editor 0604ced (PR #101). Un commit por punto. Raid Dens 0.14.4 (MIT) solo como dependencia, sin copiar su código.

- [ ] 1. Daño visible en el duelo (parpadeo, sonido, partículas, número flotante, vida de la entidad, barra) y vida por defecto razonable
- [ ] 2. Filtro de generación en los cristales (sin depender de `enabled`, con overrides de Generation Control, también en RAID_DEN_LOAD, desactiva el cristal sin candidatos)
- [ ] 3. Error legible en el editor (etiqueta del campo, no la clave interna)
- [ ] 4. Jade: etiqueta «Raid PvP (duelo)» en el cristal
- [ ] 5. Cristal de la raid semanal en la entrada (WeeklyCrystal), reconocimiento por id `weekly/`
- [ ] 6. Duelo automático al llegar a la arena (dens naturales de tier alto y semanal en modo duelo)
- [ ] 7. RaidDuelHookCheck ampliado
- [ ] 8. Pruebas unitarias, smoke, banco Youer, guion de cliente y capturas

## Decisiones
