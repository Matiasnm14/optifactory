-- El índice parcial de V17 cubre la raíz, pero la trazabilidad también recorre las hijas.
CREATE INDEX idx_porciones_lote_id ON porciones_lote (lote_id, id);
