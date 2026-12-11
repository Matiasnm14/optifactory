ALTER TABLE lotes ADD CONSTRAINT uq_lotes_id_articulo UNIQUE (id, articulo_id);

-- Conserva el legado y protege la relación de los movimientos nuevos.
ALTER TABLE movimientos_inventario
    ADD CONSTRAINT fk_movimiento_lote_articulo
        FOREIGN KEY (lote_id, articulo_id) REFERENCES lotes (id, articulo_id) NOT VALID;
