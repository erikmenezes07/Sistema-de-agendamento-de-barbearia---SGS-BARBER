(() => {
  const API = window.SGS_CONFIG?.API_BASE_URL ?? window.location.origin;
  let sessaoId = null;
  let enviando = false;

  const estilo = document.createElement("style");
  estilo.textContent = `
    #sgs-ai-botao {
      position: fixed;
      right: 24px;
      bottom: 24px;
      z-index: 9998;
      background: #d4af37;
      color: #111;
      border: 0;
      border-radius: 50px;
      padding: 16px 22px;
      font-weight: bold;
      cursor: pointer;
      box-shadow: 0 6px 25px #0005;
    }

    #sgs-ai-chat {
      position: fixed;
      right: 24px;
      bottom: 90px;
      width: min(370px, calc(100vw - 32px));
      height: 500px;
      max-height: calc(100vh - 115px);
      background: #171717;
      color: white;
      border: 1px solid #d4af37;
      border-radius: 16px;
      z-index: 9999;
      display: none;
      flex-direction: column;
      overflow: hidden;
      box-shadow: 0 12px 40px #0007;
      font-family: Arial, sans-serif;
    }

    #sgs-ai-topo {
      background: #242424;
      padding: 16px;
      display: flex;
      justify-content: space-between;
      align-items: center;
      border-bottom: 1px solid #444;
    }

    #sgs-ai-mensagens {
      flex: 1;
      overflow-y: auto;
      padding: 15px;
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .sgs-ai-msg {
      max-width: 85%;
      padding: 12px;
      border-radius: 12px;
      white-space: pre-wrap;
      line-height: 1.5;
      font-size: 14px;
      overflow-wrap: anywhere;
    }

    .sgs-ai-assistente {
      background: #333;
      align-self: flex-start;
    }

    .sgs-ai-cliente {
      background: #b18c28;
      color: #111;
      align-self: flex-end;
    }

    #sgs-ai-form {
      display: flex;
      padding: 12px;
      gap: 8px;
      border-top: 1px solid #444;
    }

    #sgs-ai-input {
      flex: 1;
      min-width: 0;
      border: 1px solid #555;
      border-radius: 8px;
      padding: 12px;
      background: #292929;
      color: white;
    }

    #sgs-ai-enviar {
      border: 0;
      border-radius: 8px;
      background: #d4af37;
      color: #111;
      padding: 10px 14px;
      cursor: pointer;
      font-weight: bold;
    }

    .sgs-ai-pensando { display:flex; align-items:center; gap:6px; color:#ddd; }
    .sgs-ai-pensando i { width:6px; height:6px; background:#d4af37; border-radius:50%; animation:sgs-pulse 1.2s infinite ease-in-out; }
    .sgs-ai-pensando i:nth-of-type(2) { animation-delay:.15s; }
    .sgs-ai-pensando i:nth-of-type(3) { animation-delay:.3s; }
    @keyframes sgs-pulse { 0%,80%,100% {opacity:.3; transform:translateY(0);} 40% {opacity:1; transform:translateY(-4px);} }
    @media (prefers-reduced-motion:reduce) { .sgs-ai-pensando i {animation:none;} }
    #sgs-ai-enviar:disabled {opacity:.5; cursor:wait;}
    #sgs-ai-fechar {
      background: none;
      color: white;
      border: 0;
      font-size: 22px;
      cursor: pointer;
    }
  `;
  document.head.appendChild(estilo);

  const botao = document.createElement("button");
  botao.id = "sgs-ai-botao";
  botao.textContent = "✂ SGS AI";

  const chat = document.createElement("section");
  chat.id = "sgs-ai-chat";
  chat.innerHTML = `
    <div id="sgs-ai-topo">
      <div>
        <strong>✂ SGS AI</strong>
        <div style="font-size:12px;color:#bbb">
          Assistente de agendamentos
        </div>
      </div>
      <button id="sgs-ai-fechar" type="button"
        aria-label="Fechar chat">×</button>
    </div>

    <div id="sgs-ai-mensagens" role="log"
      aria-live="polite"></div>

    <form id="sgs-ai-form">
      <input id="sgs-ai-input"
        placeholder="Digite sua mensagem..."
        autocomplete="off" required>
      <button id="sgs-ai-enviar" type="submit">
        Enviar
      </button>
    </form>
  `;

  document.body.append(botao, chat);

  const mensagens = document.getElementById(
    "sgs-ai-mensagens"
  );
  const input = document.getElementById("sgs-ai-input");
  const enviar = document.getElementById("sgs-ai-enviar");

  function adicionarMensagem(texto, tipo) {
    const elemento = document.createElement("div");
    elemento.className =
      "sgs-ai-msg sgs-ai-" + tipo;
    elemento.textContent = texto;
    mensagens.appendChild(elemento);
    mensagens.scrollTop = mensagens.scrollHeight;
    return elemento;
  }

  adicionarMensagem(
    "Olá! 👋 Sou a SGS AI.\n" +
    "Posso ajudar você a agendar seu horário.\n\n" +
    "Qual serviço deseja realizar?",
    "assistente"
  );

  botao.addEventListener("click", () => {
    chat.style.display = "flex";
    botao.style.display = "none";
    input.focus();
  });

  document.getElementById("sgs-ai-fechar")
    .addEventListener("click", () => {
      chat.style.display = "none";
      botao.style.display = "block";
    });

  document.getElementById("sgs-ai-form")
    .addEventListener("submit", async (evento) => {
      evento.preventDefault();

      const mensagem = input.value.trim();
      if (!mensagem || enviando) return;

      enviando = true;
      enviar.disabled = true;
      input.value = "";

      adicionarMensagem(mensagem, "cliente");

      const indicador = adicionarMensagem("", "assistente");
      indicador.classList.add("sgs-ai-pensando");
      indicador.setAttribute("role", "status");
      indicador.innerHTML = '<span>Pensando...</span><i aria-hidden="true"></i><i aria-hidden="true"></i><i aria-hidden="true"></i>';
      mensagens.scrollTop = mensagens.scrollHeight;
      const controller = new AbortController();
      const limite = setTimeout(() => controller.abort(), 90000);
      const demora = setTimeout(() => { indicador.querySelector("span").textContent = "Ainda processando sua mensagem..."; }, 8000);
      try {
        const resposta = await fetch(
          `${API}/api/ia/conversa`,
          {
            method: "POST",
            signal: controller.signal,
            credentials: "include",
            headers: {
              "Content-Type": "application/json"
            },
            body: JSON.stringify({
              sessaoId,
              mensagem
            })
          }
        );

        if (!resposta.ok) {
          throw new Error(
            `Erro HTTP ${resposta.status}`
          );
        }

        const dados = await resposta.json();
        sessaoId = dados.sessaoId;

        indicador.remove();
        adicionarMensagem(
          dados.resposta || "Não recebi uma resposta.",
          "assistente"
        );

        if (
          dados.resposta &&
          dados.resposta.includes(
            "Agendamento realizado com sucesso"
          )
        ) {
          window.dispatchEvent(
            new CustomEvent("sgs:agendamento-criado")
          );
        }

      } catch (erro) {
        indicador.remove();
        adicionarMensagem(
          erro.name === "AbortError"
            ? "A resposta demorou mais que o esperado. Se estava confirmando uma reserva, confira seus agendamentos antes de tentar novamente."
            : "Não consegui concluir a solicitação. Confira a conexão e, se estava confirmando uma reserva, verifique seus agendamentos antes de tentar novamente.",
          "assistente"
        );
        console.error("SGS AI:", erro);
      } finally {
        clearTimeout(limite);
        clearTimeout(demora);
        indicador.remove();
        enviando = false;
        enviar.disabled = false;
        input.focus();
      }
    });
})();