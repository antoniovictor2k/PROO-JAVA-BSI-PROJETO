# ESPECIFICAÇÃO INICIAL DO PROJETO DE SOFTWARE (PROO)
## Tonhão: Assistente Acessível para Atendimento com Empresas de Serviços Essenciais

> Como instalar, configurar e rodar o sistema: [docs/COMO-RODAR.md](docs/COMO-RODAR.md).

---

### IDENTIFICAÇÃO DO PROJETO

* **Disciplina:** Programação Orientada a Objetos (PROO)
* **Professor:** Kenji Kamei
* **Integrantes do Grupo:**
  * Antonio Victor Pereira Severiano — Matrícula: 2024014112
  * Bruno Gabriel Marcolino Moura — Matrícula: 2024014444
  * José Cauã Correia Silva — Matrícula: 2026010551
* **Data Limite de Entrega:** 10/12/2026

---

## 1. Visão Geral e Problema Resolvido

### O Problema
Os canais digitais de atendimento das concessionárias de energia, água e telefonia foram projetados para usuários sem barreiras visuais ou de leitura: menus numerados extensos, botões interativos, links externos e mensagens que exigem respostas exatas. Para **pessoas com deficiência visual**, **pessoas com baixa escolaridade ou dificuldade de leitura** e **idosos**, solicitar uma segunda via de fatura torna-se uma barreira que gera dependência de terceiros, atrasos e multas.

### A Solução: Assistente Tonhão
O **Tonhão** atua como um **intermediário acessível**. O cliente conversa com o assistente pelo **Telegram** (ou diretamente pelo **WhatsApp**) usando linguagem natural, por **texto ou áudio**, mesmo com erros de pronúncia ou escrita (ex.: *"segunda vida da equatorio"* → segunda via da Equatorial).

A partir daí, o Tonhão:
1. **Transcreve e interpreta** o pedido com IA (NVIDIA), tolerando ruídos de fala e contando com fallback totalmente offline (Vosk + palavras-chave).
2. **Conduz uma conversa guiada** por máquina de estados, confirmando o pedido e solicitando o CPF apenas quando necessário.
3. **Interage de forma autônoma** com o robô de atendimento da concessionária no WhatsApp Web (via Selenium), navegando em menus numerados, clicando em botões, preenchendo dados e extraindo valor, vencimento, código de barras ou protocolo.
4. **Devolve o resultado em texto formatado e em áudio natural** (Azure AI Speech, com cache em disco e fallback para a voz nativa do sistema operacional).

---

## 2. Funcionalidades Implementadas

- **Atendimento Omnichannel Acessível:**
  - **Canal com o Cliente:** suporte a **Telegram** (Bot API oficial, com envio de mensagens de voz OGG/Opus, indicadores de ação e avisos assíncronos de progresso via *Virtual Threads*) e **WhatsApp Web**.
  - **Canal com as Empresas:** atendimento real automatizado com a **Equatorial** via WhatsApp Web (`CompanyAgent` + `CompanyBridge`) e suporte polimórfico simulado (`SimulatedCompanyService`) para **CAEMA, Claro, Vivo e TIM**.
- **Pipeline Resiliente de Transcrição (STT):**
  - Transcrição principal em nuvem via **NVIDIA Parakeet** com retentativas exponenciais (`RetryingSpeechToText`) e *Circuit Breaker* (`FallbackSpeechToText`).
  - Fallback local 100% offline via **Vosk** (`VoskSpeechToText`), com download automático do modelo em português (`VoskModelDownloader`).
  - Conversão inteligente de números por extenso para algarismos (`SpokenNumbers`) e seleção de hipóteses alternativas do Vosk validada pelos dígitos verificadores do CPF (`VoskNumberSearch` + `Cpf`).
