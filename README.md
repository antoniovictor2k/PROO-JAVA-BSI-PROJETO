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

## 1. VISÃO GERAL

### Descrição do Sistema
O **Tonhão** é um assistente virtual, desenvolvido em Java com orientação a objetos, que conversa com o cliente de forma humanizada, por **texto ou por áudio**, e resolve no lugar dele pedidos junto a empresas de serviços essenciais, principalmente **energia e água**: segunda via da conta e consulta de débitos.

O cliente fala com o Tonhão pelo **Telegram**, como falaria com uma pessoa. O Tonhão entende o pedido com **inteligência artificial (NVIDIA)**, conversa sozinho com o **chatbot da empresa pelo WhatsApp** (ou com a API de serviços dela), atravessa menus, botões e perguntas, e devolve ao cliente o resultado em **texto formatado e em voz natural (Azure)**.

### Problema a ser Resolvido
Os canais de atendimento das concessionárias foram pensados para quem enxerga bem e lê com facilidade: menus numerados longos, botões, links, códigos de barras e mensagens que exigem respostas exatas. Para **pessoas com deficiência visual**, **pessoas com pouca familiaridade com a leitura** e muitos idosos, uma tarefa simples, como conseguir a segunda via da conta de luz, vira uma barreira. Elas dependem de terceiros, perdem prazos e pagam multas.

O Tonhão funciona como um **intermediário acessível**. O cliente pede do jeito que sabe, inclusive por áudio e com palavras erradas ou mal pronunciadas, e recebe a resposta falada. Toda a navegação pelo atendimento automático da empresa fica com o assistente. É uma ferramenta de **inclusão digital** para serviços dos quais ninguém pode ficar sem.

---

## 2. OBJETIVOS

### Objetivo Geral
Desenvolver uma aplicação orientada a objetos que permita a pessoas com deficiência visual ou com dificuldade de leitura solicitar, por texto ou por voz, serviços de empresas de energia e água. O assistente conversa automaticamente com o atendimento da empresa e devolve o resultado em linguagem simples, escrita e falada.

### Objetivos Específicos
* **Canal acessível com o cliente:** receber mensagens de texto e de áudio pelo Telegram, com respostas curtas, formatadas e sempre acompanhadas de áudio.
* **Entendimento da fala:** transcrever áudios (NVIDIA, com reserva local Vosk) e interpretar o pedido com IA, tolerando erros de fala e de escrita ("equatorio" → Equatorial).
* **Conversa guiada por roteiro:** conduzir o atendimento como uma máquina de estados (pedido, confirmação, CPF, dados extras), com saudação conforme o horário e frases humanizadas.
* **Atendimento automático com a empresa:** conversar com o chatbot da empresa pelo WhatsApp: escolher opções de menus e botões, informar dados, reconhecer o fim do atendimento e aprender com os erros.
* **Resposta falada:** sintetizar voz natural (Azure), com cache das falas fixas para responder rápido.
* **Privacidade:** nunca enviar o CPF à IA (ela vê só marcadores como `{CPF}`) e manter chaves e dados pessoais fora do repositório.
* **Aplicação dos princípios de POO:** encapsulamento, abstração, polimorfismo (interfaces e estratégias), composição, agregação e herança, além de padrões de projeto (Strategy, Chain of Responsibility, Decorator, Adapter, Observer, State).

---

## 3. ATORES

| Ator | Tipo | Descrição e Responsabilidades |
| :--- | :--- | :--- |
| **Cliente** | Usuário humano | Pessoa com deficiência visual ou dificuldade de leitura. Faz pedidos por texto ou áudio no Telegram, confirma o pedido, informa o CPF e recebe o resultado em texto e voz. |
| **Chatbot da empresa / API de serviços** | Sistema externo | Atendimento automático da concessionária (ex.: Clara, da Equatorial, pelo WhatsApp; futuramente CAEMA e outras empresas de água e energia). Responde com menus, botões e os dados da conta. |
| **IA da NVIDIA** | Sistema externo | Transcreve os áudios do cliente, interpreta a intenção do pedido e decide o que responder ao chatbot da empresa. |
| **Azure Speech** | Sistema externo | Converte as respostas em áudio com voz natural em português (voz do Antonio). |
| **Telegram** | Sistema externo | Canal de conversa com o cliente (Bot API). |
| **WhatsApp** | Sistema externo | Canal de conversa com o chatbot da empresa (WhatsApp Web, automatizado com Selenium). |

