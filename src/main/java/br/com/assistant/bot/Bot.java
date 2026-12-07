package br.com.assistant.bot;

import br.com.assistant.bot.command.Command;
import br.com.assistant.bot.command.CommandInput;
import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.bot.policy.AccessPolicy;
import br.com.assistant.config.AppConfig.BotSettings;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Núcleo do bot: recebe mensagens, identifica o comando e envia a resposta.
 *
 * Fluxo: mensagem -> é comando? -> é duplicada? -> tem permissão? -> executa -> responde.
 */
public class Bot implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(Bot.class);

    private final MessagingGateway gateway;
    private final CommandRegistry commands;
    private final AccessPolicy accessPolicy;
    private final BotSettings settings;
    private final RecentMessageIds processedIds = new RecentMessageIds(500);

    public Bot(MessagingGateway gateway, CommandRegistry commands,
               AccessPolicy accessPolicy, BotSettings settings) {
        this.gateway = gateway;
        this.commands = commands;
        this.accessPolicy = accessPolicy;
        this.settings = settings;
    }

    @Override
    public void onMessage(IncomingMessage message) {
        // Só reage a comandos. As respostas do bot nunca começam com o prefixo,
        // o que evita o bot responder a si mesmo em loop.
        if (!isCommand(message)) {
            return;
        }
        if (!processedIds.add(message.id())) {
            log.debug("Mensagem {} já processada, ignorando", message.id());
            return;
        }
        if (!accessPolicy.isAllowed(message)) {
            log.info("Comando ignorado: número {} não autorizado", message.contactNumber());
            return;
        }

        CommandInput input = CommandInput.parse(message.text(), settings.commandPrefix());
        log.info("Comando recebido: /{} {}", input.name(), input.rawArgs());

        String reply = commands.find(input.name())
                .map(command -> execute(command, input))
                .orElse("Não conheci o comando \"" + input.name() + "\". Envie "
                        + settings.commandPrefix() + "ajuda para ver a lista.");

        gateway.sendText(replyTarget(message), format(reply));
    }

    private boolean isCommand(IncomingMessage message) {
        return message.hasText() && message.text().strip().startsWith(settings.commandPrefix());
    }

    private static String execute(Command command, CommandInput input) {
        try {
            return command.execute(input);
        } catch (RuntimeException e) {
            log.error("Falha ao executar o comando {}", command.name(), e);
            return "Desculpe, algo deu errado ao executar esse comando.";
        }
    }

    /**
     * Mensagens enviadas pela própria conta (ex.: conversa "Você" do WhatsApp)
     * são respondidas no número da conta; as demais, para quem enviou.
     */
    private String replyTarget(IncomingMessage message) {
        return message.fromMe() ? settings.selfNumber() : message.contactNumber();
    }

    private String format(String reply) {
        String prefix = settings.replyPrefix();
        return prefix.isEmpty() ? reply : prefix + " " + reply;
    }
}