- **Agente Autônomo de Atendimento (`CompanyAgent`):**
  - Navegação automática em menus numerados e botões interativos (`Opções: [A] [B]`), bloqueando botões de links externos.
  - Detecção automática de ausência de débitos com captura de protocolo, encerramento de sessões antigas ao trocar de titular (`ANOTHER_HOLDER`) e resposta a pesquisas de satisfação.
  - Solicitação dinâmica de dados extras ao cliente (`MissingDataException`) quando exigidos pela concessionária, retomando o atendimento do ponto em que parou.
  - Persistência de aprendizados por empresa (`Lessons` em `session/aprendizado-<empresa>.txt`).
- **Resposta Falada Natural e Rápida (TTS):**
  - Síntese principal via **Azure AI Speech** (`pt-BR-AntonioNeural`) com fallback para a voz nativa do SO (`SystemTextToSpeech` via WinRT/SAPI no Windows e `say` no macOS).
  - Cache em memória e em disco (`CachingTextToSpeech`) com pré-aquecimento das falas fixas do roteiro (`PhraseBook`) durante a inicialização.
  - Empacotamento **OGG/Opus em Java puro** (`OggOpusWriter`, RFCs 3533 e 7845) a partir de frames Opus codificados via WebCodecs no navegador, garantindo entrega como mensagem de voz nativa no WhatsApp.
- **Segurança e Privacidade (*Privacy-by-Design*):**
  - Mascaramento obrigatório de dados sensíveis (`{CPF}`) antes de qualquer envio aos modelos de IA; o CPF real é injetado apenas no envio direto à concessionária.
  - Controle de acesso por lista de conversas/números autorizados (`AllowedChatsPolicy` e `OwnerOnlyPolicy`) e isolamento de credenciais em `config.properties` (ignorado pelo Git).

---

## 3. Tecnologias e Dependências

| Tecnologia / Biblioteca | Versão | Papel no Projeto |
| :--- | :---: | :--- |
| **Java (JDK)** | `21` | Linguagem principal (Records, Pattern Matching, Switch Expressions, Virtual Threads) |
| **Maven / Maven Wrapper** | `3.5+` | Gerenciamento de build e dependências (`mvnw` / `mvnw.cmd`) |
| **Selenium Java** | `4.54.0` | Automação do WhatsApp Web e ponte Web Audio / WebCodecs |
| **Alpha Cephei Vosk** | `0.3.45` | Reconhecimento de fala local/offline em português |
| **Jackson Databind** | `2.18.2` | Serialização e parsing JSON das APIs (Telegram, NVIDIA, Azure) |
| **ZXing Core** | `3.5.3` | Renderização do QR Code de autenticação do WhatsApp direto no terminal |
| **SLF4J (API + Simple)** | `2.0.16` | Logging estruturado da aplicação |
| **JUnit Jupiter** | `5.11.4` | Suíte de testes unitários e de integração (32 classes de teste) |

---

## 4. Arquitetura do Sistema

### Estrutura de Pacotes (`src/main/java/br/com/assistant`)

```text
br/com/assistant
├── App.java                        # Composição das dependências e inicialização dos canais
├── config/                         # Leitura e validação de config.properties (AppConfig, PhoneNumbers)
├── bot/                            # Núcleo do bot, controle de duplicidade e loop de resposta
│   ├── command/                    # Comandos (/ping, /eco, /ajuda) — Padrão Command
│   ├── handler/                    # Cadeia de handlers (Bridge -> Command -> Conversation)
│   └── policy/                     # Políticas de autorização (OwnerOnlyPolicy, AllowedChatsPolicy)
├── conversation/                   # Motor conversacional do Tonhão (Assistant, Conversation, PhraseBook)
│   └── ...                         # IntentRecognizer (NVIDIA, Keywords, Fallback) e CompanyService
├── company/                        # Agente autônomo e ponte com concessionárias
│   ├── CompanyAgent.java           # Máquina de navegação no chatbot da empresa + privacidade {CPF}
│   ├── CompanyBridge.java          # Ponte Telegram <-> WhatsApp e registro de transcrições
│   ├── NvidiaAgentBrain.java       # Tomada de decisão via LLM para menus e respostas dinâmicas
│   └── Lessons.java                # Persistência de aprendizados de cada concessionária
├── messaging/                      # Contratos de mensageria, áudio e adaptadores de canal
│   ├── OggOpusWriter.java          # Empacotador OGG/Opus em Java puro (RFC 3533 / RFC 7845)
│   ├── telegram/                   # TelegramClient (Bot API oficial)
│   └── selenium/                   # SeleniumWhatsAppClient, WhatsAppWebPage (Page Object), QrCodeTerminal
├── speech/                         # Síntese de voz (Azure, Sistema, Cache, Encurtamento, Fallback)
├── transcription/                  # Reconhecimento de fala (NVIDIA, Vosk, Retry, Circuit Breaker)
└── text/                           # Utilitários de domínio (validação/formatação de Cpf e SpokenNumbers)
```

