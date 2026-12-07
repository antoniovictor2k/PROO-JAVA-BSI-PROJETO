package br.com.assistant.bot.command;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandInputTest {

    @Test
    void splitsNameAndArguments() {
        CommandInput input = CommandInput.parse("  /ECO  olá   mundo ", "/");

        assertEquals("eco", input.name());
        assertEquals("olá   mundo", input.rawArgs());
        assertEquals(List.of("olá", "mundo"), input.args());
    }

    @Test
    void handlesCommandWithoutArguments() {
        CommandInput input = CommandInput.parse("/ping", "/");

        assertEquals("ping", input.name());
        assertTrue(input.args().isEmpty());
    }
}
