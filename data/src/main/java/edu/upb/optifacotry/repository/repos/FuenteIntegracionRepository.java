package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FuenteIntegracionRepository extends JpaRepository<FuenteIntegracion, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FuenteIntegracion f where f.id = :id")
    Optional<FuenteIntegracion> bloquear(@Param("id") UUID id);

    @Query(value = "select extract(epoch from tiempo_maximo_silencio) from fuentes_integracion where id = :id", nativeQuery = true)
    BigDecimal silencioSegundos(@Param("id") UUID id);

    @Query("select f.id from FuenteIntegracion f where f.ultimaComunicacionValida is not null")
    List<UUID> fuentesConComunicacion();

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
