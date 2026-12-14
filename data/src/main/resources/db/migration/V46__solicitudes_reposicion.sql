-- Las solicitudes con orden siguen su área. Las independientes conservan la propia.
-- No asignar un área ni inventar decisiones para registros incompletos del CRUD anterior.
ALTER TABLE solicitudes_reposicion
    ADD COLUMN area_id uuid REFERENCES areas(id),
    ADD CONSTRAINT ck_reposicion_datos CHECK (
        articulo_id IS NOT NULL AND cantidad IS NOT NULL AND cantidad > 0 AND cantidad < 'Infinity'::numeric
        AND motivo IS NOT NULL AND motivo ~ '[^[:space:]]'
        AND solicitante_id IS NOT NULL AND creada_en IS NOT NULL
        AND (orden_id IS NULL) <> (area_id IS NULL)
    ) NOT VALID,
    ADD CONSTRAINT ck_reposicion_estado CHECK (
        estado IS NOT NULL AND (
            (estado = 'PENDIENTE' AND decision IS NULL AND justificacion IS NULL
                AND decidido_por IS NULL AND decidido_en IS NULL)
            OR (decidido_por IS NOT NULL AND decidido_en IS NOT NULL AND decision IS NOT NULL AND (
                (estado = 'APROBADA' AND decision = 'APROBAR')
                OR (estado = 'RECHAZADA' AND decision = 'RECHAZAR'
                    AND justificacion IS NOT NULL AND justificacion ~ '[^[:space:]]')
            ))
        )
    ) NOT VALID;
