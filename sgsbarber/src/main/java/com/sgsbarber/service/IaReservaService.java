package com.sgsbarber.service;

import com.sgsbarber.model.AppointmentModel;
import com.sgsbarber.model.ServiceModel;
import com.sgsbarber.model.UserModel;
import com.sgsbarber.repository.ServiceRepository;
import com.sgsbarber.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

@Service
public class IaReservaService {

    private final UserRepository users;
        private final ServiceRepository servicos;
    private final AppointmentService appointments;

    public IaReservaService(
            UserRepository users,
                        ServiceRepository servicos,
            AppointmentService appointments) {
        this.users = users;
                this.servicos = servicos;
        this.appointments = appointments;
    }

    public AppointmentModel reservar(
            HttpServletRequest request,
            Long barbeiroId,
            Long servicoId,
            LocalDate data,
            LocalTime horario) {

        HttpSession sessao = request.getSession(false);

        Object id = sessao == null
                ? null
                : sessao.getAttribute("SGS_USER_ID");

        if (!(id instanceof Long userId)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Faça login como cliente."
            );
        }

        UserModel usuario = users.findById(userId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "Usuário não encontrado."
                        ));

        if (!Boolean.TRUE.equals(usuario.getActive())
                || !"client".equalsIgnoreCase(usuario.getRole())
                || usuario.getClientId() == null) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Conta de cliente necessária."
            );
        }

        if (barbeiroId == null
                || servicoId == null
                || data == null
                || horario == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Dados incompletos."
            );
        }

        if (!data.atTime(horario).isAfter(
                LocalDateTime.now(
                        ZoneId.of("America/Recife")))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Horário deve ser futuro."
            );
        }

        ServiceModel servico = servicos.findById(servicoId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Serviço inexistente."
                        ));

        if (!Boolean.TRUE.equals(servico.getActive())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Serviço inativo."
            );
        }

        AppointmentModel reserva = new AppointmentModel();

        reserva.setClientId(usuario.getClientId());
        reserva.setBarberId(barbeiroId);
        reserva.setServiceId(servicoId);
        reserva.setDate(data);
        reserva.setStartTime(horario);
        reserva.setPrice(servico.getPrice());
        reserva.setFinalTotal(servico.getPrice());

        return appointments.create(reserva);
    }
}