---

## 4. ÉPICOS E HISTÓRIAS DE USUÁRIO

### Descrição dos Épicos
1. **Épico 1: Atendimento Acessível ao Cliente.** Receber o cliente por texto ou áudio, conduzir a conversa e responder de forma humanizada, escrita e falada.
2. **Épico 2: Entendimento por Inteligência Artificial.** Transcrever áudios e entender o pedido mesmo com erros de fala ou escrita.
3. **Épico 3: Atendimento Automático com a Empresa.** Conversar sozinho com o chatbot da empresa até obter o resultado.
4. **Épico 4: Voz e Experiência.** Gerar áudio natural, rápido e sem repetições.
5. **Épico 5: Segurança e Privacidade.** Proteger os dados do cliente e controlar quem usa o assistente.

### Funcionalidades dos Épicos

#### Épico 1: Atendimento Acessível ao Cliente
* **F1.1:** Receber mensagens de texto e de áudio pelo Telegram.
* **F1.2:** Saudar conforme o horário (bom dia, boa tarde, boa noite) e se apresentar.
* **F1.3:** Montar o pedido (serviço e empresa), pedir confirmação e solicitar o CPF.
* **F1.4:** Lembrar o CPF durante a conversa e permitir pedidos para outro titular.
* **F1.5:** Enviar avisos de andamento ("tô falando com a Equatorial") enquanto o pedido é atendido.
* **F1.6:** Entregar o resultado formatado (valor, vencimento, código ou "nenhuma conta em aberto" e protocolo).

#### Épico 2: Entendimento por Inteligência Artificial
* **F2.1:** Transcrever áudios (NVIDIA, com Vosk local como reserva).
* **F2.2:** Reconhecer a intenção (segunda via, débitos, confirmar, cancelar, informar dados), com reserva por palavras-chave.
* **F2.3:** Corrigir nomes de empresas falados ou escritos errado.

#### Épico 3: Atendimento Automático com a Empresa
* **F3.1:** Iniciar ou continuar o atendimento no WhatsApp da empresa.
* **F3.2:** Escolher a opção certa de menus numerados e tocar em botões de resposta (nunca em links externos).
* **F3.3:** Informar o CPF e pedir ao cliente dados extras quando a empresa exigir.
* **F3.4:** Reconhecer o fim do atendimento, responder pesquisas de satisfação e começar um novo atendimento.
* **F3.5:** Guardar o que aprendeu com a empresa para as próximas conversas.

#### Épico 4: Voz e Experiência
* **F4.1:** Sintetizar as respostas com voz natural (Azure), com reserva na voz do sistema.
* **F4.2:** Manter as falas fixas já prontas em cache, para responder sem atraso.
* **F4.3:** Evitar responder às próprias mensagens e áudios.

#### Épico 5: Segurança e Privacidade
* **F5.1:** Substituir o CPF por marcadores antes de qualquer envio à IA.
* **F5.2:** Restringir o uso a conversas autorizadas.
* **F5.3:** Manter chaves de API apenas no arquivo de configuração local.

### Histórias de Usuário

| ID | Épico | História de Usuário (Como / Quero / Para que) |
| :--- | :--- | :--- |
| **HU01** | Épico 1 | **Como** cliente com deficiência visual, **eu quero** pedir a segunda via da conta mandando um áudio, **para que** eu não precise ler nem digitar. |
| **HU02** | Épico 1 | **Como** cliente, **eu quero** receber o valor e o vencimento da conta em áudio, **para que** eu entenda o resultado sem depender de leitura. |
| **HU03** | Épico 1 | **Como** cliente, **eu quero** confirmar o pedido antes de ele ser feito, **para que** o assistente não peça algo errado em meu nome. |
| **HU04** | Épico 1 | **Como** cliente, **eu quero** pedir a conta de outro titular (por exemplo, da minha mãe), **para que** eu possa ajudar outras pessoas da família. |
| **HU05** | Épico 1 | **Como** cliente, **eu quero** ser avisado enquanto o assistente fala com a empresa, **para que** eu saiba que o pedido está andando. |
| **HU06** | Épico 2 | **Como** cliente com pouca familiaridade com a leitura, **eu quero** falar do meu jeito, mesmo errando palavras, **para que** o assistente me entenda sem frases exatas. |
| **HU07** | Épico 3 | **Como** cliente, **eu quero** que o assistente navegue sozinho pelos menus e botões do atendimento da empresa, **para que** eu não tenha que enfrentar menus longos e inacessíveis. |
| **HU08** | Épico 3 | **Como** cliente, **eu quero** que o assistente me pergunte só quando a empresa precisar de um dado que ele não tem, **para que** a conversa seja curta. |
| **HU09** | Épico 3 | **Como** cliente, **eu quero** saber quando não há contas em aberto, com o protocolo do atendimento, **para que** eu tenha um comprovante da consulta. |
| **HU10** | Épico 4 | **Como** cliente, **eu quero** uma voz natural e respostas rápidas, **para que** a conversa pareça com um atendimento humano. |
| **HU11** | Épico 5 | **Como** cliente, **eu quero** que meu CPF não seja enviado à inteligência artificial, **para que** meus dados pessoais fiquem protegidos. |

