package com.sgsbarber.service;

import com.sgsbarber.dto.AvailabilityResponse;
import com.sgsbarber.model.AppointmentModel;
import com.sgsbarber.model.BarberModel;
import com.sgsbarber.model.ServiceModel;
import com.sgsbarber.repository.BarberRepository;
import com.sgsbarber.repository.ServiceRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class IaMemoriaService {
    private static final ZoneId FUSO = ZoneId.of("America/Recife");
    private static final DateTimeFormatter DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern DATA_TEXTO = Pattern.compile(
            "\\b(\\d{2}/\\d{2}(?:/\\d{4})?|\\d{4}-\\d{2}-\\d{2})\\b");
    private static final Pattern HORA_TEXTO = Pattern.compile(
            "(?<!\\d)([01]?\\d|2[0-3])(?:[:h]([0-5]\\d)|h)(?!\\d)");

    private final BarberRepository barbeiros;
    private final ServiceRepository servicos;
    private final IaAgendamentoService agenda;
    private final AppointmentService agendamentos;
    private final IaReservaService reservas;
    private final IaInterpretacaoService interpretador;
    private final Map<String, Sessao> sessoes = new ConcurrentHashMap<>();

    private static class Sessao {
        Long servicoId;
        Long barbeiroId;
        LocalDate data;
        LocalTime horario;
        String periodo;
        boolean aguardandoConfirmacao;
        Long donoUsuarioId;
        Long agendamentoCriadoId;
        long ultimaAtividade = System.currentTimeMillis();
    }

    public record Resposta(String sessaoId, String resposta) {}

    public IaMemoriaService(BarberRepository barbeiros, ServiceRepository servicos,
                           IaAgendamentoService agenda, AppointmentService agendamentos,
                           IaReservaService reservas, IaInterpretacaoService interpretador) {
        this.barbeiros = barbeiros;
        this.servicos = servicos;
        this.agenda = agenda;
        this.agendamentos = agendamentos;
        this.reservas = reservas;
        this.interpretador = interpretador;
    }

    public Resposta conversar(String sessaoId, String mensagem, HttpServletRequest request) {
        String id = sessaoId == null || sessaoId.isBlank() ? UUID.randomUUID().toString() : sessaoId;
        if (mensagem == null || mensagem.isBlank())
            return new Resposta(id, "Pode me contar como posso ajudar? 😊");
        if (mensagem.length() > 700)
            return new Resposta(id, "Pode enviar uma mensagem mais curta, por favor? 😊");

        HttpSession httpSessao = request.getSession(false);
        Object user = httpSessao == null ? null : httpSessao.getAttribute("SGS_USER_ID");
        if (!(user instanceof Long clienteLogado))
            return new Resposta(id, "Olá! 😊 Faça login como cliente para conversar e agendar com segurança.");

        long agora = System.currentTimeMillis();
        sessoes.entrySet().removeIf(e -> agora - e.getValue().ultimaAtividade > 30 * 60 * 1000L);
        Sessao sessao = sessoes.computeIfAbsent(id, k -> new Sessao());
        synchronized (sessao) {
            sessao.ultimaAtividade = agora;
            if (sessao.donoUsuarioId == null) sessao.donoUsuarioId = clienteLogado;
            if (!clienteLogado.equals(sessao.donoUsuarioId))
                return new Resposta(id, "Esta conversa pertence a outra conta. Inicie uma nova conversa.");

            String texto = normalizar(mensagem).replaceAll("[!?.,;]+$", "").trim();
            texto = texto.replaceAll("\\bhj\\b", "hoje").replaceAll("\\bqnd\\b", "quando");
            // Conversa social e comandos explícitos não precisam de banco nem de Ollama.
            String social = respostaSocial(texto);
            if (social != null) return new Resposta(id, social);
            if (List.of("reiniciar conversa", "recomecar", "cancelar conversa").contains(texto)) {
                limpar(sessao);
                sessao.agendamentoCriadoId = null;
                return new Resposta(id, "Combinado! Vamos recomeçar. Como posso ajudar? 😊");
            }
            if (texto.matches(".*\\b(?:cancelar|desmarcar|cancele|desmarque)\\b.*")
                    && !texto.equals("cancelar")) {
                return new Resposta(id, "Para cancelar um agendamento já registrado, acesse seus agendamentos. Nenhuma reserva foi alterada por esta mensagem.");
            }

            List<ServiceModel> ativos = servicosAtivos();
            List<BarberModel> profissionais = barbeirosAtivos();
            var interpretacao = interpretarLocal(texto, ativos, profissionais, sessao);
            if (interpretacao == null) {
                interpretacao = interpretador.interpretar(mensagem,
                    ativos.stream().map(s -> new IaInterpretacaoService.Opcao(s.getId(), s.getName())).toList(),
                    profissionais.stream().map(b -> new IaInterpretacaoService.Opcao(b.getId(), b.getName())).toList(),
                    contexto(sessao));
            }
            String intencao = interpretacao == null || interpretacao.intencao() == null
                    ? "OUTRO" : interpretacao.intencao();

            if (texto.equals("reiniciar conversa") || texto.equals("recomecar")
                    || texto.equals("cancelar conversa")) {
                limpar(sessao);
                sessao.agendamentoCriadoId = null;
                return new Resposta(id, "Combinado! 😊 Vamos começar de novo. Qual serviço deseja realizar?");
            }

            // Nunca permite que uma interpretação da IA confirme a reserva sozinha.
            // Somente estas mensagens explícitas confirmam, quando já existe resumo pendente.
            boolean simExplicito = texto.equals("sim") || texto.equals("confirmar")
                    || texto.equals("confirmo") || texto.equals("pode confirmar");
            boolean naoExplicito = texto.equals("nao") || texto.equals("cancelar")
                    || texto.equals("nao confirmar");

            if (sessao.aguardandoConfirmacao) {
                if (simExplicito) {
                    try {
                        // Revalida a disponibilidade imediatamente antes da gravação.
                        if (!horarioDisponivel(sessao, sessao.horario)) {
                            sessao.aguardandoConfirmacao = false;
                            sessao.horario = null;
                            return new Resposta(id, "Esse horário deixou de estar disponível. Escolha outro, por favor.");
                        }
                        AppointmentModel criado = reservas.reservar(request, sessao.barbeiroId,
                                sessao.servicoId, sessao.data, sessao.horario);
                        sessao.agendamentoCriadoId = criado.getId();
                        limpar(sessao);
                        return new Resposta(id, "Agendamento realizado com sucesso! 🎉\nNúmero: "
                                + criado.getId() + "\nAté breve na SGS-BARBER! 💈");
                    } catch (ResponseStatusException ex) {
                        return new Resposta(id, "Não consegui concluir a reserva: " + ex.getReason()
                                + ". Confira os dados e tente novamente.");
                    } catch (Exception ex) {
                        return new Resposta(id, "Não consegui confirmar a gravação. Confira seus agendamentos antes de tentar novamente.");
                    }
                }
                if (naoExplicito) {
                    sessao.aguardandoConfirmacao = false;
                    sessao.horario = null;
                    return new Resposta(id, "Tudo bem! Nenhuma reserva foi criada. 😊 Quer escolher outro horário?");
                }
                boolean alteracao = intencao.startsWith("ALTERAR_") || texto.contains("na verdade")
                        || texto.contains("mudar") || texto.contains("trocar")
                        || texto.contains("outro dia") || texto.contains("outro horario");
                if (!alteracao) {
                    return new Resposta(id, "Sua reserva ainda não foi confirmada. 😊\n"
                            + resumo(sessao) + "\n\nResponda 'sim' para confirmar, 'não' para desistir ou diga o que quer alterar.");
                }
                sessao.aguardandoConfirmacao = false;
                sessao.horario = null;
                // Ao editar, a confirmação anterior é invalidada.
            }

            if (sessao.agendamentoCriadoId != null && simExplicito)
                return new Resposta(id, "O agendamento número " + sessao.agendamentoCriadoId
                        + " já foi registrado. Não criei outro. 😊");

            // O nome de um servico informado pelo cliente prevalece sobre a classificacao da IA.
            // Ex.: "platinado" nao deve ser tratado como "CONSULTAR_SERVICOS".
            ServiceModel servicoMencionado = identificarServico(texto, ativos);
            if (servicoMencionado == null && interpretacao != null)
                servicoMencionado = servicoPorId(interpretacao.servicoId(), ativos);

            if (intencao.equals("SAUDACAO") || saudacaoSimples(texto)) {
                return new Resposta(id, "Opa! 😄 Bem-vindo à SGS-BARBER. Como posso ajudar?");
            }
            if (servicoMencionado == null && (intencao.equals("CONSULTAR_SERVICOS")
                    || texto.contains("quais servicos") || texto.contains("ver servicos")
                    || texto.contains("cardapio")))
                return new Resposta(id, catalogo(ativos) + "\n\nQual deles você quer fazer?");
            if (intencao.equals("CONSULTAR_BARBEIROS") || perguntaBarbeiros(texto))
                return new Resposta(id, listaBarbeiros(profissionais));
            if (intencao.equals("CONSULTAR_PRECO") || perguntaPreco(texto)) {
                ServiceModel consultado = identificarServico(texto, ativos);
                if (consultado == null && interpretacao != null)
                    consultado = servicoPorId(interpretacao.servicoId(), ativos);
                if (consultado == null && texto.matches("quanto custa|qnt custa|qt custa|qto custa|preco|valor|quanto e|qual o valor")) consultado = servicoPorId(sessao.servicoId, ativos);
                if (consultado != null)
                    return new Resposta(id, "O serviço " + consultado.getName() + " custa R$ "
                            + consultado.getPrice() + ". 😊 Quer agendar?");
                return new Resposta(id, "Qual serviço você quer consultar? 😊\n" + catalogo(ativos));
            }

            if (intencao.equals("OUTRO") || intencao.equals("CONFIRMAR") || intencao.equals("RECUSAR")) {
                return new Resposta(id, simExplicito
                        ? "Ainda não há uma reserva aguardando confirmação. Quer escolher um horário?"
                        : "Não entendi bem o que você quis dizer. 😊 Pode explicar melhor? Posso ajudar com preços, serviços, barbeiros e agendamentos.");
            }

            if (intencao.equals("ALTERAR_SERVICO")) {
                sessao.servicoId = null;
                sessao.horario = null;
            }
            if (intencao.equals("ALTERAR_BARBEIRO")) {
                sessao.barbeiroId = null;
                sessao.horario = null;
            }
            if (intencao.equals("ALTERAR_DATA")) {
                sessao.data = null;
                sessao.horario = null;
            }
            if (intencao.equals("ALTERAR_HORARIO")) sessao.horario = null;

            ServiceModel identificado = servicoMencionado;
            if (identificado != null && !identificado.getId().equals(sessao.servicoId)) {
                sessao.servicoId = identificado.getId();
                sessao.horario = null;
            }

            BarberModel identificadoBarbeiro = identificarBarbeiro(texto, profissionais);
            if (identificadoBarbeiro == null && interpretacao != null)
                identificadoBarbeiro = barbeiroPorId(interpretacao.barbeiroId(), profissionais);
            if (identificadoBarbeiro != null && !identificadoBarbeiro.getId().equals(sessao.barbeiroId)) {
                sessao.barbeiroId = identificadoBarbeiro.getId();
                sessao.horario = null;
            }

            LocalDate novaData = extrairData(texto, interpretacao);
            if (novaData != null) {
                if (novaData.isBefore(LocalDate.now(FUSO)))
                    return new Resposta(id, "Essa data já passou. 😊 Qual dia futuro você prefere?");
                if (!novaData.equals(sessao.data)) sessao.horario = null;
                sessao.data = novaData;
            }
            if (interpretacao != null && interpretacao.periodo() != null)
                sessao.periodo = interpretacao.periodo();
            else if (texto.contains("tarde")) sessao.periodo = "TARDE";
            else if (texto.contains("manha")) sessao.periodo = "MANHA";
            else if (texto.contains("noite")) sessao.periodo = "NOITE";

            if (sessao.servicoId == null) {
                if (intencao.equals("OUTRO") && identificado == null && !pedidoAgendamento(texto))
                    return new Resposta(id, "Posso ajudar com os serviços e agendamentos da barbearia. 😊 Quer ver as opções?");
                BarberModel preferido = barbeiroPorId(sessao.barbeiroId, profissionais);
                return new Resposta(id, (preferido == null ? "Claro! 💈 " : "Claro! 💈 Vamos agendar com " + preferido.getName() + ".\n\n")
                        + catalogo(ativos) + "\n\nQual serviço deseja realizar?");
            }
            ServiceModel escolhido = servicoPorId(sessao.servicoId, ativos);
            if (escolhido == null) {
                sessao.servicoId = null;
                return new Resposta(id, "Esse serviço não está ativo. Quer escolher outro?");
            }
            if (sessao.barbeiroId == null) {
                if (intencao.equals("CONSULTAR_HORARIOS") || texto.contains("disponibilidade"))
                    return new Resposta(id, "Para consultar horários reais, preciso saber o barbeiro. 😊\n" + listaBarbeiros(profissionais));
                return new Resposta(id, "Boa escolha! " + escolhido.getName() + " custa R$ "
                        + escolhido.getPrice() + ". 💈\n" + listaBarbeiros(profissionais));
            }
            BarberModel profissional = barbeiroPorId(sessao.barbeiroId, profissionais);
            if (profissional == null) {
                sessao.barbeiroId = null;
                return new Resposta(id, "Esse barbeiro não está ativo. " + listaBarbeiros(profissionais));
            }
            if (sessao.data == null)
                return new Resposta(id, "Fechado! 😊 " + escolhido.getName() + " com "
                        + profissional.getName() + ". Para qual dia você quer agendar? Pode dizer 'amanhã' ou informar uma data no formato dia/mês/ano.");

            LocalTime horaPedida = extrairHorario(texto, interpretacao);
            if (horaPedida != null) {
                if (!horarioDisponivel(sessao, horaPedida))
                    return new Resposta(id, "Esse horário não está disponível. 😊\n" + horariosDisponiveis(sessao));
                sessao.horario = horaPedida;
                sessao.aguardandoConfirmacao = true;
                return new Resposta(id, "Estamos quase lá! 😊 Confira:\n\n" + resumo(sessao)
                        + "\n\nDeseja confirmar? Responda 'sim' ou 'não'. A reserva só será criada após o 'sim'.");
            }
            return new Resposta(id, horariosDisponiveis(sessao));
        }
    }

    private String respostaSocial(String t) {
        if (saudacaoSimples(t) || t.matches("(?:e ai|eae|iai|fala|fala meu parceiro|tudo bem|oi tudo bem|ola tudo bem|beleza|bom dia tudo bem|boa tarde tudo bem|boa noite tudo bem)"))
            return "Olá! 😄 Tudo bem? Sou a SGS AI. Como posso ajudar você hoje?";
        if (t.matches("(?:obrigad[oa]|muito obrigad[oa]|vlw|valeu|show|top|tmj|agradecido)(?: mesmo)?"))
            return "Por nada! 😊 Estou à disposição se precisar de algo mais.";
        if (t.matches("(?:quem e voce|quem e vc|qual seu nome|o que voce faz|o que vc faz|ajuda)"))
            return "Sou a SGS AI, assistente virtual da SGS-BARBER! 💈 Posso informar serviços, preços, profissionais e ajudar a agendar um horário.";
        if (t.matches("(?:tchau|ate mais|ate logo|falou|flw)"))
            return "Até mais! Esperamos você na SGS-BARBER. 💈";
        if (t.matches("(?:k{2,}|(?:ha){2,}|(?:rs){2,})"))
            return "😄 Estou por aqui se precisar de ajuda!";
        return null;
    }

    private IaInterpretacaoService.Interpretacao interpretarLocal(String t, List<ServiceModel> ativos,
            List<BarberModel> profissionais, Sessao sessao) {
        ServiceModel servico = identificarServico(t, ativos);
        BarberModel barbeiro = identificarBarbeiro(t, profissionais);
        LocalDate data = extrairData(t, null);
        LocalTime hora = extrairHorario(t, null);
        String periodo = contem(t, "manha") ? "MANHA" : contem(t, "tarde") ? "TARDE" : contem(t, "noite") ? "NOITE" : null;
        String intencao = null;
        if (List.of("sim", "confirmar", "confirmo", "pode confirmar").contains(t)) intencao = "CONFIRMAR";
        else if (List.of("nao", "cancelar", "nao confirmar").contains(t)) intencao = "RECUSAR";
        else if (perguntaPreco(t) || t.matches("(?:qnt|qt|quanto|qto) custa(?: .*)?") || t.matches("(?:valor|preco|quanto e)(?: .*)?")) intencao = "CONSULTAR_PRECO";
        else if (perguntaBarbeiros(t) || t.matches("barbeiros|profissionais")) intencao = "CONSULTAR_BARBEIROS";
        else if (t.matches("servicos|catalogo|cardapio|quais servicos(?: .*)?|ver servicos")) intencao = "CONSULTAR_SERVICOS";
        else if (t.matches("(?:mudar|trocar|alterar) (?:o )?horario|outro horario")) intencao = "ALTERAR_HORARIO";
        else if (t.matches("(?:mudar|trocar|alterar) (?:a )?data|outro dia")) intencao = "ALTERAR_DATA";
        else if (t.matches("(?:mudar|trocar|alterar) (?:o )?barbeiro|outro barbeiro")) intencao = "ALTERAR_BARBEIRO";
        else if (t.matches("(?:mudar|trocar|alterar) (?:o )?servico|outro servico")) intencao = "ALTERAR_SERVICO";
        else if (t.matches(".*(?:\\bhorarios?\\b|\\bdisponibilidade\\b|\\btem vaga\\b|\\bhorario livre\\b).*")
                && !t.matches(".*\\b(?:cancelar|desmarcar)\\b.*")) intencao = "CONSULTAR_HORARIOS";
        else if (t.matches(".*\\b(?:agendar|marcar|marca|agende|agendamento|cortar)\\b.*")
                && !t.matches(".*\\b(?:nao|cancelar|desmarcar|cancele|desmarque)\\b.*")) intencao = "AGENDAR";
        else if ((sessao.servicoId != null || sessao.barbeiroId != null || sessao.data != null)
                && (data != null || hora != null || periodo != null || servico != null || barbeiro != null)
                && !t.matches(".*\\b(?:nao|cancelar|desmarcar)\\b.*")) intencao = "AGENDAR";
        else if (t.matches("(?:amanha|hoje|depois de amanha|[0-9]{2}/[0-9]{2}(?:/[0-9]{4})?|[0-9]{4}-[0-9]{2}-[0-9]{2}|(?:de |a )?(?:manha|tarde|noite))") ||
                (hora != null && sessao.data != null && t.matches("(?:as |quero |pode ser )?[0-9]{1,2}(?:[:h][0-9]{2}|h)?"))) intencao = "AGENDAR";
        else if (servico != null && (t.equals(normalizar(servico.getName())) || t.matches("cabelo|corte|barba|sobrancelha|sombrancelha|platinado|luzes|relaxamento"))) intencao = "AGENDAR";
        else if (barbeiro != null && (t.equals(normalizar(barbeiro.getName())) || t.equals(normalizar(barbeiro.getName()).split(" ")[0]))) intencao = "AGENDAR";
        if (intencao == null) return null;
        return new IaInterpretacaoService.Interpretacao(intencao,
                servico == null ? null : servico.getId(), barbeiro == null ? null : barbeiro.getId(),
                data == null ? null : data.toString(), hora == null ? null : hora.toString(), periodo, null);
    }

    private String contexto(Sessao s) {
        return "servicoId=" + s.servicoId + "; barbeiroId=" + s.barbeiroId
                + "; data=" + s.data + "; horario=" + s.horario
                + "; periodo=" + s.periodo + "; aguardandoConfirmacao=" + s.aguardandoConfirmacao;
    }

    private String normalizar(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s.toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("\\s+", " ").trim();
    }

    private boolean contem(String texto, String palavra) {
        return Pattern.compile("(?<![a-z0-9])" + Pattern.quote(palavra) + "(?![a-z0-9])")
                .matcher(texto).find();
    }

    private boolean saudacaoSimples(String t) {
        return List.of("oi", "ola", "opa", "eai", "salve", "boa pai", "bom dia", "boa tarde", "boa noite")
                .contains(t);
    }

    private boolean pedidoAgendamento(String t) {
        return t.contains("agendar") || t.contains("marcar") || t.contains("cortar")
                || t.contains("fazer") || t.contains("quero") || t.contains("horario");
    }

    private boolean perguntaPreco(String t) {
        return t.contains("quanto custa") || t.contains("qual o valor") || t.contains("preco");
    }

    private boolean perguntaBarbeiros(String t) {
        return t.contains("quais barbeiros") || t.contains("quem atende")
                || t.contains("quem tem ai") || t.contains("quais profissionais")
                || t.contains("quem esta disponivel") || t.contains("ver barbeiros");
    }

    private List<ServiceModel> servicosAtivos() {
        return servicos.findAll().stream().filter(s -> Boolean.TRUE.equals(s.getActive()))
                .filter(s -> s.getName() != null).toList();
    }

    private List<BarberModel> barbeirosAtivos() {
        return barbeiros.findAll().stream().filter(b -> Boolean.TRUE.equals(b.getActive()))
                .filter(b -> b.getName() != null).toList();
    }

    private String catalogo(List<ServiceModel> lista) {
        if (lista.isEmpty()) return "Não encontrei serviços ativos no momento.";
        return "Serviços disponíveis:\n\n" + lista.stream()
                .map(s -> "• " + s.getName() + " — R$ " + s.getPrice())
                .collect(Collectors.joining("\n"));
    }

    private String listaBarbeiros(List<BarberModel> lista) {
        if (lista.isEmpty()) return "Não encontrei barbeiros ativos no momento.";
        return "Nossos barbeiros são:\n" + lista.stream()
                .map(b -> "• " + b.getName()).collect(Collectors.joining("\n"))
                + "\n\nQual você prefere? Para saber quem tem horários livres, informe também a data.";
    }

    private ServiceModel servicoPorId(Long id, List<ServiceModel> lista) {
        if (id == null) return null;
        return lista.stream().filter(s -> id.equals(s.getId())).findFirst().orElse(null);
    }

    private BarberModel barbeiroPorId(Long id, List<BarberModel> lista) {
        if (id == null) return null;
        return lista.stream().filter(b -> id.equals(b.getId())).findFirst().orElse(null);
    }

    private ServiceModel identificarServico(String texto, List<ServiceModel> lista) {
        // Nome completo prevalece: 'Corte + Barba' não pode virar apenas 'Barba'.
        List<ServiceModel> exatos = lista.stream()
                .filter(s -> !normalizar(s.getName()).isBlank())
                .filter(s -> texto.contains(normalizar(s.getName())))
                .sorted(Comparator.comparingInt((ServiceModel s) -> s.getName().length()).reversed())
                .toList();
        if (!exatos.isEmpty()) return exatos.get(0);
        String termo = null;
        if (texto.contains("sobrancelha") || texto.contains("sombrancelha")) termo = "sobrancelha";
        else if (texto.contains("barba") || texto.contains("barbear")) termo = "barba";
        else if (texto.contains("cabelo") || texto.contains("cortar") || contem(texto, "corte")) termo = "corte de cabelo";
        else if (texto.contains("platin")) termo = "platinado";
        else if (texto.contains("relaxamento")) termo = "relaxamento";
        else if (texto.contains("luzes")) termo = "luzes";
        else if (texto.contains("pigment")) termo = "pigmentacao";
        else if (texto.contains("limpeza de pele")) termo = "limpeza de pele";
        if (termo == null) return null;
        String termoFinal = termo;
        List<ServiceModel> encontrados = lista.stream()
                .filter(s -> normalizar(s.getName()).equals(termoFinal)).toList();
        if (encontrados.size() == 1) return encontrados.get(0);
        if (!encontrados.isEmpty()) return null; // Não escolhe IDs duplicados.
        encontrados = lista.stream().filter(s -> normalizar(s.getName()).contains(termoFinal)).toList();
        return encontrados.size() == 1 ? encontrados.get(0) : null;
    }

    private BarberModel identificarBarbeiro(String texto, List<BarberModel> lista) {
        List<BarberModel> encontrados = lista.stream().filter(b -> {
            String nome = normalizar(b.getName());
            String primeiro = nome.split("\\s+")[0];
            return texto.contains(nome) || contem(texto, primeiro);
        }).toList();
        return encontrados.size() == 1 ? encontrados.get(0) : null;
    }

    private LocalDate extrairData(String texto, IaInterpretacaoService.Interpretacao ia) {
        LocalDate hoje = LocalDate.now(FUSO);
        if (texto.contains("depois de amanha")) return hoje.plusDays(2);
        if (contem(texto, "amanha")) return hoje.plusDays(1);
        if (contem(texto, "hoje")) return hoje;
        Matcher m = DATA_TEXTO.matcher(texto);
        if (m.find()) {
            try {
                String v = m.group(1);
                if (v.contains("-")) return LocalDate.parse(v);
                String[] p = v.split("/");
                int ano = p.length == 3 ? Integer.parseInt(p[2]) : hoje.getYear();
                LocalDate d = LocalDate.of(ano, Integer.parseInt(p[1]), Integer.parseInt(p[0]));
                return p.length == 2 && d.isBefore(hoje) ? d.plusYears(1) : d;
            } catch (Exception ignored) { return null; }
        }
        if (ia != null && ia.data() != null) {
            try { return LocalDate.parse(ia.data()); }
            catch (Exception ignored) { return null; }
        }
        return null;
    }

    private LocalTime extrairHorario(String texto, IaInterpretacaoService.Interpretacao ia) {
        Matcher m = HORA_TEXTO.matcher(texto);
        if (m.find()) {
            try { return LocalTime.of(Integer.parseInt(m.group(1)),
                    m.group(2) == null ? 0 : Integer.parseInt(m.group(2))); }
            catch (Exception ignored) { return null; }
        }
        if (texto.matches("(?:as |quero |pode ser )?\\d{1,2}")) {
            try {
                String digitos = texto.replaceAll("\\D", "");
                return LocalTime.of(Integer.parseInt(digitos), 0);
            } catch (Exception ignored) { return null; }
        }
        if (ia != null && ia.horario() != null) {
            try { return LocalTime.parse(ia.horario()); }
            catch (Exception ignored) { return null; }
        }
        return null;
    }

    private boolean horarioDisponivel(Sessao s, LocalTime hora) {
        if (hora == null || s.servicoId == null || s.barbeiroId == null || s.data == null) return false;
        if (!s.data.atTime(hora).isAfter(LocalDateTime.now(FUSO))) return false;
        try {
            AvailabilityResponse r = agendamentos.availability(s.barbeiroId, s.servicoId, s.data);
            return r.slots() != null && r.slots().stream()
                    .anyMatch(slot -> slot.available() && hora.format(HORA).equals(slot.time()));
        } catch (Exception ex) { return false; }
    }

    private String horariosDisponiveis(Sessao s) {
        try {
            AvailabilityResponse r = agendamentos.availability(s.barbeiroId, s.servicoId, s.data);
            List<String> livres = new ArrayList<>();
            if (r.slots() != null) {
                for (var slot : r.slots()) {
                    if (!slot.available()) continue;
                    try {
                        LocalTime h = LocalTime.parse(slot.time());
                        if (!s.data.atTime(h).isAfter(LocalDateTime.now(FUSO))) continue;
                        if ("MANHA".equals(s.periodo) && h.getHour() >= 12) continue;
                        if ("TARDE".equals(s.periodo) && (h.getHour() < 12 || h.getHour() >= 18)) continue;
                        if ("NOITE".equals(s.periodo) && h.getHour() < 18) continue;
                        livres.add(h.format(HORA));
                    } catch (Exception ignored) { }
                }
            }
            if (livres.isEmpty()) return "Não encontrei horários livres "
                    + (s.periodo == null ? "" : "nesse período ")
                    + "para " + s.data.format(DATA_BR) + ". Quer tentar outro dia ou período?";
            return "Encontrei estes horários livres em " + s.data.format(DATA_BR) + ":\n\n"
                    + String.join(" • ", livres) + "\n\nQual horário você prefere? 😊";
        } catch (Exception ex) {
            return "Não consegui consultar a agenda agora. Tente novamente em instantes.";
        }
    }

    private String resumo(Sessao s) {
        ServiceModel servico = servicos.findById(s.servicoId).orElse(null);
        BarberModel barbeiro = barbeiros.findById(s.barbeiroId).orElse(null);
        return "Serviço: " + (servico == null ? "indisponível" : servico.getName())
                + "\nBarbeiro: " + (barbeiro == null ? "indisponível" : barbeiro.getName())
                + "\nData: " + s.data.format(DATA_BR)
                + "\nHorário: " + s.horario.format(HORA)
                + "\nValor: R$ " + (servico == null ? "-" : servico.getPrice());
    }

    private void limpar(Sessao s) {
        s.servicoId = null;
        s.barbeiroId = null;
        s.data = null;
        s.horario = null;
        s.periodo = null;
        s.aguardandoConfirmacao = false;
    }
}
