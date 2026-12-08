package br.com.assistant.conversation;

/** Momentos do roteiro do Tonhão. Cada um tem várias falas no {@link PhraseBook}. */
public enum Moment {
    /** Primeira conversa. */
    INTRODUCTION,
    /** Saudação para quem já conhece o Tonhão. */
    GREETING,
    /** Espera curta, logo depois do áudio (reservado: ainda não enviado). */
    RECEIVED,
    /** Espera longa, depois de uns 15 segundos (reservado: ainda não enviado). */
    LONG_WAIT,
    /** Confirmação do pedido, antes de agir. */
    CONFIRMATION,
    /** Falando com a empresa. */
    CONTACTING_COMPANY,
    /** Pedindo uma informação que falta. */
    MISSING_DATA,
    /** Resultado da segunda via. */
    SECOND_COPY_RESULT,
    /** Resultado da consulta de débitos. */
    DEBTS_RESULT,
    /** Não entendi. */
    NOT_UNDERSTOOD,
    /** Algo deu errado com a empresa. */
    FAILURE,
    /** Cancelamento. */
    CANCELLATION,
    /** Despedida. */
    FAREWELL
}