---

## 5. MODELAGEM UML

### 5.1 Diagrama de Sequência (Geral: segunda via da conta)

Fluxo principal: o cliente pede a segunda via por áudio e o Tonhão consegue o resultado com o chatbot da empresa.

```mermaid
sequenceDiagram
    actor Cliente
    participant TG as TelegramClient
    participant Bot
    participant CH as ConversationHandler
    participant STT as SpeechToText (NVIDIA)
    participant AS as Assistant
    participant IR as IntentRecognizer (NVIDIA)
    participant AG as CompanyAgent
    participant BR as CompanyBridge
    participant WA as SeleniumWhatsAppClient
    actor Empresa as Chatbot da empresa
    participant TTS as TextToSpeech (Azure)

    Cliente->>TG: áudio "quero a segunda via da Equatorial"
    TG->>Bot: onMessage(mensagem)
    Bot->>CH: reply(mensagem)
    CH->>STT: transcribe(áudio)
    STT-->>CH: texto
    CH->>AS: reply(contato, nome, texto)
    AS->>IR: understand(texto, contexto)
    IR-->>AS: Understanding(SECOND_COPY, Equatorial)
    AS-->>Bot: Answer(resumo do pedido, "sim ou não?")
    Bot->>TTS: synthesize(fala)
    Bot->>TG: sendText + sendAudio
    TG-->>Cliente: resumo do pedido em texto e áudio
    Cliente->>TG: "sim" e depois o CPF
    TG->>Bot: onMessage(...)
    Bot->>AS: reply(...)
    AS->>AG: fetch(Equatorial, SECOND_COPY, dados)
    AG->>BR: attachAgent(caixa de entrada)
    loop até a empresa entregar a conta
        AG->>BR: sendAsAgent(texto) / chooseOption(botão)
        BR->>WA: sendText / clickOption
        WA->>Empresa: mensagem ou toque no botão
        Empresa-->>WA: resposta (menu, botões, pergunta)
        WA->>BR: onMessage(resposta)
        BR->>AG: entrega na caixa de entrada
        AG->>AG: decide (regra fixa ou AgentBrain/NVIDIA)
    end
    AG-->>AS: Bill(valor, vencimento, código)
    AS-->>Bot: Answer(resultado)
    Bot->>TTS: synthesize(fala)
    Bot->>TG: sendText + sendAudio
    TG-->>Cliente: valor e vencimento em texto e áudio
```

#### Detalhamento das mensagens
1. O **Cliente** envia um áudio. O `TelegramClient` o entrega ao `Bot` (`onMessage`).
2. O `Bot` repassa a mensagem à cadeia de `MessageHandler`. O `ConversationHandler` transcreve o áudio com o `SpeechToText`.
3. O `Assistant` usa o `IntentRecognizer` para entender o pedido e responde com o resumo, pedindo confirmação.
4. O `Bot` gera a voz com o `TextToSpeech` e envia texto e áudio ao cliente.
5. Com o "sim" e o CPF, o `Assistant` chama `CompanyAgent.fetch(...)`.
6. O `CompanyAgent` conversa com a empresa pelo `CompanyBridge` e pelo `SeleniumWhatsAppClient`. A cada resposta, decide por regra fixa (menu, botão, fim de atendimento) ou pergunta ao `AgentBrain` (NVIDIA).
7. Quando a empresa informa a conta, o agente devolve um `Bill`, e o `Assistant` monta a resposta final, entregue em texto e áudio.

