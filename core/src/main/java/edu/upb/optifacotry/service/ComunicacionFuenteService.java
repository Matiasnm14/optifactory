package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConexionFuenteResponseDto;
import edu.upb.optifacotry.repository.entity.EventoConexion;
import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.repos.EventoConexionRepository;
import edu.upb.optifacotry.repository.repos.FuenteIntegracionRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class ComunicacionFuenteService {
    private final FuenteIntegracionRepository fuentes;
    private final EventoConexionRepository eventos;
    private final MaquinaRepository maquinas;
    private final PermisosService permisos;
    private final EntityManager entityManager;
    private final BigDecimal silencioPredeterminado;
    private final GeneracionAlerta alertas;

    public ComunicacionFuenteService(FuenteIntegracionRepository fuentes, EventoConexionRepository eventos,
            MaquinaRepository maquinas, PermisosService permisos, EntityManager entityManager, GeneracionAlerta alertas,
            @Value("${optifactory.monitoreo.vigencia-segundos:300}") long silencioPredeterminado) {
        if (silencioPredeterminado <= 0) {
            throw new IllegalArgumentException("El tiempo máximo sin comunicación debe ser positivo.");
        }
        this.fuentes = fuentes;
        this.eventos = eventos;
        this.maquinas = maquinas;
        this.permisos = permisos;
        this.entityManager = entityManager;
        this.alertas = alertas;
        this.silencioPredeterminado = BigDecimal.valueOf(silencioPredeterminado);
    }

    /** El bloqueo se conserva hasta que termina la transacción que guarda el mensaje. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant iniciarRecepcion(UUID fuenteId) {
        bloquear(fuenteId);
        return Instant.now();
    }

    /** Usa la hora obtenida por iniciarRecepcion dentro de la misma transacción. */
    @Transactional
    public void registrarValida(UUID fuenteId, Instant recibidoEn) {
        FuenteIntegracion fuente = bloquear(fuenteId);
        Instant anterior = fuente.getUltimaComunicacionValida();
        if (anterior != null && !recibidoEn.isAfter(anterior)) return;
        BigDecimal limite = limite(fuenteId);
        boolean huboSilencio = anterior != null && vencida(anterior, recibidoEn, limite);
        boolean perdidaRegistrada = "NO_ACTUALIZADA".equals(fuente.getEstado());
        if (huboSilencio && !perdidaRegistrada) {
            evento(fuente, "PERDIDA", instanteLimite(anterior, limite));
        }
        if (anterior != null && (huboSilencio || perdidaRegistrada)) {
            evento(fuente, "RECUPERACION", recibidoEn);
        }
        fuente.setUltimaComunicacionValida(recibidoEn);
        fuente.setEstado("ACTUALIZADA");
    }

    /** Registra la transición una sola vez, aun con revisiones concurrentes. */
    @Transactional
    public void evaluar(UUID fuenteId) {
        FuenteIntegracion fuente = bloquear(fuenteId);
        Instant ahora = Instant.now();
        Instant ultima = fuente.getUltimaComunicacionValida();
        if (ultima == null || "NO_ACTUALIZADA".equals(fuente.getEstado())) return;
        BigDecimal limite = limite(fuenteId);
        if (vencida(ultima, ahora, limite)) {
            fuente.setEstado("NO_ACTUALIZADA");
            evento(fuente, "PERDIDA", instanteLimite(ultima, limite));
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConexionFuenteResponseDto consultar(UUID maquinaId) {
        Maquina maquina = maquinas.findById(maquinaId)
                .orElseThrow(() -> new ResourceNotFoundException(maquinaId));
        AmbitoAreas.verificar(permisos.actorActual().areas(), () -> AmbitoAreas.presentes(
                maquina.getLinea() == null || maquina.getLinea().getArea() == null ? null
                        : maquina.getLinea().getArea().getId()));
        FuenteIntegracion fuente = maquina.getFuente();
        if (fuente == null) throw new ResourceNotFoundException(maquinaId);
        Instant ultima = fuente.getUltimaComunicacionValida();
        BigDecimal limite = limite(fuente.getId());
        String estado = ultima == null ? "SIN_DATOS"
                : vencida(ultima, Instant.now(), limite) ? "NO_ACTUALIZADA" : "ACTUALIZADA";
        return new ConexionFuenteResponseDto(fuente.getId(), fuente.getNombre(), estado,
                ultima, limite, eventos.findTop100ByFuenteIdOrderByOcurridoEnDescIdDesc(fuente.getId())
                .stream().map(e -> new ConexionFuenteResponseDto.Evento(e.getId(), e.getTipo(), e.getOcurridoEn()))
                .toList());
    }

    private FuenteIntegracion bloquear(UUID id) {
        FuenteIntegracion fuente = fuentes.bloquear(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));
        entityManager.refresh(fuente, LockModeType.PESSIMISTIC_WRITE);
        return fuente;
    }

    private BigDecimal limite(UUID id) {
        BigDecimal configurado = fuentes.silencioSegundos(id);
        return configurado != null && configurado.signum() > 0 ? configurado : silencioPredeterminado;
    }

    private boolean vencida(Instant ultima, Instant ahora, BigDecimal limite) {
        if (ultima.isAfter(ahora)) return false;
        Duration edad = Duration.between(ultima, ahora);
        BigDecimal segundos = BigDecimal.valueOf(edad.getSeconds())
                .add(BigDecimal.valueOf(edad.getNano(), 9));
        return segundos.compareTo(limite) > 0;
    }

    private Instant instanteLimite(Instant ultima, BigDecimal limite) {
        BigDecimal nanos = limite.movePointRight(9);
        BigDecimal[] partes = nanos.divideAndRemainder(BigDecimal.valueOf(1_000_000_000L));
        return ultima.plusSeconds(partes[0].longValueExact()).plusNanos(partes[1].longValueExact());
    }

    private void evento(FuenteIntegracion fuente, String tipo, Instant fecha) {
        EventoConexion evento = new EventoConexion();
        evento.setFuente(fuente);
        evento.setTipo(tipo);
        evento.setOcurridoEn(fecha);
        eventos.save(evento);
        if ("PERDIDA".equals(tipo)) {
            alertas.registrarPerdida(evento);
        }
    }
}
