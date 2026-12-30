package pl.well_eater;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@ExtendWith(OutputCaptureExtension.class)
class HealthTest extends IntegrationTest {

    @Autowired TestRestTemplate http;

    @Test
    void healthyApplicationTellsNothingMore() {
        var response = get("/actuator/health");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().toString()).isEqualTo("{\"status\":\"UP\"}");
        for (String path : List.of("/actuator", "/actuator/health/db", "/actuator/env", "/actuator/metrics", "/actuator/heapdump")) {
            assertThat(get(path).getStatusCode().value()).as(path).isEqualTo(401);
        }
    }

    /** Neither the check nor a user may wait for a database that does not answer. */
    @Test
    void lostDatabaseIsVisibleAtOnceAndItsReturnToo(CapturedOutput output) {
        var docker = DATABASE.getDockerClient();
        docker.pauseContainerCmd(DATABASE.getContainerId()).exec();
        try {
            var health = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> get("/actuator/health"));
            assertThat(health.getStatusCode().value()).isEqualTo(503);
            assertThat(health.getBody().toString()).isEqualTo("{\"status\":\"DOWN\"}");

            var search = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> get("/api/user/food/search/by-text?text=chleb"));
            assertThat(search.getStatusCode().value()).isEqualTo(500);
            String requestId = search.getBody().get("requestId").asText();
            assertThat(output.getAll().lines().filter(line -> line.contains(requestId)))
                    .anyMatch(line -> line.contains("Unexpected error in GET /api/user/food/search/by-text"));
        } finally {
            docker.unpauseContainerCmd(DATABASE.getContainerId()).exec();
        }
        assertThat(get("/actuator/health").getStatusCode().value()).isEqualTo(200);
    }

    private ResponseEntity<JsonNode> get(String path) {
        return http.getForEntity(path, JsonNode.class);
    }
}
