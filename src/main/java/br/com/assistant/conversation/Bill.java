package br.com.assistant.conversation;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Conta devolvida pela empresa.
 *
 * @param company empresa
 * @param amount  valor em reais
 * @param dueDate vencimento
 * @param note    informação extra da empresa (ex.: linha digitável); vazio quando não há
 */
public record Bill(String company, BigDecimal amount, LocalDate dueDate, String note) {

    public Bill(String company, BigDecimal amount, LocalDate dueDate) {
        this(company, amount, dueDate, "");
    }
}
