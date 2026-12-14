package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.RecursosOrdenResponseDto.Asignacion;
import edu.upb.optifacotry.repository.dto.response.RecursosOrdenResponseDto.Parada;
import edu.upb.optifacotry.repository.dto.response.RecursosOrdenResponseDto.Reserva;
import edu.upb.optifacotry.repository.repos.AsignacionPersonalRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Nulls;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class RecursosOrdenService {
    private final OrdenProduccionService ordenes;
    private final AsignacionPersonalRepository asignaciones;
    private final ReservaMaterialRepository reservas;
    private final ParadaRepository paradas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public RecursosOrdenService(OrdenProduccionService ordenes, AsignacionPersonalRepository asignaciones,
                               ReservaMaterialRepository reservas, ParadaRepository paradas,
                               PermisosService permisos, EntidadesJpa entidades) {
        this.ordenes = ordenes;
        this.asignaciones = asignaciones;
        this.reservas = reservas;
        this.paradas = paradas;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    public Page<Asignacion> asignaciones(UUID ordenId, Pageable solicitud) {
        ordenes.ordenVisible(ordenId);
        var filtro = AsignacionPersonalRepository.visibles(permisos.actorActual().areas()).and((raiz, consulta, cb) -> {
            if (consulta.getResultType() != Long.class) {
                raiz.fetch("persona", JoinType.LEFT);
                raiz.fetch("linea", JoinType.LEFT);
                raiz.fetch("operacionOrden", JoinType.LEFT).fetch("operacionProducto", JoinType.LEFT);
                consulta.orderBy(cb.desc(raiz.get("inicio"), Nulls.LAST), cb.asc(raiz.get("id")));
            }
            return cb.equal(raiz.get("operacionOrden").get("orden").get("id"), ordenId);
        });
        return paginar(asignaciones, filtro, solicitud).map(a -> {
            var operacion = a.getOperacionOrden();
            var catalogo = operacion.getOperacionProducto();
            return new Asignacion(a.getId(), a.getPersona() == null ? null : a.getPersona().getNombre(),
                    catalogo == null ? null : catalogo.getNombre(), operacion.getSecuencia(),
                    a.getLinea() == null ? null : a.getLinea().getNombre(), a.getInicio(), a.getFin());
        });
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    public Page<Reserva> reservas(UUID ordenId, Pageable solicitud) {
        ordenes.ordenVisible(ordenId);
        var filtro = ReservaMaterialRepository.visibles(permisos.actorActual().areas()).and((raiz, consulta, cb) -> {
            if (consulta.getResultType() != Long.class) {
                raiz.fetch("articulo", JoinType.LEFT);
                raiz.fetch("almacen", JoinType.LEFT);
                raiz.fetch("lote", JoinType.LEFT);
                var prioridad = cb.<Integer>selectCase()
                        .when(cb.equal(cb.upper(cb.trim(raiz.get("estado"))), "ACTIVA"), 0).otherwise(1);
                consulta.orderBy(cb.asc(prioridad), cb.asc(raiz.get("id")));
            }
            return cb.equal(raiz.get("orden").get("id"), ordenId);
        });
        return paginar(reservas, filtro, solicitud).map(r -> {
            var articulo = r.getArticulo();
            var lote = r.getLote();
            return new Reserva(r.getId(), articulo == null ? null : articulo.getNombre(),
                    articulo == null ? null : articulo.getCodigo(), articulo == null ? null : articulo.getUnidad(),
                    r.getAlmacen() == null ? null : r.getAlmacen().getNombre(), lote != null,
                    lote == null ? null : lote.getCodigo(), r.getCantidad(), r.getEstado());
        });
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    public Page<Parada> paradas(UUID ordenId, Pageable solicitud) {
        ordenes.ordenVisible(ordenId);
        var filtro = ParadaRepository.visibles(permisos.actorActual().areas()).and((raiz, consulta, cb) -> {
            if (consulta.getResultType() != Long.class) {
                raiz.fetch("maquina", JoinType.LEFT);
                raiz.fetch("linea", JoinType.LEFT);
                raiz.fetch("causa", JoinType.LEFT);
                consulta.orderBy(cb.desc(raiz.get("inicio"), Nulls.LAST), cb.asc(raiz.get("id")));
            }
            return cb.equal(raiz.get("orden").get("id"), ordenId);
        });
        return paginar(paradas, filtro, solicitud).map(p -> {
            var maquina = p.getMaquina();
            var inicio = p.getInicio();
            var fin = p.getFin();
            Long duracion = inicio == null || fin == null || fin.isBefore(inicio)
                    ? null : Duration.between(inicio, fin).getSeconds();
            return new Parada(p.getId(), entidades.id(maquina), maquina == null ? null : maquina.getNombre(),
                    maquina == null ? null : maquina.getCodigo(), p.getLinea() == null ? null : p.getLinea().getNombre(),
                    p.getCausa() == null ? null : p.getCausa().getNombre(), p.getDescripcion(), inicio, fin,
                    fin == null, duracion);
        });
    }

    private static <T> Page<T> paginar(JpaSpecificationExecutor<T> repositorio, Specification<T> filtro,
                                        Pageable solicitud) {
        var pagina = PageRequest.of(solicitud.getPageNumber(), Math.min(solicitud.getPageSize(), 100));
        if (pagina.getOffset() > Integer.MAX_VALUE) {
            return new PageImpl<>(List.of(), pagina, repositorio.count(filtro));
        }
        return repositorio.findAll(filtro, pagina);
    }
}
