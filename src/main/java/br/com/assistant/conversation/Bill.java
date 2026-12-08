package br.com.assistant.conversation;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Conta devolvida pela empresa.
 *
 * @param company empresa
 * @param amount  valor em reais
 * @param dueDate vencimento
 */
public record Bill(String company, BigDecimal amount, LocalDate dueDate) { }
