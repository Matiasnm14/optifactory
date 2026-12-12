-- Los retornos históricos se conservan sin suponer máquina o autor de registro.
ALTER TABLE retornos_servicio
    ADD COLUMN orden_evaluacion bigint GENERATED ALWAYS AS IDENTITY,
    ADD COLUMN maquina_id uuid REFERENCES maquinas(id),
    ADD COLUMN registrado_por uuid REFERENCES usuarios(id),
    ADD COLUMN registrado_en timestamptz,
    ADD COLUMN sin_condiciones_pendientes boolean;
ALTER TABLE retornos_servicio ADD CONSTRAINT chk_retorno_evaluacion_datos CHECK (
    maquina_id IS NULL OR (intervencion_id IS NOT NULL AND registrado_por IS NOT NULL AND registrado_en IS NOT NULL
        AND sin_condiciones_pendientes IS NOT NULL AND
        ((sin_condiciones_pendientes AND (condiciones_pendientes IS NULL OR btrim(condiciones_pendientes) = '')) OR
         (NOT sin_condiciones_pendientes AND condiciones_pendientes IS NOT NULL AND btrim(condiciones_pendientes) <> '')))
) NOT VALID;
CREATE TABLE verificaciones_retorno_servicio (
    id uuid PRIMARY KEY,
    retorno_id uuid NOT NULL REFERENCES retornos_servicio(id),
    descripcion text NOT NULL CHECK (btrim(descripcion) <> ''),
    resultado text NOT NULL CHECK (resultado IN ('CONFORME', 'NO_CONFORME', 'NO_APLICA')),
    justificacion text,
    registrado_por uuid NOT NULL REFERENCES usuarios(id),
    registrado_en timestamptz NOT NULL,
    CONSTRAINT chk_verificacion_retorno_justificacion CHECK
        (resultado <> 'NO_APLICA' OR (justificacion IS NOT NULL AND btrim(justificacion) <> ''))
);
CREATE INDEX idx_retornos_intervencion_orden ON retornos_servicio (intervencion_id, orden_evaluacion DESC);
CREATE INDEX idx_verificaciones_retorno ON verificaciones_retorno_servicio(retorno_id, id);
