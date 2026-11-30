package com.sgsbarber.controller;

import com.sgsbarber.dto.IaChatRequest;
import com.sgsbarber.service.IaAgendamentoService;
import com.sgsbarber.service.OllamaService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/ia")
public class IaController {

    private final OllamaService ollamaService;
    private final IaAgendamentoService agendamentoService;

    public IaController(
            OllamaService ollamaService,
            IaAgendamentoService agendamentoService) {

        this.ollamaService = ollamaService;
        this.agendamentoService = agendamentoService;
    }

    @PostMapping("/chat")
    public ResponseEntity<Map<String, String>> chat(
            @RequestBody IaChatRequest request) {

        Optional<String> consulta =
            agendamentoService.consultar(
                request.mensagem());

        if (consulta.isPresent()) {
            return ResponseEntity.ok(
                Map.of("resposta", consulta.get())
            );
        }

        String resposta = ollamaService.conversar(
            request.mensagem()
        );

        return ResponseEntity.ok(
            Map.of("resposta", resposta)
        );
    }
}