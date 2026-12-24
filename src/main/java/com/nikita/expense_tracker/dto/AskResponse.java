package com.nikita.expense_tracker.dto;

import java.util.List;

/** Structured answer from the AI: the shape is enforced by a JSON schema and validated again by us. */
public record AskResponse(String summary, List<String> findings, String suggestion) {
}
