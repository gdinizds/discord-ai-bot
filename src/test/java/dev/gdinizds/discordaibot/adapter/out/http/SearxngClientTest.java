package dev.gdinizds.discordaibot.adapter.out.http;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.gdinizds.discordaibot.config.Resilience;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearxngClientTest {

    private final WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private SearxngClient client;

    @BeforeEach
    void start() {
        server.start();
        var resilience = new Resilience(CircuitBreakerRegistry.ofDefaults(), RetryRegistry.ofDefaults(),
                TimeLimiterRegistry.ofDefaults(), BulkheadRegistry.ofDefaults(), executor);
        client = new SearxngClient(RestClient.builder(), JsonMapper.builder().build(), resilience,
                server.baseUrl(), Duration.ofSeconds(5));
    }

    @AfterEach
    void stop() {
        server.stop();
        executor.shutdownNow();
    }

    @Test
    void blockedEnginesAreAnErrorInsteadOfAnEmptySearch() {
        respond("{\"results\":[],\"unresponsive_engines\":[[\"duckduckgo\",\"CAPTCHA\"]]}");

        assertThatThrownBy(() -> client.search("x", 3)).hasMessageContaining("CAPTCHA");
        assertThatThrownBy(() -> client.searchImages("x", 3)).hasMessageContaining("CAPTCHA");
    }

    @Test
    void emptySearchStaysEmptyAndPartialResultsAreKept() {
        respond("{\"results\":[],\"unresponsive_engines\":[]}");
        assertThat(client.search("x", 3)).isEmpty();

        respond("{\"results\":[{\"title\":\"t\",\"url\":\"https://a\",\"content\":\"c\"}],"
                + "\"unresponsive_engines\":[[\"duckduckgo\",\"CAPTCHA\"]]}");
        assertThat(client.search("x", 3)).hasSize(1);
    }

    private void respond(String json) {
        server.stubFor(any(anyUrl()).willReturn(okJson(json)));
    }
}
