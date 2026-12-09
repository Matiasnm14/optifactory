package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface FuenteIntegracionRepository extends JpaRepository<FuenteIntegracion, UUID> {

    @Modifying
    @Query(value = """
            UPDATE fuentes_integracion
            SET ultima_comunicacion_valida = GREATEST(
                COALESCE(ultima_comunicacion_valida, :recibidoEn), :recibidoEn)
            WHERE id = :fuenteId
            """, nativeQuery = true)
    void registrarComunicacionValida(@Param("fuenteId") UUID fuenteId,
                                    @Param("recibidoEn") Instant recibidoEn);
}
