package com.vyapaarflow.controller;

import com.vyapaarflow.dto.HealthResponse;
import com.vyapaarflow.security.CustomUserDetailsService;
import com.vyapaarflow.security.JwtAuthenticationFilter;
import com.vyapaarflow.security.JwtService;
import com.vyapaarflow.security.SecurityConfig;
import com.vyapaarflow.service.HealthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HealthService healthService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void healthEndpointIsPermittedAndReturnsWrappedPayload() throws Exception {
        when(healthService.checkHealth()).thenReturn(new HealthResponse(
                "VyapaarFlow",
                "UP",
                "UP",
                "vyapaarflow_db",
                "8.0.46",
                "25.0.5.1"
        ));

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.application").value("VyapaarFlow"))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.databaseStatus").value("UP"))
                .andExpect(jsonPath("$.data.databaseName").value("vyapaarflow_db"));
    }

    @Test
    void staticFrontendPathsAreNotBlockedBySecurity() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
        mockMvc.perform(get("/index.html"))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
        mockMvc.perform(get("/css/variables.css"))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
        mockMvc.perform(get("/js/api.js"))
                .andExpect(result -> assertNotEquals(401, result.getResponse().getStatus()))
                .andExpect(result -> assertNotEquals(403, result.getResponse().getStatus()));
    }

    @Test
    void unauthenticatedNonPublicEndpointIsRejected() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void missingResourceReturnsNotFoundInsteadOfServerError() throws Exception {
        mockMvc.perform(get("/api/system/info"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }
}
