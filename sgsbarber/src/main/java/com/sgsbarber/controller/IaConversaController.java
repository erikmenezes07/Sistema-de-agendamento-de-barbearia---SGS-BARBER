package com.sgsbarber.controller;

import com.sgsbarber.service.IaMemoriaService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ia")
public class IaConversaController {

    private final IaMemoriaService memoria;

    public IaConversaController(IaMemoriaService memoria) {
        this.memoria = memoria;
    }

        public record MensagemRequest(
            String sessaoId,
            String mensagem
        ) {}

    @PostMapping("/conversa")
    public IaMemoriaService.Resposta conversar(
            @RequestBody MensagemRequest body,
            HttpServletRequest request) {

        return memoria.conversar(
            body.sessaoId(),
            body.mensagem(),
            request
        );
    }
}