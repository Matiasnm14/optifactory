package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Alerta;
import edu.upb.optifacotry.repository.entity.EventoConexion;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.Parada;
import edu.upb.optifacotry.repository.repos.AlertaRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Component
class GeneracionAlerta {
    private final AlertaRepository alertas;
    private final MaquinaRepository maquinas;
    private final JsonMapper json;

    GeneracionAlerta(AlertaRepository alertas, MaquinaRepository maquinas, JsonMapper json) {
        this.alertas = alertas;
        this.maquinas = maquinas;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarParada(Parada parada) {
        generar(TipoAlerta.PARADA_MAQUINA, parada.getMaquina(), parada.getId(), parada.getInicio());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarPerdida(EventoConexion evento) {
        for (var maquina : maquinas.findByFuenteIdAndActivoTrue(evento.getFuente().getId())) {
            generar(TipoAlerta.PERDIDA_CONEXION, maquina, evento.getId(), evento.getOcurridoEn());
        }
    }

    private void generar(TipoAlerta tipo, Maquina maquina, UUID eventoId, Instant fecha) {
        var linea = maquina.getLinea();
        if (linea == null || linea.getArea() == null) {
            return;
        }
        var alerta = new Alerta();
        alerta.setArea(linea.getArea());
        alerta.setOrigen(tipo.name());
        alerta.setGravedad(tipo.gravedad);
        alerta.setEstado("ABIERTA");
        alerta.setCreadaEn(fecha);
        alerta.setMaquina(maquina);
        alerta.setLinea(linea);
        var detalle = json.createObjectNode().put("eventoId", eventoId.toString());
        String recurso = maquina.getNombre();
        if (recurso == null || recurso.isBlank()) {
            recurso = maquina.getCodigo();
        }
        detalle.put("recurso", recurso == null || recurso.isBlank() ? maquina.getId().toString() : recurso);
        alerta.setDetalle(detalle);
        alertas.save(alerta);
    }
}