---

### 5.2 Diagrama de Classes (Modelagem Estática de Domínio)

Principais classes do sistema, com atributos, métodos, visibilidades (`+` público, `-` privado, `~` pacote) e relacionamentos.

```mermaid
classDiagram
    direction LR

    class MessagingGateway {
        <<interface>>
        +sendText(to, text) void
        +sendAudio(to, audio) void
        +clickOption(to, label) boolean
    }
    class MessageListener {
        <<interface>>
        +onMessage(message) void
    }
    class TelegramClient {
        -token : String
        -http : HttpClient
        +run(listener) void
        +sendText(chatId, text) void
        +sendAudio(chatId, audio) void
    }
    class SeleniumWhatsAppClient {
        -driver : WebDriver
        -openChatNumber : String
        +run(listener) void
        +sendText(number, text) void
        +clickOption(number, label) boolean
    }
    class Bot {
        -handlers : List~MessageHandler~
        -gateway : MessagingGateway
        -voice : TextToSpeech
        -accessPolicy : AccessPolicy
        -settings : BotSettings
        +onMessage(message) void
        -format(text) String
    }
    class MessageHandler {
        <<interface>>
        +canHandle(message) boolean
        +reply(message) Reply
    }
    class ConversationHandler {
        -assistant : Assistant
        -speechToText : SpeechToText
        +reply(message) Reply
    }
    class CommandHandler
    class CompanyBridgeHandler

    class Assistant {
        -conversations : Map
        -recognizer : IntentRecognizer
        -companies : CompanyService
        -phrases : PhraseBook
        +reply(contact, name, text) Answer
        -contactCompany(...) Answer
    }
    class Conversation {
        -stage : Stage
        -service : Service
        -company : String
        -cpf : String
        -extraData : Map
        +stage() Stage
        ~forgetCustomer() void
        ~reset() void
    }
    class Stage {
        <<enumeration>>
        IDLE
        AWAITING_COMPANY
        AWAITING_CONFIRMATION
        AWAITING_CPF
        AWAITING_COMPANY_DATA
    }
    class Service {
        <<enumeration>>
        SECOND_COPY
        DEBTS
    }
    class PhraseBook {
        +say(moment, values) String
    }
    class IntentRecognizer {
        <<interface>>
        +understand(text, context) Understanding
    }
    class NvidiaIntentRecognizer
    class KeywordIntentRecognizer
    class FallbackIntentRecognizer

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
        -transcript : List~String~
        +fetch(company, service, data) Bill
        -answer(text, heard, data) void
        ~menuChoice(text, service)$ String
        ~mask(text, data)$ String
    }
    class CompanyBridge {
        -company : String
        -companyNumber : String
        -whatsapp : MessagingGateway
        +sendAsAgent(text) void
        +chooseOption(label) void
        +onMessage(message) void
    }
    class AgentBrain {
        <<interface>>
        +decide(company, service, transcript, known) AgentDecision
        +choose(company, service, question, options) String
    }
    class NvidiaAgentBrain
    class Lessons {
        -file : Path
        ~learn(lesson) void
        ~all() List~String~
    }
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
    class AzureTextToSpeech
    class CachingTextToSpeech {
        -delegate : TextToSpeech
        -folder : Path
    }
    class SpeechToText {
        <<interface>>
        +transcribe(audio) String
    }
    class NvidiaSpeechToText
    class VoskSpeechToText

    class RuntimeException
    class CompanyUnavailableException
    class MissingDataException {
        -field : String
        +field() String
    }

    MessagingGateway <|.. TelegramClient
    MessagingGateway <|.. SeleniumWhatsAppClient
    MessageListener <|.. Bot
    MessageListener <|.. CompanyBridge
    MessageHandler <|.. ConversationHandler
    MessageHandler <|.. CommandHandler
    MessageHandler <|.. CompanyBridgeHandler
    IntentRecognizer <|.. NvidiaIntentRecognizer
    IntentRecognizer <|.. KeywordIntentRecognizer
    IntentRecognizer <|.. FallbackIntentRecognizer
    CompanyService <|.. SimulatedCompanyService
    CompanyService <|.. CompanyAgent
    AgentBrain <|.. NvidiaAgentBrain
    TextToSpeech <|.. AzureTextToSpeech
    TextToSpeech <|.. CachingTextToSpeech
    SpeechToText <|.. NvidiaSpeechToText
    SpeechToText <|.. VoskSpeechToText
    RuntimeException <|-- CompanyUnavailableException
    RuntimeException <|-- MissingDataException

    Bot o-- "1..*" MessageHandler : agregação
    Bot --> MessagingGateway : associação
    Bot --> TextToSpeech : associação
    ConversationHandler --> Assistant
    ConversationHandler --> SpeechToText
    Assistant *-- "0..*" Conversation : composição
    Assistant --> IntentRecognizer
    Assistant --> CompanyService
    Assistant o-- PhraseBook : agregação
    Conversation --> Stage
    Conversation --> Service
    CompanyAgent --> CompanyBridge : associação
    CompanyAgent --> AgentBrain
    CompanyAgent *-- Lessons : composição
    CompanyAgent ..> Bill : cria
    CompanyBridge --> MessagingGateway
    CachingTextToSpeech o-- TextToSpeech : decora
    FallbackIntentRecognizer o-- IntentRecognizer : reserva
```

