-- Las decisiones antiguas se conservan sin asignar responsables o verificaciones inventadas.
ALTER TABLE retornos_servicio ADD COLUMN restricciones_revisadas boolean;
ALTER TABLE retornos_servicio ADD CONSTRAINT chk_retorno_decision_nueva CHECK (
    maquina_id IS NULL OR decision IS NULL OR
    (decision IN ('APROBADA', 'RECHAZADA') AND responsable_id IS NOT NULL AND decidido_en IS NOT NULL
      AND ((decision = 'APROBADA' AND restricciones_revisadas IS TRUE)
        OR (decision = 'RECHAZADA' AND motivo IS NOT NULL AND btrim(motivo) <> '')))
) NOT VALID;
