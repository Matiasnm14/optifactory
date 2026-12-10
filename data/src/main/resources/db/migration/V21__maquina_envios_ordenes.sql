ALTER TABLE envios_ordenes
    ADD COLUMN maquina_id uuid,
    ADD CONSTRAINT fk_envios_ordenes_maquina_id FOREIGN KEY (maquina_id) REFERENCES maquinas (id);

CREATE INDEX idx_envios_ordenes_maquina_creacion
    ON envios_ordenes (maquina_id, creado_en DESC, id DESC)
    WHERE maquina_id IS NOT NULL;