#### Descrição das principais classes

| Classe | Responsabilidade |
| :--- | :--- |
| `Bot` | Recebe cada mensagem, passa pela cadeia de handlers e envia a resposta formatada, em texto e áudio. |
| `ConversationHandler` | Transcreve áudios e entrega o texto ao `Assistant`. |
| `Assistant` | Conduz o roteiro da conversa (máquina de estados) e aciona a empresa quando o pedido está completo. |
| `Conversation` | Guarda o estado de cada cliente: etapa, serviço, empresa, CPF e dados extras. |
| `IntentRecognizer` | Interpreta o pedido (NVIDIA, palavras-chave ou as duas em sequência). |
| `CompanyService` | Contrato para obter a conta de uma empresa (simulada ou real). |
| `CompanyAgent` | Conversa com o chatbot da empresa: menus, botões, dados, fim de atendimento e aprendizado. |
| `CompanyBridge` | Liga o agente ao WhatsApp da empresa e registra a conversa. |
| `AgentBrain` | Decide a próxima resposta à empresa e escolhe a opção mais adequada ao pedido. |
| `TextToSpeech` / `SpeechToText` | Voz de saída (Azure, com cache) e transcrição de entrada (NVIDIA ou Vosk). |
| `TelegramClient` / `SeleniumWhatsAppClient` | Adaptadores dos canais Telegram e WhatsApp Web para a mesma interface `MessagingGateway`. |

#### Mapeamento dos relacionamentos orientados a objetos

| Relacionamento | Onde aparece |
| :--- | :--- |
| **Herança** | `CompanyUnavailableException` e `MissingDataException` estendem `RuntimeException`. |
| **Realização (interface)** | `TelegramClient` e `SeleniumWhatsAppClient` implementam `MessagingGateway`; `CompanyAgent` e `SimulatedCompanyService` implementam `CompanyService`. |
| **Composição** | `Assistant` cria e controla as `Conversation` de cada cliente (deixam de existir com ele); `CompanyAgent` contém suas `Lessons`. |
| **Agregação** | `Bot` recebe a lista de `MessageHandler` já criada (os handlers existem independentemente dele); `CachingTextToSpeech` envolve outro `TextToSpeech`. |
| **Associação** | `CompanyAgent` usa o `CompanyBridge`; `Bot` usa o `MessagingGateway` e o `TextToSpeech`. |
| **Polimorfismo** | O `Assistant` trabalha com `CompanyService` sem saber se a empresa é real ou simulada; o `Bot` envia pelo Telegram ou pelo WhatsApp pela mesma interface. |

#### Padrões de projeto utilizados

| Padrão | Onde |
| :--- | :--- |
| Strategy | `IntentRecognizer`, `CompanyService`, `AgentBrain`, `TextToSpeech`, `SpeechToText`, `AccessPolicy` |
| Chain of Responsibility | `MessageHandler` (comandos → ponte → conversa) |
| Decorator | `CachingTextToSpeech`, `ShortenedTextToSpeech`, `RetryingSpeechToText` |
| Adapter | `TelegramClient` e `SeleniumWhatsAppClient` como `MessagingGateway` |
| Observer | `MessageListener` (`Bot` e `CompanyBridge` ouvem as mensagens) |
| State | `Conversation.Stage` conduz o roteiro do `Assistant` |
| Page Object | `WhatsAppWebPage` isola os seletores do WhatsApp Web |
