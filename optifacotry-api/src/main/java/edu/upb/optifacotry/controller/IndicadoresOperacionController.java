package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto;
import edu.upb.optifacotry.service.IndicadoresOperacionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/indicadores-operacion")
public class IndicadoresOperacionController {
    private final IndicadoresOperacionService service;

    public IndicadoresOperacionController(IndicadoresOperacionService service) {
        this.service = service;
    }

    @GetMapping
    public IndicadoresOperacionResponseDto consultar(@RequestParam UUID lineaId, @RequestParam Instant desde,
                                                     @RequestParam Instant hasta) {
        return service.consultar(lineaId, desde, hasta);
    }
}
