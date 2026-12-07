# assistant-bot

Assistente por WhatsApp que recebe pedidos do usuário (texto ou áudio) e conversa com
fornecedores (Equatorial e outros) no lugar dele, devolvendo a resposta em texto e áudio.

> Projeto acadêmico de POO em Java, com foco em padrões de projeto e métricas de POO.

## Status

- [x] **Parte 1** — Conexão com o WhatsApp (Selenium + WhatsApp Web) e bot de comandos
- [x] **Parte 2** — Transcrição de áudio (Gemini principal; Groq opcional como reserva)
- [ ] Parte 3 — IA (respostas inteligentes)
- [ ] Parte 4 — Áudio de saída (voz)
- [ ] Parte 5 — Fornecedores (Equatorial + 2)
- [ ] Parte 6 — OCR

## Requisitos

- Java 21 ou mais novo (JDK)
- Google Chrome (Windows ou macOS). Opcional: Microsoft Edge
- Cerca de 2 GB livres em disco para o modelo de voz, baixado na primeira execução
  (ou 50 MB, trocando pelo modelo pequeno em `vosk.model-url`)

Não precisa instalar o Maven: o projeto usa o **Maven Wrapper** (`mvnw`), que baixa o Maven
e as bibliotecas na primeira execução. O driver do navegador é baixado automaticamente pelo Selenium.

## Como rodar

### 1. Configurar

Na raiz do projeto:

```bash
cp config.example.properties config.properties     # no Windows: copy
```

Edite `bot.self-number` com o seu número (55 + DDD + número **com o 9**, só dígitos). Ex.: `5582999999999`.

Para a transcrição de áudio você tem duas opções. **Não é preciso configurar nada** para
começar: por padrão o bot transcreve na própria máquina.

