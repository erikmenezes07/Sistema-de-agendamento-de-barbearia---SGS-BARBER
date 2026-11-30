package com.sgsbarber.config;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("render")
public class RenderDemoAccess {

    @GetMapping("/healthz")
    public String health() {
        return "ok";
    }
}