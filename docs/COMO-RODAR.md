# assistant-bot: como rodar

Assistente por WhatsApp que recebe pedidos do usuário (texto ou áudio) e conversa com
fornecedores (Equatorial e outros) no lugar dele, devolvendo a resposta em texto e áudio.

> Projeto acadêmico de POO em Java, com foco em padrões de projeto e métricas de POO.

## Status

- [x] **Parte 1** — Conexão com o WhatsApp (Selenium + WhatsApp Web) e bot de comandos
- [x] **Parte 2** — Transcrição de áudio (NVIDIA principal; Vosk local como reserva)
- [x] **Parte 3** — IA: o Tonhão conversa seguindo um roteiro (NVIDIA entende o pedido)
- [x] **Parte 4** — Áudio de saída (Azure com a voz do Antonio; voz do sistema, Daniel, como reserva)
- [x] **Telegram e ponte com a Equatorial** — clientes no Telegram; o agente conversa de verdade com a Equatorial pelo WhatsApp

Projeto concluído para a apresentação. As outras empresas (CAEMA, Claro, Vivo, TIM) seguem simuladas.

## Requisitos

- Java 21 ou mais novo (JDK)
- Google Chrome (Windows ou macOS). Opcional: Microsoft Edge
- Cerca de 400 MB livres em disco para o modelo de voz, baixado na primeira execução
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
que roda offline. Na primeira execução ele baixa sozinho o modelo de português para a pasta
`models/`, mostrando o progresso no log: são 1,7 GB de download, dos quais ficam cerca de 350 MB
em disco (a pasta `rescore/` é descartada, veja abaixo). Não precisa de internet depois disso,
nem de conta, nem de cartão. Para desligar, use `vosk.enabled=false`.

Se o disco ou a memória forem curtos, dá para usar o modelo pequeno (~31 MB) apontando
`vosk.model-url` para ele — o exemplo está comentado no `config.example.properties`. Ele cabe em
qualquer máquina, mas erra bem mais palavras. Ao trocar essa linha o bot apaga o modelo antigo
e baixa o novo sozinho.

O arquivo `rescore/G.carpa` que vem no modelo não é instalado. Ele serve apenas para reavaliar
as hipóteses no fim do reconhecimento, mas passa de 2 GB, e o leitor de ARPA do Kaldi falha ao
abrir um arquivo desse tamanho (`ConstArpaLm <LmStates> section reading failed`), derrubando o
modelo inteiro. Sem ele o reconhecimento funciona bem e o modelo ocupa 350 MB em vez de 2,6 GB.

Nenhum reconhecedor acerta sempre. Para ajudar, o bot deixa todo áudio no mesmo volume antes de
reconhecer (áudio baixo é a maior causa de palavra trocada) e, quando o Vosk indica pouca
confiança no que ouviu, a resposta vem com o aviso `(não tenho certeza do que ouvi)` em vez de
entregar uma frase errada com cara de certeza.

**Opção 2 — na nuvem, com a NVIDIA.** Transcreve bem melhor, principalmente números ditados
dígito a dígito. Pegue a chave em [build.nvidia.com](https://build.nvidia.com) (botão
*Get API Key*) e cole em `nvidia.api-key`.

Use `nvidia.language=pt-PT`, que já é o padrão: o modelo Parakeet hospedado é do conjunto
europeu de idiomas e recusa `pt-BR` com `HTTP 404 Model not found for language pt-BR`. Ele
entende bem o português do Brasil e devolve os números já em algarismos.

Erros temporários do servidor (429 de limite, 503 de sobrecarga) são repetidos automaticamente
até 4 vezes, com espera crescente (1,5s, 3s, 6s). Erros permanentes (chave inválida, idioma sem
modelo) não são repetidos: o motivo aparece na própria resposta do bot.

Com as duas opções ativas, a NVIDIA é tentada primeiro e o Vosk local fica de reserva. Se a
nuvem falhar (sem crédito, fora do ar, sem internet), o bot cai sozinho para a transcrição
local e continua funcionando.

#### Canal com os clientes: WhatsApp ou Telegram

Por padrão os clientes falam com o bot pelo WhatsApp Web (`bot.channel=whatsapp`). Com
`bot.channel=telegram`, eles falam pelo **Telegram**, e o WhatsApp Web fica aberto em segundo
plano, sem responder ninguém: por enquanto ele só empresta o navegador para converter os
áudios, e depois vai ser o canal com as empresas.

