package br.com.assistant;

import br.com.assistant.bot.Bot;
import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.bot.command.EchoCommand;
import br.com.assistant.bot.command.HelpCommand;
import br.com.assistant.bot.command.PingCommand;
import br.com.assistant.bot.policy.OwnerOnlyPolicy;
import br.com.assistant.config.AppConfig;
import br.com.assistant.messaging.selenium.SeleniumWhatsAppClient;

import br.com.assistant.config.PhoneNumbers;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Ponto de entrada: monta as dependências e conecta ao WhatsApp. */
public final class App {

    private App() {
    }

    public static void main(String[] args) {
        AppConfig config = AppConfig.load(Path.of("config.properties"));

        SeleniumWhatsAppClient whatsapp = new SeleniumWhatsAppClient(
                config.browser(), config.sessionDir(), config.bot().selfNumber(), config.headless());

        CommandRegistry commands = new CommandRegistry();
        commands.register(new PingCommand())
                .register(new EchoCommand())
                .register(new HelpCommand(commands, config.bot().commandPrefix()));

        // O próprio número sempre é autorizado (com e sem o nono dígito)
        Set<String> allowed = new HashSet<>();
        config.bot().allowedNumbers().forEach(n -> allowed.addAll(PhoneNumbers.withNinthDigitVariants(n)));
        allowed.addAll(PhoneNumbers.withNinthDigitVariants(config.bot().selfNumber()));

        Bot bot = new Bot(whatsapp, commands, new OwnerOnlyPolicy(allowed), config.bot());

        // Abre o WhatsApp Web e fica lendo mensagens até o programa ser encerrado
        whatsapp.run(bot);
    }
}
