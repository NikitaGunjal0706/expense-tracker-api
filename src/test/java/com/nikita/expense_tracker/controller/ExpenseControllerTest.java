package com.nikita.expense_tracker.controller;

import com.nikita.expense_tracker.dto.ExpenseResponse;
import com.nikita.expense_tracker.exception.AiServiceException;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.exception.GlobalExceptionHandler;
import com.nikita.expense_tracker.exception.ResourceNotFoundException;
import com.nikita.expense_tracker.service.AiInsightService;
import com.nikita.expense_tracker.service.ExpenseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Standalone MockMvc: tests the controller + validation + error mapping without a database or Spring context. */
@ExtendWith(MockitoExtension.class)
class ExpenseControllerTest {

    @Mock
    private ExpenseService expenseService;

    @Mock
    private AiInsightService aiInsightService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders
                .standaloneSetup(new ExpenseController(expenseService, aiInsightService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void create_validBody_returns201WithLocation() throws Exception {
        when(expenseService.create(any())).thenReturn(
                new ExpenseResponse(1L, "Lunch", new BigDecimal("120.00"), "Food", LocalDate.of(2026, 12, 20), 0L));

        mvc.perform(post("/api/expenses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Lunch\",\"amount\":120.00,\"category\":\"Food\",\"date\":\"2026-12-20\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/expenses/1"))
                .andExpect(jsonPath("$.title").value("Lunch"));
    }

    @Test
    void create_negativeAmount_returns400WithFieldError() throws Exception {
        mvc.perform(post("/api/expenses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Lunch\",\"amount\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());

        verifyNoInteractions(expenseService);
    }

    @Test
    void create_missingTitleAndAmount_reportsBothFields() throws Exception {
        mvc.perform(post("/api/expenses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.title").exists())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());
    }

    @Test
    void create_malformedJson_returns400() throws Exception {
        mvc.perform(post("/api/expenses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void get_unknownId_returns404Json() throws Exception {
        when(expenseService.get(99L)).thenThrow(new ResourceNotFoundException("Expense not found with id: 99"));

        mvc.perform(get("/api/expenses/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Expense not found with id: 99"));
    }

    @Test
    void get_nonNumericId_returns400NotAnInternalError() throws Exception {
        mvc.perform(get("/api/expenses/abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void update_staleVersion_returns409() throws Exception {
        when(expenseService.update(any(), any())).thenThrow(new ConflictException("stale"));

        mvc.perform(put("/api/expenses/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Tea\",\"amount\":10.00,\"version\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    void update_missingVersion_returns400() throws Exception {
        mvc.perform(put("/api/expenses/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Tea\",\"amount\":10.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.version").exists());
    }

    @Test
    void delete_existing_returns204() throws Exception {
        mvc.perform(delete("/api/expenses/1"))
                .andExpect(status().isNoContent());
    }

    @Test
    void ask_aiDown_returns503WithSafeMessage() throws Exception {
        when(aiInsightService.answer(anyString()))
                .thenThrow(new AiServiceException("The AI assistant is temporarily unavailable. Please try again later."));

        mvc.perform(post("/api/expenses/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Where did I spend most?\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("The AI assistant is temporarily unavailable. Please try again later."));
    }

    @Test
    void ask_blankQuestion_returns400() throws Exception {
        mvc.perform(post("/api/expenses/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(aiInsightService);
    }
}
