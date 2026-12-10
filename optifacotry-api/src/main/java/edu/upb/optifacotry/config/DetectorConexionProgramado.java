package edu.upb.optifacotry.config;

import edu.upb.optifacotry.repository.repos.FuenteIntegracionRepository;
import edu.upb.optifacotry.service.ComunicacionFuenteService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "optifactory.integracion.monitor-activo", havingValue = "true", matchIfMissing = true)
public class DetectorConexionProgramado {
    private final FuenteIntegracionRepository fuentes;
    private final ComunicacionFuenteService comunicacion;

    public DetectorConexionProgramado(FuenteIntegracionRepository fuentes, ComunicacionFuenteService comunicacion) {
        this.fuentes = fuentes;
        this.comunicacion = comunicacion;
    }

    @Scheduled(initialDelayString = "${optifactory.integracion.revision-ms:10000}",
            fixedDelayString = "${optifactory.integracion.revision-ms:10000}")
    public void revisar() {
        for (var id : fuentes.fuentesConComunicacion()) {
            comunicacion.evaluar(id, Instant.now());
        }
    }
}
