package com.sgsbarber.service;

import com.sgsbarber.dto.AvailabilityResponse;
import com.sgsbarber.model.BarberModel;
import com.sgsbarber.model.ServiceModel;
import com.sgsbarber.repository.BarberRepository;
import com.sgsbarber.repository.ServiceRepository;

import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class IaAgendamentoService {

    private final BarberRepository barbeiros;
    private final ServiceRepository servicos;
    private final AppointmentService agendamentos;

    private static final ZoneId FUSO =
            ZoneId.of("America/Recife");

    private static final Pattern DATA = Pattern.compile(
            "\\b(\\d{2}/\\d{2}/\\d{4}|\\d{4}-\\d{2}-\\d{2})\\b"
    );

    public IaAgendamentoService(
            BarberRepository barbeiros,
            ServiceRepository servicos,
            AppointmentService agendamentos) {

        this.barbeiros = barbeiros;
        this.servicos = servicos;
        this.agendamentos = agendamentos;
    }

    private String normalizar(String texto) {
        return Normalizer.normalize(
                texto.toLowerCase(),
                Normalizer.Form.NFD
        ).replaceAll("\\p{M}", "");
    }

    public Optional<String> consultar(String mensagem) {

        if (mensagem == null || mensagem.isBlank()) {
            return Optional.empty();
        }

        String texto = normalizar(mensagem);

        boolean perguntaHorario =
                texto.contains("horario")
                || texto.contains("disponib")
                || texto.contains("agenda")
                || texto.contains("horas livres");

        if (!perguntaHorario) {
            return Optional.empty();
        }

        Matcher matcher = DATA.matcher(texto);

        if (!matcher.find()) {
            return Optional.of(
                    "Claro! Para consultar os horários, "
                    + "informe uma data no formato DD/MM/AAAA. "
                    + "Exemplo: 10/11/2026."
            );
        }

        LocalDate data;

        try {
            String dataTexto = matcher.group(1);

            if (dataTexto.contains("/")) {
                data = LocalDate.parse(
                        dataTexto,
                        DateTimeFormatter.ofPattern(
                                "dd/MM/uuuu")
                                .withResolverStyle(
                                        java.time.format.ResolverStyle.STRICT)
                );
            } else {
                data = LocalDate.parse(dataTexto);
            }

        } catch (DateTimeParseException e) {
            return Optional.of(
                    "A data informada é inválida. "
                    + "Utilize DD/MM/AAAA."
            );
        }

        if (data.isBefore(LocalDate.now(FUSO))) {
            return Optional.of(
                    "Não é possível consultar horários "
                    + "de uma data que já passou."
            );
        }

        List<BarberModel> encontradosBarbeiros =
                barbeiros.findAll().stream()
                        .filter(b -> Boolean.TRUE.equals(
                                b.getActive()))
                        .filter(b -> b.getName() != null)
                        .filter(b -> texto.contains(
                                normalizar(b.getName())))
                        .toList();

        if (encontradosBarbeiros.isEmpty()) {
            return Optional.of(
                    "Qual barbeiro você prefere? "
                    + "Informe o nome do profissional "
                    + "para consultar a agenda."
            );
        }

        if (encontradosBarbeiros.size() > 1) {
            return Optional.of(
                    "Encontrei mais de um barbeiro "
                    + "na mensagem. Informe apenas um."
            );
        }

        BarberModel barbeiro = encontradosBarbeiros.get(0);

        List<ServiceModel> encontradosServicos =
                servicos.findAll().stream()
                        .filter(s -> Boolean.TRUE.equals(
                                s.getActive()))
                        .filter(s -> s.getName() != null)
                        .filter(s -> texto.contains(
                                normalizar(s.getName())))
                        .toList();

        if (encontradosServicos.isEmpty()) {
            return Optional.of(
                    "Qual serviço você deseja realizar "
                    + "com " + barbeiro.getName() + "? "
                    + "Informe o nome do serviço cadastrado."
            );
        }

        // Evita escolher um servico ambiguo.
        // Ex.: "corte" e "corte + barba".
        if (encontradosServicos.size() > 1) {
            return Optional.of(
                    "Encontrei mais de um serviço "
                    + "na mensagem. Informe apenas um "
                    + "serviço pelo nome completo."
            );
        }

        ServiceModel servico = encontradosServicos.get(0);

        AvailabilityResponse disponibilidade =
                agendamentos.availability(
                        barbeiro.getId(),
                        servico.getId(),
                        data
                );

        LocalTime agora = LocalTime.now(FUSO);
        boolean hoje = data.equals(LocalDate.now(FUSO));

        List<String> horarios = disponibilidade.slots()
                .stream()
                .filter(AvailabilityResponse.Slot::available)
                .map(AvailabilityResponse.Slot::time)
                .filter(h -> !hoje ||
                        LocalTime.parse(h).isAfter(agora))
                .toList();

        String dataFormatada = data.format(
                DateTimeFormatter.ofPattern("dd/MM/yyyy")
        );

        if (horarios.isEmpty()) {
            return Optional.of(
                    "Não encontrei horários disponíveis "
                    + "para " + servico.getName()
                    + " com " + barbeiro.getName()
                    + " no dia " + dataFormatada + ". "
                    + "Deseja consultar outra data?"
            );
        }

        return Optional.of(
                "Encontrei os seguintes horários disponíveis!\n\n"
                + "Barbeiro: " + barbeiro.getName() + "\n"
                + "Serviço: " + servico.getName() + "\n"
                + "Valor: R$ " + servico.getPrice() + "\n"
                + "Data: " + dataFormatada + "\n\n"
                + "Horários:\n"
                + String.join(" | ", horarios)
                + "\n\nQual horário você prefere?\n"
                + "A consulta não realiza a reserva."
        );
    }
}