package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.service.MaterialesOrdenService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class MaterialesOrdenController {
    private final MaterialesOrdenService service;

    public MaterialesOrdenController(MaterialesOrdenService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/ordenes-produccion/{id}/materiales")
    public List<MaterialesOrdenService.Material> materiales(@PathVariable UUID id) {
        return service.consultar(id);
    }
}
