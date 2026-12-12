ALTER TABLE alertas
    DROP CONSTRAINT fk_alertas_maquina_id,
    DROP CONSTRAINT fk_alertas_linea_id,
    ADD CONSTRAINT fk_alertas_maquina_id FOREIGN KEY (maquina_id) REFERENCES maquinas (id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_alertas_linea_id FOREIGN KEY (linea_id) REFERENCES lineas (id) ON DELETE SET NULL;
