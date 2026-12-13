-- Las máquinas sin eventos conservan disponibilidad desconocida; no se infieren autorizaciones históricas.
CREATE TABLE historial_disponibilidad_retorno (
    id uuid PRIMARY KEY,
    orden bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    maquina_id uuid NOT NULL REFERENCES maquinas(id),
    evaluacion_id uuid NOT NULL REFERENCES retornos_servicio(id),
    evento text NOT NULL CHECK (evento IN ('EVALUACION_REGISTRADA', 'RETORNO_APROBADO', 'RETORNO_RECHAZADO')),
    estado text NOT NULL CHECK (estado IN ('DISPONIBLE', 'NO_DISPONIBLE')),
    motivo text NOT NULL,
    responsable_id uuid NOT NULL REFERENCES usuarios(id),
    ocurrido_en timestamptz NOT NULL,
    CONSTRAINT uq_disponibilidad_evento_evaluacion UNIQUE (evaluacion_id, evento),
    CONSTRAINT chk_disponibilidad_evento_estado CHECK (
        (estado = 'DISPONIBLE' AND evento = 'RETORNO_APROBADO' AND motivo = evento) OR
        (estado = 'NO_DISPONIBLE' AND (
            (evento IN ('EVALUACION_REGISTRADA', 'RETORNO_RECHAZADO') AND motivo = evento) OR
            (evento = 'RETORNO_APROBADO' AND motivo IN ('MAQUINA_INACTIVA', 'ESTADO_MAQUINA_DESCONOCIDO',
                'SUSPENSION_SEGURIDAD', 'PARADA', 'INTERVENCION', 'EVALUACION_PENDIENTE'))
        )))
);
CREATE INDEX idx_disponibilidad_maquina_orden ON historial_disponibilidad_retorno (maquina_id, orden DESC);