O Telegram usa a API oficial de bots, sem navegador. Por isso o áudio chega como mensagem de
voz de verdade, em menos de um segundo, e o cliente vê "digitando..." ou "gravando áudio..."
enquanto o bot trabalha. Cada cliente é atendido na sua própria fila, então dois clientes ao
mesmo tempo não esperam um pelo outro, e o nome do contato aparece nas falas.

Para ativar:

1. No Telegram, abra o **@BotFather**, mande `/newbot`, escolha o nome e o usuário do bot e
   copie o token.
2. No `config.properties`: `bot.channel=telegram` e `telegram.bot-token=<token>`.
3. Rode o bot. O WhatsApp Web abre primeiro (QR Code na primeira vez); quando aparecer
   "Telegram conectado como @seu_bot", mande uma mensagem para ele.

Com `telegram.allowed-chats` vazio, qualquer pessoa que achar o bot consegue usá-lo. Para
restringir, coloque os chat ids autorizados, separados por vírgula: o chat id de quem fala com o
bot aparece no log (`Telegram: mensagem de Fulano (conversa 123456789)`). O token é um segredo:
fica só no `config.properties` e nunca aparece no log.

#### Ponte com a Equatorial (Telegram ↔ WhatsApp)

Com `bot.channel=telegram` e `equatorial.whatsapp` preenchido, o WhatsApp Web fica aberto na
conversa com a Equatorial. No Telegram, `/equatorial <texto>` manda o texto para o robô dela
no WhatsApp, e o que ela responder volta para o Telegram. A conversa inteira fica registrada
em `session/conversa-equatorial.txt` (fora do Git, porque tem dados pessoais como CPF).

Com a IA ativa, um pedido normal ("quero a segunda via da Equatorial") faz o **agente**
(`CompanyAgent`) conversar sozinho com a Equatorial: escolhe a opção do menu, toca nos botões
(nunca em links externos), informa o CPF, pede ao cliente dados extras quando a empresa exigir,
responde a pesquisa de satisfação e reconhece quando não há contas em aberto. O que ele aprende
com a empresa fica em `session/aprendizado-equatorial.txt` e vai para a IA nas próximas
conversas. A IA nunca vê o CPF: só o marcador `{CPF}`.

#### Conversa (o Tonhão)

O bot não repete mais o que o cliente disse: ele **conversa**, seguindo o roteiro do Tonhão.
Entende o pedido, confirma, pede o CPF e responde com o resultado. Cada momento do roteiro
(apresentação, confirmação, espera, resultado, despedida...) tem várias falas, e o bot sorteia
uma sem repetir a anterior. As falas estão em `PhraseBook`.

Para entender o que o cliente quis dizer, o bot usa a **IA da NVIDIA**, com a mesma
`nvidia.api-key` da transcrição. Ela corrige as palavras que a transcrição troca: "segunda vida
da equatorio" vira "segunda via da Equatorial", e "quanto eu devo na clara" vira um pedido de
débitos da Claro. O modelo padrão (`nvidia/nemotron-3.5-bolt-e4b`) responde em cerca de 1
segundo. Se a IA falhar ou demorar mais que `ai.timeout-seconds`, o bot entende por
palavras-chave, que funcionam sem internet. Para usar só as palavras-chave, `ai.enabled=false`.

A Equatorial é atendida de verdade pelo agente (com a ponte e a IA ativas). As outras empresas
são **simuladas** (`SimulatedCompanyService`): valor e vencimento fictícios, mas sempre os mesmos
para a mesma empresa e o mesmo CPF. As duas implementam `CompanyService`, então a conversa não
muda.

As respostas escritas usam a formatação do WhatsApp: empresa, serviço, valor e vencimento
em **negrito**, a assinatura `— _Assistente Tonhão_` em itálico no fim (`bot.signature`) e, na confirmação e no resultado, um resumo em tópicos que só vai por escrito.
A voz não lê os asteriscos nem a assinatura. Ela começa a ser gerada enquanto o texto é
digitado, para o áudio chegar logo depois da mensagem.

