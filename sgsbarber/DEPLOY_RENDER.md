# SGS-BARBER - demonstracao no Render

Esta versao mantem o frontend, backend e banco existentes. O Maven inclui os arquivos web no JAR; o Docker roda apenas o Spring Boot. O acesso local via Node continua disponivel.

## Antes de publicar
- Use somente dados ficticios e combine com a equipe o uso do Supabase existente. As rotas CRUD originais nao possuem autorizacao granular; o acesso compartilhado abaixo nao substitui seguranca de producao. Nao disponibilize a senha de entrada publicamente.
- O perfil render desativa Flyway para nao executar migrations no banco compartilhado; o esquema precisa estar previamente atualizado (V1-V4). O perfil local continua igual.
- Compile localmente na pasta sgsbarber: `./mvnw.cmd clean package -DskipTests` (PowerShell: `.\mvnw.cmd clean package -DskipTests`).
- Confirme que nao ha credenciais em arquivos ou no diff. Publique os arquivos extraidos em uma branch separada, preservando .git e alteracoes da equipe.

## Render > New > Web Service
- Git Provider: repositorio SGS-BARBER
- Branch: deploy/sgs-barber
- Root Directory: sgsbarber (se esta pasta estiver dentro da raiz do repositorio)
- Language: Docker
- Dockerfile Path: ./Dockerfile
- Instance Type: Free (demonstracao; pode suspender por inatividade)
- Health Check Path: /healthz

## Environment Variables
- DB_PASSWORD: senha do banco PostgreSQL existente (nao senha do painel)
- DEMO_ACCESS_PASSWORD: senha de entrada nova, aleatoria, exclusiva, com 16 ou mais caracteres
- SPRING_PROFILES_ACTIVE: render
- SUPABASE_DB_URL / SUPABASE_DB_USERNAME: opcionais, se precisar sobrescrever os valores existentes; use Session Pooler do projeto autorizado.
- PORT: Render define automaticamente.

Acesse o link do Render; o navegador solicita usuario `demo` e a senha de entrada. Depois realize o login normal no SGS-BARBER. A senha de entrada nao e a senha do banco. O perfil render nao executa migrations, mas o aplicativo continua podendo escrever no banco durante o uso.

## IA
As regras locais em Java permanecem disponiveis. O Ollama local nao fica acessivel no Render; a interpretacao complexa precisa de um servidor remoto compativel com /api/chat e /api/generate, incluindo suporte a JSON. Configure SGS_OLLAMA_CHAT_URL, SGS_OLLAMA_GENERATE_URL, SGS_OLLAMA_MODEL e, se necessario, SGS_OLLAMA_API_KEY. Use HTTPS e mantenha a chave apenas no Render. Nao ha garantia de compatibilidade com qualquer modelo cloud. Sem esse servidor, a IA funciona parcialmente pelas regras locais; a rota de chat direto pode falhar. Nao hospede o modelo 3B no plano gratuito de 512 MB.

## Validacao
Teste compilacao, login de cliente, login de barbeiro, catalogo, disponibilidade, agendamento de teste e IA. Nao use dados reais. O deploy e a compilacao Maven nao foram executados neste ambiente.
