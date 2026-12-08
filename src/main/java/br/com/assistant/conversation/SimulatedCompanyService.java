package br.com.assistant.conversation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;

/**
 * Empresa simulada: devolve uma conta fictícia, sem falar com ninguém.
 *
 * Os valores saem de uma conta feita sobre a empresa, o serviço e o CPF, então a mesma
 * pergunta tem sempre a mesma resposta, como seria numa empresa de verdade. Serve para
 * testar o roteiro inteiro enquanto não existe integração real.
 */
public class SimulatedCompanyService implements CompanyService {

    private static final Logger log = LoggerFactory.getLogger(SimulatedCompanyService.class);

    private final Clock clock;

    public SimulatedCompanyService() {
        this(Clock.systemDefaultZone());
    }

    /** Permite fixar a data nos testes. */
    public SimulatedCompanyService(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Bill fetch(String company, Service service, java.util.Map<String, String> data) {
        String cpf = data.getOrDefault(CPF, "");
        int seed = Math.abs((company + "|" + service + "|" + cpf).hashCode());
        // Entre R$ 60,00 e R$ 459,99
        BigDecimal amount = BigDecimal.valueOf(6_000 + seed % 40_000, 2).setScale(2, RoundingMode.UNNECESSARY);
        // Vencimento entre o dia 5 e o dia 25, sempre no futuro
        int day = 5 + (seed / 7) % 21;
        LocalDate today = LocalDate.now(clock);
        LocalDate due = today.withDayOfMonth(Math.min(day, today.lengthOfMonth()));
        if (!due.isAfter(today)) {
            LocalDate next = today.plusMonths(1);
            due = next.withDayOfMonth(Math.min(day, next.lengthOfMonth()));
        }
        log.info("Empresa simulada: {} de {} com dados fictícios", service.spoken(), company);
        return new Bill(company, amount, due);
    }
}
