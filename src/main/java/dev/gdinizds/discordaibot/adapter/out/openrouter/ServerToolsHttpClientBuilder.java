package dev.gdinizds.discordaibot.adapter.out.openrouter;

import dev.langchain4j.http.client.HttpClient;
import dev.langchain4j.http.client.HttpClientBuilder;
import dev.langchain4j.http.client.HttpRequest;
import dev.langchain4j.http.client.SuccessfulHttpResponse;
import dev.langchain4j.http.client.sse.ServerSentEventListener;
import dev.langchain4j.http.client.sse.ServerSentEventParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Appends OpenRouter server tools to the {@code tools} array of each chat request. They cannot go through
 * LangChain4j's customParameters: that writes a second {@code tools} key, which overwrites the bot's own tools.
 */
public class ServerToolsHttpClientBuilder implements HttpClientBuilder {

    private static final Logger log = LoggerFactory.getLogger(ServerToolsHttpClientBuilder.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClientBuilder delegate;
    private final List<Map<String, Object>> serverTools;

    public ServerToolsHttpClientBuilder(HttpClientBuilder delegate, List<Map<String, Object>> serverTools) {
        this.delegate = delegate;
        this.serverTools = List.copyOf(serverTools);
    }

    @Override
    public Duration connectTimeout() {
        return delegate.connectTimeout();
    }

    @Override
    public HttpClientBuilder connectTimeout(Duration timeout) {
        delegate.connectTimeout(timeout);
        return this;
    }

    @Override
    public Duration readTimeout() {
        return delegate.readTimeout();
    }

    @Override
    public HttpClientBuilder readTimeout(Duration timeout) {
        delegate.readTimeout(timeout);
        return this;
    }

    @Override
    public HttpClient build() {
        HttpClient client = delegate.build();
        return new HttpClient() {
            @Override
            public SuccessfulHttpResponse execute(HttpRequest request) {
                SuccessfulHttpResponse response = client.execute(withServerTools(request));
                logSearches(response.body());
                return response;
            }

            @Override
            public void execute(HttpRequest request, ServerSentEventParser parser, ServerSentEventListener listener) {
                client.execute(withServerTools(request), parser, listener);
            }
        };
    }

    private HttpRequest withServerTools(HttpRequest request) {
        if (request.body() == null) return request;
        return HttpRequest.builder()
                .method(request.method())
                .url(request.url())
                .headers(request.headers())
                .body(merge(request.body()))
                .build();
    }

    String merge(String body) {
        if (!(JSON.readTree(body) instanceof ObjectNode root)) return body;
        if ("none".equals(root.path("tool_choice").asString(""))) return body;
        ArrayNode tools = root.get("tools") instanceof ArrayNode existing ? existing : root.putArray("tools");
        for (Map<String, Object> tool : serverTools) {
            tools.add(JSON.<JsonNode>valueToTree(tool));
        }
        return JSON.writeValueAsString(root);
    }

    private static void logSearches(String body) {
        try {
            int searches = JSON.readTree(body).path("usage").path("server_tool_use_details")
                    .path("web_search_requests").asInt(0);
            if (searches > 0) log.info("OpenRouter web searches: {}", searches);
        } catch (RuntimeException e) {
            log.debug("Could not read server tool usage: {}", e.toString());
        }
    }
}