Na conversa com você mesmo, o áudio do bot volta como mensagem de voz, e o WhatsApp Web troca o
`data-id` do balão quando o envio termina. O bot lembra dos áudios que mandou e ignora o balão
que reaparece com outro id, em vez de tentar responder a si mesmo.

As falas de espera ("Recebi seu áudio!", "Ainda tô aqui, viu?") já estão no roteiro, mas ainda
não são enviadas: hoje a resposta chega em poucos segundos, e um aviso a mais só a atrasaria.

#### Resposta falada

Vem ligada por padrão e também **não precisa de configuração**: sem chave, o bot usa a voz do
próprio sistema operacional. Com a chave do Azure, ganha uma voz bem mais natural. A NVIDIA
fica só na transcrição. A ordem de tentativa é:

1. **Azure AI Speech** — as mesmas vozes "naturais" do *Ler em voz alta* do Edge, como o
   **Antonio** (`pt-BR-AntonioNeural`, padrão). Já devolve o áudio em OGG/Opus, o formato das
   mensagens de voz do WhatsApp. Para ativar, crie um recurso **Speech** no
   [portal do Azure](https://portal.azure.com) no plano gratuito **F0** (500 mil caracteres por
   mês) e copie a chave e a região da página *Keys and Endpoint* para `azure.speech-key` e
   `azure.speech-region`. Outras vozes: `pt-BR-FranciscaNeural` e `pt-BR-ThalitaNeural`.
2. **Voz do sistema** — no Windows, o **Daniel** (`Microsoft Daniel`, masculina brasileira), pela
   API WinRT, que enxerga o catálogo de vozes novo do Windows; sem ela, cai no SAPI antigo, que
   só tem a Maria. No macOS, o comando `say` com a voz Luciana. Funciona sem internet e sem
   chave, mas soa robótica perto do Azure. Troque em `voice.system-name`.

O *Ler em voz alta* do próprio Edge não é usado: ele roda num serviço interno da Microsoft
feito só para o navegador, e acessá-lo de fora exige se passar pelo Edge. O Azure oferece as
mesmas vozes pela porta da frente.

Respostas longas viram áudios longos, que ninguém ouve até o fim. Por isso o texto falado é
cortado em `voice.max-chars` caracteres (600 por padrão) e termina com um aviso de que o resto
está escrito; a mensagem escrita vai sempre inteira. Para desligar a fala, `voice.enabled=false`.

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

Para conversar com o Tonhão, mande um **texto comum** ou uma **mensagem de voz** na própria
conversa com você mesmo. Um exemplo de conversa:

```
Você:   quero a segunda vida da equatorio
Tonhão: Só pra confirmar: é a segunda via da conta da Equatorial? Se for isso mesmo, é só dizer sim.
Você:   é isso aí, pode mandar
Tonhão: Pra continuar, preciso do seu CPF. Pode me mandar?
Você:   (CPF)
Tonhão: Tô aqui na fila da Equatorial, mas pode deixar que eu espero no seu lugar.
        Pronto! Sua conta da Equatorial é de R$ 385,74, com vencimento no dia 7 de janeiro.
```

A qualquer momento dá para dizer "cancela" ou "tchau". O CPF fica guardado durante a execução,
então o próximo pedido não pergunta de novo.