### Diagrama de Sequência — Fluxo Completo (Segunda Via por Áudio)

```mermaid
sequenceDiagram
    actor Cliente
    participant TG as TelegramClient
    participant Bot
    participant CH as ConversationHandler
    participant STT as SpeechToText (NVIDIA / Vosk)
    participant AS as Assistant
    participant IR as IntentRecognizer (NVIDIA)
    participant AG as CompanyAgent
    participant BR as CompanyBridge
    participant WA as SeleniumWhatsAppClient
    actor Empresa as Chatbot da Empresa
    participant TTS as TextToSpeech (Azure / Sistema)

    Cliente->>TG: Áudio: "quero a segunda via da Equatorial"
    TG->>Bot: onMessage(mensagem)
    Bot->>CH: reply(mensagem)
    CH->>STT: transcribe(áudio)
    STT-->>CH: "quero a segunda via da Equatorial"
    CH->>AS: reply(contato, nome, texto)
    AS->>IR: understand(texto, contexto)
    IR-->>AS: Understanding(SECOND_COPY, Equatorial)
    AS-->>Bot: Answer(resumo do pedido + confirmação)
    Bot->>TTS: synthesize(fala)
    Bot->>TG: sendText + sendAudio
    TG-->>Cliente: Resumo em texto e voz

    Cliente->>TG: "Sim" + CPF
    TG->>Bot: onMessage(...)
    Bot->>AS: reply(...)
    AS->>AG: fetch(Equatorial, SECOND_COPY, dados)
    AG->>BR: attachAgent(inbox)
    loop Até obter fatura, ausência de débitos ou pedir dado extra
        AG->>BR: sendAsAgent(texto) / chooseOption(botão)
        BR->>WA: sendText / clickOption
        WA->>Empresa: Mensagem ou clique no botão
        Empresa-->>WA: Resposta (menu, botões, solicitação ou fatura)
        WA->>BR: onMessage(resposta)
        BR->>AG: Entrega na inbox (mascarando {CPF})
        AG->>AG: Decide próximo passo (regra determinística ou NvidiaAgentBrain)
    end
    AG-->>AS: Bill(valor, vencimento, linha digitável / protocolo)
    AS-->>Bot: Answer(resultado formatado)
    Bot->>TTS: synthesize(fala)
    Bot->>TG: sendText + sendAudio
    TG-->>Cliente: Resultado completo em texto e áudio
```

### Diagrama de Classes — Visão Arquitetural

