# assistant-bot

Assistente por WhatsApp que recebe pedidos do usuário (texto ou áudio) e conversa com
fornecedores (Equatorial e outros) no lugar dele, devolvendo a resposta em texto e áudio.

> Projeto acadêmico de POO em Java, com foco em padrões de projeto e métricas de POO.

## Status

- [x] **Parte 1** — Conexão com o WhatsApp (Selenium + WhatsApp Web) e bot de comandos
- [ ] Parte 2 — Persistência em CSV
- [ ] Parte 3 — IA (Groq + Gemini com fallback)
- [ ] Parte 4 — Áudio (transcrição e voz)
- [ ] Parte 5 — Fornecedores (Equatorial + 2)
- [ ] Parte 6 — OCR

## Requisitos

- Java 21 ou mais novo (JDK)
- Google Chrome (Windows ou macOS). Opcional: Microsoft Edge

Não precisa instalar o Maven: o projeto usa o **Maven Wrapper** (`mvnw`), que baixa o Maven
e as bibliotecas na primeira execução. O driver do navegador é baixado automaticamente pelo Selenium.

## Como rodar

### 1. Configurar

Na raiz do projeto:

```bash
cp config.example.properties config.properties     # no Windows: copy
```

Edite `bot.self-number` com o seu número (55 + DDD + número, só dígitos).

### 2. Rodar

```bash
./mvnw clean test        # no Windows: .\mvnw.cmd clean test
./mvnw exec:java         # no Windows: .\mvnw.cmd exec:java
```

O Chrome abre sozinho no WhatsApp Web. Na primeira vez aparece um **QR Code no terminal**
(e também na janela do navegador). Escaneie pelo celular:
WhatsApp → Aparelhos conectados → Conectar um aparelho.

O login fica salvo na pasta `session/`, então nas próximas vezes conecta direto.
Para conectar outro número, apague essa pasta.

O navegador precisa ficar aberto enquanto o bot roda (pode ficar minimizado).

### 3. Testar

No WhatsApp, abra a conversa com você mesmo ("Você" / "Mensagem para mim") e envie:

| Comando | Resposta |
|---|---|
| `/ping` | 🤖 pong 🏓 Estou online! |
| `/eco olá` | 🤖 olá |
| `/ajuda` | lista de comandos |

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
│   └── selenium/                # WhatsApp Web via Selenium
│       ├── SeleniumWhatsAppClient   # fluxo: login, leitura e envio
│       ├── WhatsAppWebPage          # seletores e ações da página (Page Object)
│       ├── BrowserFactory           # cria o Chrome ou o Edge
│       ├── QrCodeTerminal           # lê e desenha o QR Code no terminal
│       └── WebMessage               # mensagem lida da página
└── bot/
    ├── command/                 # comandos (/ping, /eco, /ajuda)
    └── policy/                  # quem pode usar o bot
```

## Padrões de projeto

| Padrão | Onde | Por quê |
|---|---|---|
| Adapter | `MessagingGateway` implementado por `SeleniumWhatsAppClient` | Trocar a forma de conexão sem mexer no bot |
| Page Object | `WhatsAppWebPage` | Seletores do site isolados numa classe só |
| Factory | `BrowserFactory` | Cria o navegador certo a partir da configuração |
| Observer | `MessageListener`, avisado pelo `SeleniumWhatsAppClient` | Quem recebe a mensagem não depende de quem a entrega |
| Command | `Command` + `CommandRegistry` | Novo comando = nova classe, sem alterar o `Bot` |
| Strategy | `AccessPolicy` / `OwnerOnlyPolicy` | Regras de acesso intercambiáveis |

## Convenções

- **Código em inglês:** classes, métodos, variáveis, pacotes e nomes de testes.
- **Em português:** comentários, textos exibidos ao usuário, documentação e mensagens de commit.
- **Commits** no formato `tipo(escopo): descrição`, com os tipos `feat`, `fix`, `chore`,
  `docs`, `test` e `refactor`. Ex.: `feat(bot): adiciona comando de ajuda`.

## Observações

- A automação do WhatsApp Web é **não oficial**: use poucas mensagens para evitar bloqueio do número.
- Se o WhatsApp mudar o layout do site, ajuste os seletores em `WhatsAppWebPage`.
- Para ver mais detalhes no terminal, troque o nível de log para `debug` em
  `src/main/resources/simplelogger.properties`.
