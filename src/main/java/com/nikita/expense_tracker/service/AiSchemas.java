package com.nikita.expense_tracker.service;

import java.util.List;
import java.util.Map;

/** JSON Schemas that force Gemini's reply into a fixed shape (sent as generationConfig.responseFormat). */
final class AiSchemas {

    private AiSchemas() {
    }

    static final Map<String, Object> ASK = Map.of(
            "type", "object",
            "properties", Map.of(
                    "summary", Map.of("type", "string",
                            "description", "One or two sentences answering the question, using only the provided figures."),
                    "findings", Map.of("type", "array", "maxItems", 5,
                            "items", Map.of("type", "string"),
                            "description", "Up to 5 short supporting facts quoted from the data."),
                    "suggestion", Map.of("type", "string",
                            "description", "One practical suggestion, or an empty string if none applies.")),
            "required", List.of("summary", "findings", "suggestion"));

    static final Map<String, Object> PARSE = Map.of(
            "type", "object",
            "properties", Map.of(
                    "title", Map.of("type", "string",
                            "description", "Short description of what was bought or paid for."),
                    "amount", Map.of("type", "number",
                            "description", "The amount paid as a plain positive number. Use 0 if no amount is stated."),
                    "category", Map.of("type", "string",
                            "description", "One short category. Prefer one of the user's existing categories when it fits."),
                    "date", Map.of("type", List.of("string", "null"),
                            "description", "The date as YYYY-MM-DD, resolved from words like yesterday using today's date. null if not stated.")),
            "required", List.of("title", "amount", "category", "date"));

    static final Map<String, Object> EXPLANATION = Map.of(
            "type", "object",
            "properties", Map.of(
                    "explanation", Map.of("type", "string",
                            "description", "Two or three plain sentences explaining the flagged categories, quoting the given figures.")),
            "required", List.of("explanation"));
}
