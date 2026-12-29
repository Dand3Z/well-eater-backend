package pl.well_eater.exception;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new ApiExceptionHandler()).addFilters(new RequestIdFilter()).build();

    @Test
    void unexpectedErrorIsLoggedButNotRevealed(CapturedOutput output) throws Exception {
        var response = mvc.perform(get("/broken?token=secret-query"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andReturn().getResponse();

        String requestId = response.getHeader("X-Request-ID");
        assertThat(response.getContentAsString()).contains(requestId).doesNotContain("internal details", "IllegalState");
        assertThat(output).contains("internal details", "GET /broken").doesNotContain("secret-query");
        assertThat(FailingController.requestIdInLogs).isEqualTo(requestId);
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void everyRequestGetsNewIdentifierIgnoringClientHeader() throws Exception {
        String first = mvc.perform(get("/broken").header("X-Request-ID", "forged")).andReturn().getResponse().getHeader("X-Request-ID");
        String second = mvc.perform(get("/broken")).andReturn().getResponse().getHeader("X-Request-ID");
        assertThat(first).isNotEqualTo("forged").isNotEqualTo(second);
    }

    @RestController
    static class FailingController {
        static String requestIdInLogs;

        @GetMapping("/broken")
        void broken() {
            requestIdInLogs = MDC.get("requestId");
            throw new IllegalStateException("internal details");
        }
    }
}
