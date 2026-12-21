package com.nikita.expense_tracker.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class AppConfig {

    /** One shared clock, so time-dependent code (tokens, login lockout) can be tested with a fake one. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
