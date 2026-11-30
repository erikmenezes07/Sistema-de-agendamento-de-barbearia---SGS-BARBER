package com.sgsbarber.controller;

import com.sgsbarber.dto.AvailabilityResponse;
import com.sgsbarber.repository.BarberRepository;
import com.sgsbarber.repository.ServiceRepository;
import com.sgsbarber.service.AppointmentService;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

@RestController
@RequestMapping("/api/ia")
public class IaConsultaController {

    private final ServiceRepository services;
    private final BarberRepository barbers;
    private final AppointmentService appointments;

    public IaConsultaController(
            ServiceRepository services,
            BarberRepository barbers,
            AppointmentService appointments) {

        this.services = services;
        this.barbers = barbers;
        this.appointments = appointments;
    }

    public record Servico(
            Long id,
            String nome,
            BigDecimal preco,
            Integer duracaoMinutos) {}

    public record Barbeiro(
            Long id,
            String nome,
            String especialidade) {}

    public record Catalogo(
            List<Servico> servicos,
            List<Barbeiro> barbeiros) {}

    // CONSULTAR SERVICOS E BARBEIROS ATIVOS
    @GetMapping("/catalogo")
    public Catalogo catalogo() {

        List<Servico> servicos = services.findAll()
                .stream()
                .filter(s -> Boolean.TRUE.equals(s.getActive()))
                .map(s -> new Servico(
                        s.getId(),
                        s.getName(),
                        s.getPrice(),
                        s.getDuration()))
                .toList();

        List<Barbeiro> barbeiros = barbers.findAll()
                .stream()
                .filter(b -> Boolean.TRUE.equals(b.getActive()))
                .map(b -> new Barbeiro(
                        b.getId(),
                        b.getName(),
                        b.getSpecialty()))
                .toList();

        return new Catalogo(servicos, barbeiros);
    }

    // CONSULTAR HORARIOS DISPONIVEIS
    @GetMapping("/disponibilidade")
    public AvailabilityResponse disponibilidade(
            @RequestParam Long barberId,
            @RequestParam Long serviceId,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate date) {

        ZoneId fuso = ZoneId.of("America/Recife");
        LocalDate hoje = LocalDate.now(fuso);

        if (date.isBefore(hoje)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Nao e possivel consultar uma data passada");
        }

        if (barbers.findById(barberId)
                .filter(b -> Boolean.TRUE.equals(b.getActive()))
                .isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Barbeiro nao encontrado ou inativo");
        }

        if (services.findById(serviceId)
                .filter(s -> Boolean.TRUE.equals(s.getActive()))
                .isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Servico nao encontrado ou inativo");
        }

        AvailabilityResponse result =
                appointments.availability(barberId, serviceId, date);

        if (!date.equals(hoje)) {
            return result;
        }

        LocalTime agora = LocalTime.now(fuso);

        return new AvailabilityResponse(
                result.barberId(),
                result.serviceId(),
                result.date(),
                result.slots().stream()
                        .map(slot -> {

                            if (LocalTime.parse(slot.time()).isAfter(agora)) {
                                return slot;
                            }

                            return new AvailabilityResponse.Slot(
                                    slot.time(),
                                    false,
                                    "Horario ja passou");
                        })
                        .toList());
    }
}