```mermaid
classDiagram
    direction LR

    class MessagingGateway {
        <<interface>>
        +sendText(to, text) void
        +sendAudio(to, audio) void
        +clickOption(to, label) boolean
        +recentIncoming(number, count) List~String~
    }
    class MessageListener {
        <<interface>>
        +onMessage(message) void
    }
    class TelegramClient
    class SeleniumWhatsAppClient
    class WhatsAppWebPage

    class Bot {
        -handlers : List~MessageHandler~
        -gateway : MessagingGateway
        -voice : TextToSpeech
        -accessPolicy : AccessPolicy
        +onMessage(message) void
    }
    class MessageHandler {
        <<interface>>
        +canHandle(message) boolean
        +reply(message) Reply
    }
    class CompanyBridgeHandler
    class CommandHandler
    class ConversationHandler

    class Assistant {
        -conversations : Map~String, Conversation~
        -recognizer : IntentRecognizer
        -companies : CompanyService
        -phrases : PhraseBook
        +reply(contact, name, text) Answer
    }
    class Conversation {
        -stage : Stage
        -service : Service
        -company : String
        -cpf : String
        -extraData : Map
    }
    class Stage {
        <<enumeration>>
        IDLE
        AWAITING_COMPANY
        AWAITING_CONFIRMATION
        AWAITING_CPF
        AWAITING_COMPANY_DATA
    }

    class CompanyService {
        <<interface>>
        +fetch(company, service, data) Bill
    }
    class SimulatedCompanyService
    class CompanyAgent {
        -company : String
        -bridge : CompanyBridge
        -brain : AgentBrain
        -lessons : Lessons
        +fetch(company, service, data) Bill
    }
    class CompanyBridge
    class AgentBrain {
        <<interface>>
        +decide(company, service, transcript, known) AgentDecision
        +choose(company, service, question, options) String
    }
    class NvidiaAgentBrain
    class Lessons
    class Bill {
        <<record>>
        +company : String
        +amount : BigDecimal
        +dueDate : LocalDate
        +note : String
    }

    class TextToSpeech {
        <<interface>>
        +synthesize(text) AudioAttachment
    }
    class ShortenedTextToSpeech
    class CachingTextToSpeech
    class FallbackTextToSpeech
    class AzureTextToSpeech
    class SystemTextToSpeech

    class SpeechToText {
        <<interface>>
        +transcribe(audio) String
    }
    class NormalizingSpeechToText
    class FallbackSpeechToText
    class RetryingSpeechToText
    class NvidiaSpeechToText
    class VoskSpeechToText

    MessagingGateway <|.. TelegramClient
    MessagingGateway <|.. SeleniumWhatsAppClient
    SeleniumWhatsAppClient --> WhatsAppWebPage
    MessageListener <|.. Bot
    MessageListener <|.. CompanyBridge
    MessageHandler <|.. CompanyBridgeHandler
    MessageHandler <|.. CommandHandler
    MessageHandler <|.. ConversationHandler

    Bot o-- "1..*" MessageHandler
    Bot --> MessagingGateway
    Bot --> TextToSpeech
    ConversationHandler --> Assistant
    ConversationHandler --> SpeechToText
    Assistant *-- "0..*" Conversation
    Assistant --> CompanyService
    Conversation --> Stage

    CompanyService <|.. SimulatedCompanyService
    CompanyService <|.. CompanyAgent
    CompanyAgent --> CompanyBridge
    CompanyAgent --> AgentBrain
    CompanyAgent *-- Lessons
    CompanyAgent ..> Bill : cria
    AgentBrain <|.. NvidiaAgentBrain

    TextToSpeech <|.. ShortenedTextToSpeech
    TextToSpeech <|.. CachingTextToSpeech
    TextToSpeech <|.. FallbackTextToSpeech
    TextToSpeech <|.. AzureTextToSpeech
    TextToSpeech <|.. SystemTextToSpeech
    ShortenedTextToSpeech o-- TextToSpeech
    CachingTextToSpeech o-- TextToSpeech
    FallbackTextToSpeech o-- "1..*" TextToSpeech

    SpeechToText <|.. NormalizingSpeechToText
    SpeechToText <|.. FallbackSpeechToText
    SpeechToText <|.. RetryingSpeechToText
    SpeechToText <|.. NvidiaSpeechToText
    SpeechToText <|.. VoskSpeechToText
    NormalizingSpeechToText o-- SpeechToText
    FallbackSpeechToText o-- "1..*" SpeechToText
    RetryingSpeechToText o-- SpeechToText
```

