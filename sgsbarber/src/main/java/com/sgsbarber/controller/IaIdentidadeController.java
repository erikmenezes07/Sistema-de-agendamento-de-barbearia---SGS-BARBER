package com.sgsbarber.controller;

import com.sgsbarber.model.UserModel;
import com.sgsbarber.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/ia")
public class IaIdentidadeController {

        private final UserRepository users;

        public IaIdentidadeController(UserRepository users) {
                this.users = users;
        }

        @GetMapping("/identidade")
        public ResponseEntity<?> identidade(HttpServletRequest request) {

                HttpSession sessao = request.getSession(false);

                if (sessao == null) {
                        return naoAutenticado();
        }

                Object id = sessao.getAttribute("SGS_USER_ID");

                if (!(id instanceof Long userId)) {
                        return naoAutenticado();
                }

                UserModel usuario = users.findById(userId).orElse(null);

                if (usuario == null || !Boolean.TRUE.equals(usuario.getActive())) {
                        return naoAutenticado();
                }

                if (!"client".equalsIgnoreCase(usuario.getRole())
                                || usuario.getClientId() == null) {
                        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                                        .body(Map.of(
                                                        "autenticado", true,
                                                        "mensagem", "Esta funcionalidade exige uma conta de cliente."
                                        ));
                }

                return ResponseEntity.ok(Map.of(
                                "autenticado", true,
                                "usuario", usuario.getName(),
                                "clientId", usuario.getClientId(),
                                "mensagem", "Cliente autenticado com sucesso."
                ));
        }

        private ResponseEntity<?> naoAutenticado() {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                                .body(Map.of(
                                                "autenticado", false,
                                                "mensagem", "Cliente não autenticado."
                                ));
    }
}