-- Los hash limitan el tamaño del índice. Las consultas comparan además la referencia completa.
CREATE INDEX idx_recepciones_referencia_compra
    ON recepciones (area_id, proveedor_id, md5(clave_referencia_recepcion(referencia_compra)));
CREATE INDEX idx_detalles_recepcion_referencia_linea
    ON detalles_recepcion (recepcion_id, md5(clave_referencia_recepcion(referencia_linea_compra)));
