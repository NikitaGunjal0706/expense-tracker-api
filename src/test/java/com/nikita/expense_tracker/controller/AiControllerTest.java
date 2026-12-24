package com.nikita.expense_tracker.controller;

import com.nikita.expense_tracker.dto.AnomalyFinding;
import com.nikita.expense_tracker.dto.AnomalyReport;
import com.nikita.expense_tracker.dto.AskResponse;
import com.nikita.expense_tracker.dto.ParsedExpenseResponse;
import com.nikita.expense_tracker.exception.AiServiceException;
import com.nikita.expense_tracker.exception.BadRequestException;
import com.nikita.expense_tracker.exception.GlobalExceptionHandler;
import com.nikita.expense_tracker.exception.TooManyRequestsException;
import com.nikita.expense_tracker.service.AiInsightService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AiControllerTest {

    private static final Principal USER_1 = () -> "1";

    @Mock
    private AiInsightService aiInsightService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AiController(aiInsightService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void ask_returnsTheStructuredAnswer() throws Exception {
        when(aiInsightService.ask(eq(1L), anyString()))
                .thenReturn(new AskResponse("Food is highest", List.of("Food 900.00"), "Cook at home"));

        mvc.perform(post("/api/ai/ask").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Where does my money go?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Food is highest"))
                .andExpect(jsonPath("$.findings[0]").value("Food 900.00"))
                .andExpect(jsonPath("$.suggestion").value("Cook at home"));
    }

    @Test
    void ask_blankQuestion_returns400_withoutCallingTheAi() throws Exception {
        mvc.perform(post("/api/ai/ask").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"  \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(aiInsightService);
    }

    @Test
    void ask_aiDown_returns503WithASafeMessage() throws Exception {
        when(aiInsightService.ask(eq(1L), anyString()))
                .thenThrow(new AiServiceException("The AI assistant is temporarily unavailable. Please try again later."));

        mvc.perform(post("/api/ai/ask").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"hi\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("The AI assistant is temporarily unavailable. Please try again later."));
    }

    @Test
    void ask_overTheLimit_returns429() throws Exception {
        when(aiInsightService.ask(eq(1L), anyString()))
                .thenThrow(new TooManyRequestsException("AI usage limit reached"));

        mvc.perform(post("/api/ai/ask").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"hi\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void parseExpense_returnsAPreview() throws Exception {
        when(aiInsightService.parseExpense(eq(1L), anyString())).thenReturn(
                new ParsedExpenseResponse("Groceries", new BigDecimal("450.00"), "Food", LocalDate.of(2026, 12, 21)));

        mvc.perform(post("/api/ai/parse-expense").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"paid 450 for groceries yesterday\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Groceries"))
                .andExpect(jsonPath("$.amount").value(450.00))
                .andExpect(jsonPath("$.category").value("Food"));
    }

    @Test
    void parseExpense_whenNothingUsableWasFound_returns400() throws Exception {
        when(aiInsightService.parseExpense(eq(1L), anyString()))
                .thenThrow(new BadRequestException("Could not find an amount in that text."));

        mvc.perform(post("/api/ai/parse-expense").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"bought stuff\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Could not find an amount in that text."));
    }

    @Test
    void parseExpense_blankText_returns400() throws Exception {
        mvc.perform(post("/api/ai/parse-expense").principal(USER_1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(aiInsightService);
    }

    @Test
    void anomalies_returnsFindingsAndExplanation() throws Exception {
        when(aiInsightService.anomalies(1L)).thenReturn(new AnomalyReport("2026-11",
                List.of(new AnomalyFinding("Food", "2026-11", new BigDecimal("900.00"),
                        new BigDecimal("400.00"), new BigDecimal("125"))),
                "Food was well above usual."));

        mvc.perform(get("/api/ai/anomalies").principal(USER_1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basedOnMonth").value("2026-11"))
                .andExpect(jsonPath("$.findings[0].category").value("Food"))
                .andExpect(jsonPath("$.explanation").value("Food was well above usual."));
    }
}
