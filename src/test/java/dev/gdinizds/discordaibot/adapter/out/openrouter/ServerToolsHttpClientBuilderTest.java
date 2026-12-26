package dev.gdinizds.discordaibot.adapter.out.openrouter;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.http.client.HttpClientBuilderLoader;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ToolChoice;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static org.assertj.core.api.Assertions.assertThat;

class ServerToolsHttpClientBuilderTest {

    private final WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @BeforeEach
    void start() {
        server.start();
        server.stubFor(post("/chat/completions").willReturn(okJson("""
                {"id":"1","model":"m","choices":[{"index":0,"message":{"role":"assistant","content":"olá, ação"},
                "finish_reason":"stop"}],"usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2,
                "server_tool_use_details":{"web_search_requests":2}}}""")));
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void serverToolIsAddedNextToTheBotTools() {
        String text = send(ToolChoice.AUTO, true);

        assertThat(text).isEqualTo("olá, ação");
        String body = server.getAllServeEvents().getFirst().getRequest().getBodyAsString();
        assertThat(body.split("\"tools\"", -1)).hasSize(2);
        JsonNode tools = JsonMapper.builder().build().readTree(body).path("tools");
        assertThat(tools).hasSize(2);
        assertThat(tools.get(0).path("function").path("name").asString()).isEqualTo("calculator");
        assertThat(tools.get(1).path("type").asString()).isEqualTo("openrouter:web_search");
        assertThat(tools.get(1).path("parameters").path("max_uses").asInt()).isEqualTo(5);
        assertThat(server.getAllServeEvents().getFirst().getRequest().getHeader("Authorization")).isEqualTo("Bearer k");
    }

    @Test
    void serverToolIsAddedWhenThereAreNoBotTools() {
        send(null, false);

        assertThat(sent().path("tools")).hasSize(1);
    }

    @Test
    void finalAnswerDoesNotSearch() {
        send(ToolChoice.NONE, true);

        assertThat(sent().path("tool_choice").asString()).isEqualTo("none");
        assertThat(sent().path("tools")).hasSize(1);
    }

    private JsonNode sent() {
        return JsonMapper.builder().build().readTree(server.getAllServeEvents().getFirst().getRequest().getBodyAsString());
    }

    private String send(ToolChoice choice, boolean withBotTool) {
        var model = OpenAiChatModel.builder()
                .baseUrl(server.baseUrl())
                .apiKey("k")
                .modelName("m")
                .maxRetries(0)
                .httpClientBuilder(new ServerToolsHttpClientBuilder(HttpClientBuilderLoader.loadHttpClientBuilder(),
                        List.of(Map.of("type", "openrouter:web_search", "parameters", Map.of("max_uses", 5)))))
                .build();
        var request = ChatRequest.builder().messages(UserMessage.from("previsão?"));
        if (withBotTool) {
            request.toolSpecifications(ToolSpecification.builder().name("calculator").description("conta").build());
        }
        if (choice != null) request.toolChoice(choice);
        return model.chat(request.build()).aiMessage().text();
    }
}