Logo depois da mensagem escrita chega um **áudio** falando a mesma resposta. Vale para
qualquer resposta do bot, inclusive a dos comandos. Para desligar, use `voice.enabled=false`.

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
│   ├── OggOpusWriter                # embala pacotes Opus em OGG, o formato de voz do WhatsApp
│   ├── telegram/
│   │   └── TelegramClient               # clientes pelo Telegram (API oficial de bots)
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
│   │   ├── ConversationHandler         # conversa: textos comuns e mensagens de voz
│   │   └── AudioTranscriptionHandler   # só transcreve e repete (versão anterior)
│   └── policy/                  # quem pode usar o bot
├── company/
│   └── CompanyBridge                 # ponte Telegram ↔ WhatsApp com a empresa
├── conversation/                 # o Tonhão: roteiro e conversa
│   ├── Assistant                     # conduz a conversa (máquina de estados)
│   ├── Conversation                  # estado da conversa com cada contato
│   ├── PhraseBook / Moment           # falas do roteiro, sorteadas sem repetir
│   ├── IntentRecognizer              # contrato: o que o cliente quis dizer (Strategy)
│   ├── NvidiaIntentRecognizer        # IA da NVIDIA, corrige palavras trocadas
│   ├── KeywordIntentRecognizer       # reserva por palavras-chave, sem internet
│   ├── FallbackIntentRecognizer      # encadeia a IA e as palavras-chave
│   ├── Companies                     # empresas conhecidas e seus erros de transcrição
│   ├── CompanyService                # contrato do canal com as empresas
│   └── SimulatedCompanyService       # empresa simulada, com dados fictícios
├── text/                         # tratamento do texto reconhecido
│   ├── SpokenNumbers                 # número por extenso vira algarismo
│   └── Cpf                           # valida e formata CPF
├── speech/                       # síntese de voz (resposta falada)
│   ├── TextToSpeech                   # contrato (Strategy)
│   ├── AzureTextToSpeech              # principal (voz do Antonio, Azure AI Speech)
│   ├── SystemTextToSpeech             # reserva: Daniel (WinRT) no Windows, `say` no macOS
│   ├── ShortenedTextToSpeech          # corta texto longo antes de virar áudio
│   └── FallbackTextToSpeech           # encadeia as vozes
└── transcription/               # transcrição de áudio
    ├── SpeechToText                  # contrato (Strategy)
    ├── NvidiaSpeechToText            # principal (Parakeet, build.nvidia.com)
    ├── NormalizingSpeechToText       # põe os números no mesmo formato, venha de onde vier
    ├── FallbackSpeechToText          # encadeia provedores com circuit breaker
    ├── RetryingSpeechToText          # repete em erros temporários (429, 503, timeout)
    ├── VoskSpeechToText              # transcrição offline, sem chave
    ├── VoskNumberSearch              # escolhe a hipótese em que o CPF fecha a conta
    └── VoskModelDownloader           # baixa o modelo de português na 1ª execução
