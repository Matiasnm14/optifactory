-- Las versiones antiguas se ordenan por su fecha de registro; ante empates o fechas
-- ausentes el desempate es técnico y no reconstruye una cronología desconocida.
CREATE SEQUENCE estimaciones_reparacion_revision_seq;
ALTER TABLE estimaciones_reparacion ADD COLUMN revision bigint;
WITH orden AS (
    SELECT id, row_number() OVER (ORDER BY registrada_en ASC NULLS FIRST, id ASC) AS revision
    FROM estimaciones_reparacion
)
UPDATE estimaciones_reparacion e SET revision = orden.revision FROM orden WHERE e.id = orden.id;
SELECT setval('estimaciones_reparacion_revision_seq', COALESCE((SELECT max(revision) FROM estimaciones_reparacion), 0) + 1, false);
ALTER TABLE estimaciones_reparacion ALTER COLUMN revision SET DEFAULT nextval('estimaciones_reparacion_revision_seq');
ALTER SEQUENCE estimaciones_reparacion_revision_seq OWNED BY estimaciones_reparacion.revision;
ALTER TABLE estimaciones_reparacion ALTER COLUMN revision SET NOT NULL;
ALTER TABLE estimaciones_reparacion ADD CONSTRAINT uq_estimaciones_reparacion_revision UNIQUE (revision);
ALTER TABLE estimaciones_reparacion ADD CONSTRAINT chk_estimaciones_reparacion_datos
    CHECK (intervencion_id IS NOT NULL AND finalizacion_estimada IS NOT NULL AND autor_id IS NOT NULL AND registrada_en IS NOT NULL) NOT VALID;
CREATE INDEX idx_estimaciones_reparacion_intervencion_revision ON estimaciones_reparacion (intervencion_id, revision DESC);