**Opção 1 — local, sem chave (padrão).** O bot usa o [Vosk](https://alphacephei.com/vosk/),
que roda offline. Na primeira execução ele baixa sozinho o modelo de português (~1,7 GB) para a
pasta `models/`, mostrando o progresso no log. Não precisa de internet depois disso, nem de conta,
nem de cartão. Para desligar, use `vosk.enabled=false`.

Se o disco ou a memória forem curtos, dá para usar o modelo pequeno (~31 MB) apontando
`vosk.model-url` para ele — o exemplo está comentado no `config.example.properties`. Ele cabe em
qualquer máquina, mas erra bem mais palavras. Ao trocar essa linha o bot apaga o modelo antigo
e baixa o novo sozinho.

Nenhum reconhecedor acerta sempre. Para ajudar, o bot deixa todo áudio no mesmo volume antes de
reconhecer (áudio baixo é a maior causa de palavra trocada) e, quando o Vosk indica pouca
confiança no que ouviu, a resposta vem com o aviso `(não tenho certeza do que ouvi)` em vez de
entregar uma frase errada com cara de certeza.

**Opção 2 — na nuvem, com chave.** Transcreve melhor, mas depende de uma conta com crédito:

- **Gemini (principal, recomendado).** Pegue a chave gratuita em
  [aistudio.google.com/apikey](https://aistudio.google.com/apikey) e cole em `gemini.api-key`.
  Opcionalmente ajuste `gemini.model` (padrão: `gemini-3.8-flash`).
- **Groq (opcional, reserva).** Pegue a chave gratuita em
  [console.groq.com/keys](https://console.groq.com/keys) e cole em `groq.api-key`.
  Se preenchida, entra como fallback quando o Gemini falhar (quota, 5xx, timeout).
  Padrão do modelo: `whisper-large-v3-turbo`.

Erros temporários do servidor (429 de limite, 503 de sobrecarga) são repetidos automaticamente
até 4 vezes, com espera crescente (1,5s, 3s, 6s). Erros permanentes (chave inválida, modelo
inexistente) não são repetidos: o motivo aparece na própria resposta do bot.

Quando mais de uma opção está ativa, elas são tentadas em ordem: Gemini, Groq e, por último,
o Vosk local. Se o serviço na nuvem falhar (sem crédito, fora do ar), o bot cai sozinho para a
transcrição local e continua funcionando.

### 2. Rodar

```bash
./mvnw clean test        # no Windows: .\mvnw.cmd clean test
./mvnw compile exec:java # no Windows: .\mvnw.cmd compile exec:java
```

O Chrome abre sozinho no WhatsApp Web. Na primeira vez aparece um **QR Code no terminal**
(e também na janela do navegador). Escaneie pelo celular:
WhatsApp → Aparelhos conectados → Conectar um aparelho.

O login fica salvo na pasta `session/`, então nas próximas vezes conecta direto.
Para conectar outro número, apague essa pasta.

O navegador precisa ficar aberto enquanto o bot roda. Para rodar **sem janela** (só pelo terminal),
use `whatsapp.headless=true` no `config.properties`.

Ao iniciar, o bot espera o histórico da conversa carregar e ignora as mensagens antigas:
só responde aos comandos enviados depois de aparecer "Bot pronto".

### 3. Testar

No WhatsApp, abra a conversa com você mesmo ("Você" / "Mensagem para mim") e envie:

| Comando | Resposta |
|---|---|
| `/ping` | 🤖 pong 🏓 Estou online! |
| `/eco olá` | 🤖 olá |
| `/ajuda` | lista de comandos |

Para a transcrição, grave uma **mensagem de voz** na própria conversa com você mesmo.
O bot responde com o texto que ele entendeu, no formato:

```
🤖 Você disse: quero minha segunda via da Equatorial
```

## Arquitetura

```
WhatsApp Web (Chrome) ⇄ SeleniumWhatsAppClient ──IncomingMessage──▶ Bot ──▶ Command
                                ▲                                     │
                                └──────────── sendText ───────────────┘
```

O `Bot` só conhece as interfaces `MessageListener` e `MessagingGateway`.
O `SeleniumWhatsAppClient` controla o WhatsApp Web: lê as mensagens novas da conversa
a cada segundo e responde digitando na caixa de mensagem.

```
src/main/java/br/com/assistant
├── App.java                     # monta as dependências e conecta
├── config/                      # leitura do config.properties
├── messaging/                   # contratos independentes da forma de conexão
│   ├── AudioAttachment              # bytes + mime do áudio recebido
│   ├── AudioConverter               # contrato: converter para WAV 16 kHz mono
│   └── selenium/                    # WhatsApp Web via Selenium
│       ├── SeleniumWhatsAppClient       # fluxo: login, leitura, envio e download de áudio
│       ├── WhatsAppWebPage              # seletores e ações da página (Page Object)
│       ├── BrowserFactory               # cria o Chrome ou o Edge
│       ├── QrCodeTerminal               # lê e desenha o QR Code no terminal
│       └── WebMessage                   # mensagem lida da página
├── bot/
│   ├── command/                 # comandos (/ping, /eco, /ajuda)
│   ├── handler/                 # cadeia de tratamento (Chain of Responsibility)
│   │   ├── CommandHandler              # trata textos iniciados com o prefixo
│   │   └── AudioTranscriptionHandler   # trata mensagens de voz
│   └── policy/                  # quem pode usar o bot
└── transcription/               # transcrição de áudio
    ├── SpeechToText                  # contrato (Strategy)
    ├── GeminiSpeechToText            # principal (gemini-3.8-flash)
    ├── GroqSpeechToText              # opcional (Whisper)
    ├── FallbackSpeechToText          # encadeia provedores com circuit breaker
    ├── RetryingSpeechToText          # repete em erros temporários (429, 503, timeout)
    ├── VoskSpeechToText              # transcrição offline, sem chave
    └── VoskModelDownloader           # baixa o modelo de português na 1ª execução
```

## Padrões de projeto

| Padrão | Onde | Por quê |
|---|---|---|
| Adapter | `MessagingGateway` implementado por `SeleniumWhatsAppClient` | Trocar a forma de conexão sem mexer no bot |
| Page Object | `WhatsAppWebPage` | Seletores do site isolados numa classe só |
| Factory | `BrowserFactory` | Cria o navegador certo a partir da configuração |
| Observer | `MessageListener`, avisado pelo `SeleniumWhatsAppClient` | Quem recebe a mensagem não depende de quem a entrega |
| Command | `Command` + `CommandRegistry` | Novo comando = nova classe, sem alterar o `Bot` |
| Strategy | `AccessPolicy` / `OwnerOnlyPolicy` e `SpeechToText` (Gemini, Groq) | Regras de acesso e provedores de transcrição intercambiáveis |
| Chain of Responsibility | `MessageHandler` + `CommandHandler` / `AudioTranscriptionHandler` | Adicionar novos tipos de mensagem sem alterar o `Bot` |
| Circuit Breaker (simples) | `FallbackSpeechToText` | Pausar um provedor por 60s depois de 429/5xx/timeout e tentar o próximo |
| Decorator | `RetryingSpeechToText` | Repetir a chamada em falhas temporárias sem alterar os provedores |
| Adapter | `AudioConverter`, implementado pelo `SeleniumWhatsAppClient` | Converter OGG/Opus em WAV usando o navegador, sem biblioteca extra |

## Convenções

- **Código em inglês:** classes, métodos, variáveis, pacotes e nomes de testes.
- **Em português:** comentários, textos exibidos ao usuário, documentação e mensagens de commit.
- **Commits** no formato `tipo(escopo): descrição`, com os tipos `feat`, `fix`, `chore`,
  `docs`, `test` e `refactor`. Ex.: `feat(bot): adiciona comando de ajuda`.

## Observações

- A automação do WhatsApp Web é **não oficial**: use poucas mensagens para evitar bloqueio do número.
- Se o WhatsApp mudar o layout do site, ajuste os seletores em `WhatsAppWebPage`.
- Cada mensagem nova lida aparece no log (`data-id`, `fromMe` e texto), assim como as falhas de leitura e de envio.
- **Modo diagnóstico:** com `bot.debug-dom=true`, o bot grava em `session/dom-dump.html` o HTML dos
  últimos 3 balões e do rodapé da conversa (ao iniciar e a cada mensagem nova). Use para conferir os seletores.
- Os seletores da `WhatsAppWebPage` têm alternativas (fallback): se o principal não encontrar nada, os próximos são tentados.
- **Áudio em OGG/Opus:** o WhatsApp entrega as mensagens de voz nesse formato, que o Java não
  decodifica sozinho. Em vez de somar uma biblioteca, o bot pede a conversão para WAV 16 kHz mono
  ao próprio Chrome, pela Web Audio API (`AudioConverter`). O modelo do Vosk fica em `models/`,
  fora do repositório.
- Para ver mais detalhes no terminal, troque o nível de log para `debug` em
  `src/main/resources/simplelogger.properties`.