---

## 5. Conceitos de POO e Padrões de Projeto Aplicados

| Padrão / Conceito | Onde está no Código | Papel na Arquitetura |
| :--- | :--- | :--- |
| **Adapter** | `TelegramClient`, `SeleniumWhatsAppClient`, `SystemTextToSpeech` | Unificam APIs externas e recursos nativos do SO sob as interfaces `MessagingGateway`, `AudioConverter` e `TextToSpeech`. |
| **Strategy** | `IntentRecognizer`, `CompanyService`, `AgentBrain`, `TextToSpeech`, `SpeechToText`, `AccessPolicy` | Permite alternar provedores de IA, voz, transcrição, regras de acesso e atendimento real/simulado sem alterar o núcleo do bot. |
| **Chain of Responsibility** | `MessageHandler` (`CompanyBridgeHandler` → `CommandHandler` → `ConversationHandler`), `FallbackTextToSpeech`, `FallbackIntentRecognizer` | Encadeia tratadores de mensagens e mecanismos de contingência em ordem de prioridade. |
| **Decorator** | `CachingTextToSpeech`, `ShortenedTextToSpeech`, `RetryingSpeechToText`, `NormalizingSpeechToText` | Adiciona cache em disco, limite de caracteres falados, retentativas e normalização de números sem modificar os provedores originais. |
| **Circuit Breaker** | `FallbackSpeechToText` | Pausa temporariamente provedores de transcrição após erros HTTP `429`/`5xx`/timeout para evitar latência em cascata. |
| **State (Máquina de Estados)** | `Conversation.Stage` + `Assistant` | Controla as transições da conversa (`IDLE`, `AWAITING_COMPANY`, `AWAITING_CONFIRMATION`, `AWAITING_CPF`, `AWAITING_COMPANY_DATA`). |
| **Observer** | `MessageListener` implementado por `Bot` e `CompanyBridge` | Desacopla a leitura de novas mensagens nos canais da lógica de processamento e roteamento. |
| **Command** | `Command`, `CommandRegistry`, `PingCommand`, `EchoCommand`, `HelpCommand` | Encapsula comandos administrativos extensíveis sem alterar o `Bot`. |
| **Page Object & Factory** | `WhatsAppWebPage` e `BrowserFactory` | Isola seletores CSS/DOM do WhatsApp Web e encapsula a criação do WebDriver (Chrome/Edge). |
| **Specification** | `Cpf.isValid` utilizado por `VoskNumberSearch` | Valida dígitos verificadores para selecionar a hipótese correta do reconhecedor de voz offline. |

---

## 6. Como Configurar e Executar

1. **Crie o arquivo de configuração local** a partir do modelo:
   ```bash
   cp config.example.properties config.properties
   ```
2. **Preencha os parâmetros principais** no `config.properties`:
   - `bot.channel=telegram` (ou `whatsapp`) e `telegram.bot-token` (gerado no `@BotFather`).
   - `bot.self-number` e, opcionalmente, `equatorial.whatsapp` para ativar a ponte real com a Equatorial.
   - `nvidia.api-key` e `azure.speech-key` / `azure.speech-region` (opcionais: sem chaves, o sistema opera automaticamente com **Vosk offline**, **palavras-chave** e **voz nativa do sistema operacional**).
3. **Execute os testes e inicie a aplicação** usando o Maven Wrapper:
   ```bash
   # Rodar todas as 32 suítes de teste
   ./mvnw clean test

   # Compilar e iniciar o assistente
   ./mvnw compile exec:java
   ```
   *(No Windows, utilize `.\mvnw.cmd` em vez de `./mvnw`.)*

Para instruções detalhadas sobre QR Code no terminal, modos de execução *headless*, solução de problemas e exemplos de uso, consulte **[docs/COMO-RODAR.md](docs/COMO-RODAR.md)**.
