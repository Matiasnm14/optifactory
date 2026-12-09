package edu.upb.optifacotry.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class MonitoreoVistaController {
    @GetMapping({"/", "/monitoreo", "/monitoreo/"})
    public String monitoreo() {
        return "forward:/monitoreo/index.html";
    }
}
