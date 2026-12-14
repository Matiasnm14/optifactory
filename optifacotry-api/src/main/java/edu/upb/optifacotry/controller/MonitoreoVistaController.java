package edu.upb.optifacotry.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class MonitoreoVistaController {

    @GetMapping("/login")
    public String acceso() {
        return "forward:/acceso/index.html";
    }
    @GetMapping({"/", "/monitoreo", "/monitoreo/"})
    public String monitoreo() {
        return "forward:/monitoreo/index.html";
    }

    @GetMapping({"/alertas", "/alertas/"})
    public String alertas() {
        return "forward:/alertas/index.html";
    }

    @GetMapping({"/integracion", "/integracion/"})
    public String integracion() {
        return "forward:/integracion/index.html";
    }

    @GetMapping({"/integracion/ordenes", "/integracion/ordenes/"})
    public String ordenesSimuladas() {
        return "forward:/integracion/ordenes/index.html";
    }

    @GetMapping({"/ordenes-produccion", "/ordenes-produccion/"})
    public String ordenesProduccion() {
        return "forward:/ordenes-produccion/index.html";
    }

    @GetMapping({"/ordenes-produccion/{id:[0-9a-fA-F-]+}", "/ordenes-produccion/{id:[0-9a-fA-F-]+}/"})
    public String detalleOrdenProduccion() {
        return "forward:/ordenes-produccion/detalle.html";
    }
}