```

## Padrões de projeto

| Padrão | Onde | Por quê |
|---|---|---|
| Adapter | `MessagingGateway` implementado por `SeleniumWhatsAppClient` e `TelegramClient` | Trocar a forma de conexão sem mexer no bot |
| Page Object | `WhatsAppWebPage` | Seletores do site isolados numa classe só |
| Factory | `BrowserFactory` | Cria o navegador certo a partir da configuração |
| Observer | `MessageListener`, avisado pelo `SeleniumWhatsAppClient` | Quem recebe a mensagem não depende de quem a entrega |
| Observer | `CompanyBridge`, avisada das mensagens da empresa no WhatsApp | A ponte repassa as respostas sem o cliente do WhatsApp conhecer o Telegram |
| Command | `Command` + `CommandRegistry` | Novo comando = nova classe, sem alterar o `Bot` |
| Strategy | `AccessPolicy` (`OwnerOnlyPolicy` no WhatsApp, `AllowedChatsPolicy` no Telegram) e `SpeechToText` (NVIDIA, Vosk) | Regras de acesso e provedores de transcrição intercambiáveis |
| Chain of Responsibility | `MessageHandler` + `CommandHandler` / `ConversationHandler` | Adicionar novos tipos de mensagem sem alterar o `Bot` |
| Circuit Breaker (simples) | `FallbackSpeechToText` | Pausar um provedor por 60s depois de 429/5xx/timeout e tentar o próximo |
| Decorator | `RetryingSpeechToText` | Repetir a chamada em falhas temporárias sem alterar os provedores |
| Decorator | `NormalizingSpeechToText` | Padronizar os números do texto sem alterar os provedores |
| Adapter | `AudioConverter`, implementado pelo `SeleniumWhatsAppClient` | Converter OGG/Opus em WAV usando o navegador, sem biblioteca extra |
| Strategy | `TextToSpeech` (Azure, sistema) | Trocar a voz da resposta sem mexer no `Bot` |
| Chain of Responsibility | `FallbackTextToSpeech` | Se a voz da nuvem falhar, a do sistema assume |
| Decorator | `ShortenedTextToSpeech` | Limitar o tamanho do áudio sem alterar as vozes |
| Decorator (cache) | `CachingTextToSpeech` | Falas fixas do roteiro geradas uma vez e guardadas em `session/voice-cache/`; o OGG convertido fica em `session/audio-cache/` |
| Strategy | `IntentRecognizer` (IA da NVIDIA, palavras-chave) | Trocar a forma de entender o cliente sem mexer na conversa |
| Chain of Responsibility | `FallbackIntentRecognizer` | Se a IA falhar ou não entender, as palavras-chave tentam |
| State (máquina de estados) | `Conversation.Stage` usado pelo `Assistant` | A mesma frase ("sim") significa coisas diferentes em cada ponto da conversa |
| Strategy | `CompanyService` / `SimulatedCompanyService` | A integração real com as empresas entra sem mexer na conversa |
| Specification | `Cpf.isValid` usado por `VoskNumberSearch` | A regra do dígito verificador escolhe entre as hipóteses do reconhecedor |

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
- **Números falados:** o reconhecedor sempre devolve número por extenso ("cento e vinte e três"),
  então o texto passa pelo `SpokenNumbers` antes de virar resposta. Palavras que raramente são
  número quando sozinhas (`um`, `uma`, `meia`) continuam palavras: "me liga um dia" não vira
  "me liga 1 dia".
- **CPF ditado dígito a dígito** é o caso em que o Vosk mais erra, porque prefere a palavra comum
  à rara e troca "um" por "onze" ou "dois" por "dos". Quando a frase cita CPF ou traz uma
  sequência longa de algarismos, o bot roda o reconhecimento de novo pedindo 10 hipóteses e fica
  com a primeira em que os dígitos verificadores fecham a conta (`VoskNumberSearch`). A hipótese
  certa costuma estar na lista; ela só não é a mais bem pontuada. Nas frases sem número a segunda
  passada não acontece, então nada fica mais lento.
- **Resposta falada:** o bot envia a resposta escrita e, em seguida, a mesma resposta em
  áudio, pela primeira voz que funcionar na ordem Azure → NVIDIA → sistema.
- **Como o áudio chega à conversa:** pelo menu de anexo, como uma pessoa faria, escolhendo
  "Áudio" (ou "Documento", se não houver). O WhatsApp Web novo cria o campo de arquivo só nesse
  clique e logo pede a janela "Abrir arquivo" do sistema, que o Selenium não controla. Por
  isso, antes do clique, o bot arma um gancho em `HTMLInputElement.click`: em vez de abrir a
  janela, o campo é marcado e recebe o caminho por `sendKeys`, com evento verdadeiro. Colar ou
  soltar o arquivo com eventos montados em JavaScript não serve, porque o WhatsApp ignora
  eventos que não vêm de uma pessoa (`isTrusted=false`). O gancho só age durante o envio.
- **Formato do áudio:** o WhatsApp só aceita pelo item "Áudio" formatos como OGG/Opus, MP3 e
  M4A. **WAV é descartado em silêncio**, sem pré-visualização nem aviso. O Azure já devolve OGG
  pronto. A voz do sistema só gera WAV, então o próprio Chrome o codifica em Opus pela API
  **WebCodecs** (`AudioEncoder`, a 32 kbit/s) e devolve os pacotes soltos; o `OggOpusWriter`
  monta o arquivo OGG em Java puro (páginas com CRC, RFC 3533, e cabeçalhos
  `OpusHead`/`OpusTags`, RFC 7845). Sem biblioteca nova, e o arquivo fica com cerca de 11% do
  tamanho do WAV. Se o navegador não conseguir codificar, o WAV vai como "Documento".
- **Botão de enviar e balão novo:** na pré-visualização, o botão se chama `Send 1 selected`
  (com a contagem), e o bot o reconhece pelo começo do rótulo. Para confirmar o envio, o bot
  compara os balões antes e depois, sem olhar quem enviou: o WhatsApp marca "enviada por mim"
  com a pontinha do balão (`tail-out`), que só aparece no primeiro de uma sequência, e o
  áudio sai logo depois do texto do bot.
- **O bot não responde ao próprio áudio:** na conversa com você mesmo, o áudio enviado voltaria
  como "mensagem de voz nova" e seria transcrito e respondido em loop. O envio devolve o
  `data-id` do balão criado, que é marcado como já visto.
- **Resposta falada nunca derruba a escrita:** se a síntese ou o envio do áudio falharem, o
  motivo vai para o log e o texto, que já foi enviado, continua valendo.
- Para ver mais detalhes no terminal, troque o nível de log para `debug` em
  `src/main/resources/simplelogger.properties`.
